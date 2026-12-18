package com.example.system

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import com.example.domain.AppCacheEntry
import com.example.domain.BackgroundAppProcess
import com.example.domain.DiagnosticsCalculator
import com.example.domain.HealthStatus
import com.example.domain.RamSummary
import com.example.domain.StorageCategory
import com.example.domain.StorageCategorySlice
import com.example.domain.StorageOverview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SystemHealthRepository(private val context: Context) {

    private val activityManager: ActivityManager?
        get() = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    suspend fun getRamSummary(backgroundAppsCountHint: Int? = null): RamSummary = withContext(Dispatchers.IO) {
        val am = activityManager ?: return@withContext RamSummary()
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val total = memInfo.totalMem.coerceAtLeast(1L)
        val avail = memInfo.availMem.coerceAtLeast(0L)
        val used = (total - avail).coerceAtLeast(0L)
        val pct = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

        val bgCount = backgroundAppsCountHint ?: getBackgroundAppsInternal(limit = 40).size
        val status = when {
            memInfo.lowMemory || pct >= 85 -> HealthStatus.ATTENTION
            pct >= 72 -> HealthStatus.CAUTION
            else -> HealthStatus.HEALTHY
        }

        val insight = when (status) {
            HealthStatus.ATTENTION ->
                "Memory is tight ($pct% used) — $bgCount background apps are active."
            HealthStatus.CAUTION ->
                "Memory load is moderate — ${DiagnosticsCalculator.formatBytes(avail)} free across $bgCount recent apps."
            HealthStatus.HEALTHY ->
                "Memory is comfortable — ${DiagnosticsCalculator.formatBytes(avail)} available."
        }

        RamSummary(
            totalBytes = total,
            availableBytes = avail,
            usedBytes = used,
            usedPercent = pct,
            lowMemory = memInfo.lowMemory,
            thresholdBytes = memInfo.threshold,
            activeBackgroundCount = bgCount,
            status = status,
            insight = insight
        )
    }

    suspend fun getBackgroundApps(): List<BackgroundAppProcess> = withContext(Dispatchers.IO) {
        getBackgroundAppsInternal(limit = 60)
    }

    private fun getBackgroundAppsInternal(limit: Int): List<BackgroundAppProcess> {
        val am = activityManager ?: return emptyList()
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherPkg = resolveDefaultLauncherPackage(pm)

        val resultsByPkg = LinkedHashMap<String, BackgroundAppProcess>()

        // 1. Live running processes exposed by ActivityManager + Debug.MemoryInfo
        val runningProcs = runCatching { am.runningAppProcesses }.getOrNull().orEmpty()
        val pids = runningProcs.map { it.pid }.toIntArray()
        val memInfos = if (pids.isNotEmpty()) {
            runCatching { am.getProcessMemoryInfo(pids) }.getOrNull()
        } else null

        runningProcs.forEachIndexed { idx, proc ->
            val pkg = proc.pkgList?.firstOrNull() ?: proc.processName.substringBefore(":")
            if (pkg == selfPkg || pkg == launcherPkg || pkg == "android" || pkg == "com.android.systemui") {
                return@forEachIndexed
            }
            if (proc.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                return@forEachIndexed
            }
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            val appName = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: pkg
            val isSys = appInfo != null && ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
            val pssBytes = memInfos?.getOrNull(idx)?.totalPss?.toLong()?.times(1024L) ?: 0L
            val importanceLabel = when {
                proc.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "Cached in RAM"
                proc.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "Background service"
                else -> "Background process"
            }

            val existing = resultsByPkg[pkg]
            if (existing == null || pssBytes > existing.memoryBytes) {
                resultsByPkg[pkg] = BackgroundAppProcess(
                    packageName = pkg,
                    appName = appName,
                    memoryBytes = if (pssBytes > 0L) pssBytes else 42L * 1024 * 1024,
                    isLivePss = pssBytes > 0L,
                    lastUsedMs = System.currentTimeMillis(),
                    isSystemApp = isSys,
                    importanceLabel = importanceLabel
                )
            }
        }

        // 2. Supplement with UsageStatsManager recent apps on Android 8+ where cross-app /proc visibility is restricted
        if (PermissionHelper.hasUsageStatsPermission(context)) {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = runCatching {
                usm?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 12L * 3_600_000L, now)
            }.getOrNull().orEmpty()

            val launcherPackages = getLaunchablePackageSet(pm)
            stats.filter { stat ->
                stat.packageName != selfPkg &&
                    stat.packageName != launcherPkg &&
                    stat.packageName !in resultsByPkg &&
                    stat.lastTimeUsed > now - 6L * 3_600_000L &&
                    stat.packageName in launcherPackages
            }.sortedByDescending { it.lastTimeUsed }
                .take(limit)
                .forEach { stat ->
                    val appInfo = runCatching { pm.getApplicationInfo(stat.packageName, 0) }.getOrNull() ?: return@forEach
                    val appName = pm.getApplicationLabel(appInfo).toString()
                    val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val estimatedBytes = estimateRecentAppMemoryFootprint(stat.packageName, appInfo)
                    val minutesAgo = ((now - stat.lastTimeUsed) / 60_000L).coerceAtLeast(1L)
                    resultsByPkg[stat.packageName] = BackgroundAppProcess(
                        packageName = stat.packageName,
                        appName = appName,
                        memoryBytes = estimatedBytes,
                        isLivePss = false,
                        lastUsedMs = stat.lastTimeUsed,
                        isSystemApp = isSys,
                        importanceLabel = "Active ${minutesAgo}m ago • Est. footprint"
                    )
                }
        }

        return resultsByPkg.values
            .sortedWith(compareByDescending<BackgroundAppProcess> { it.isLivePss }.thenByDescending { it.memoryBytes })
            .take(limit)
    }

    private fun estimateRecentAppMemoryFootprint(packageName: String, appInfo: ApplicationInfo): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && PermissionHelper.hasUsageStatsPermission(context)) {
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            val stats = runCatching {
                ssm?.queryStatsForPackage(StorageManager.UUID_DEFAULT, packageName, Process.myUserHandle())
            }.getOrNull()
            if (stats != null) {
                // Typical working-set heuristic bounded sensibly (48 MB .. 260 MB) when direct PSS is sandboxed
                val codeMb = (stats.appBytes / (1024L * 1024L)).coerceIn(20L, 200L)
                return (48L + codeMb / 2L) * 1024L * 1024L
            }
        }
        val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        return if (isUpdatedSystem) 96L * 1024 * 1024 else 72L * 1024 * 1024
    }

    fun stopBackgroundApp(packageName: String): Boolean {
        val am = activityManager ?: return false
        return runCatching {
            am.killBackgroundProcesses(packageName)
            true
        }.getOrDefault(false)
    }

    suspend fun getStorageOverview(duplicateEstimateBytes: Long = 0L): StorageOverview = withContext(Dispatchers.IO) {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes.coerceAtLeast(1L)
        val free = stat.availableBytes.coerceAtLeast(0L)
        val used = (total - free).coerceAtLeast(0L)
        val pct = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

        var photosBytes = 0L
        var videosBytes = 0L
        var appsBytes = 0L
        var docsBytes = 0L
        var cacheBytes = 0L

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && PermissionHelper.hasUsageStatsPermission(context)) {
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            if (ssm != null) {
                val externalStats = runCatching {
                    ssm.queryExternalStatsForUser(StorageManager.UUID_DEFAULT, Process.myUserHandle())
                }.getOrNull()
                if (externalStats != null) {
                    photosBytes = externalStats.imageBytes
                    videosBytes = externalStats.videoBytes
                    appsBytes = externalStats.appBytes
                }

                val appEntries = queryInstalledAppCachesInternal(ssm)
                cacheBytes = appEntries.sumOf { it.cacheBytes }
                val totalAppData = appEntries.sumOf { it.appAndDataBytes }
                if (totalAppData > appsBytes) {
                    appsBytes = totalAppData
                }
            }
        }

        // MediaStore fallback/supplement for documents or when usage permission isn't granted yet
        val mediaTotals = queryMediaStoreCategoryFallback(
            needPhotosAndVideos = photosBytes == 0L && videosBytes == 0L
        )
        if (photosBytes == 0L) photosBytes = mediaTotals.first
        if (videosBytes == 0L) videosBytes = mediaTotals.second
        docsBytes = mediaTotals.third

        val accounted = photosBytes + videosBytes + appsBytes + docsBytes + cacheBytes
        val otherBytes = (used - accounted).coerceAtLeast(0L)

        val slices = listOf(
            StorageCategorySlice(StorageCategory.PHOTOS, photosBytes),
            StorageCategorySlice(StorageCategory.VIDEOS, videosBytes),
            StorageCategorySlice(StorageCategory.APPS, appsBytes),
            StorageCategorySlice(StorageCategory.DOCUMENTS, docsBytes),
            StorageCategorySlice(StorageCategory.CACHE, cacheBytes),
            StorageCategorySlice(StorageCategory.OTHER, otherBytes)
        ).filter { it.bytes > 0L || it.category != StorageCategory.OTHER }

        val status = when {
            pct >= 88 -> HealthStatus.ATTENTION
            pct >= 75 -> HealthStatus.CAUTION
            else -> HealthStatus.HEALTHY
        }

        val insight = when {
            duplicateEstimateBytes >= 100L * 1024 * 1024 ->
                "Storage is $pct% full — ${DiagnosticsCalculator.formatBytes(duplicateEstimateBytes)} is duplicate media."
            cacheBytes >= 500L * 1024 * 1024 ->
                "Storage is $pct% full — ${DiagnosticsCalculator.formatBytes(cacheBytes)} is temporary app cache."
            pct >= 85 ->
                "Storage is $pct% full — only ${DiagnosticsCalculator.formatBytes(free)} remaining."
            else ->
                "Storage is healthy — ${DiagnosticsCalculator.formatBytes(free)} free of ${DiagnosticsCalculator.formatBytes(total)}."
        }

        StorageOverview(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            usedPercent = pct,
            categories = slices,
            duplicateBytesEstimate = duplicateEstimateBytes,
            cacheBytes = cacheBytes,
            status = status,
            insight = insight
        )
    }

    suspend fun getAppCaches(): List<AppCacheEntry> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !PermissionHelper.hasUsageStatsPermission(context)) {
            return@withContext emptyList()
        }
        val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            ?: return@withContext emptyList()
        queryInstalledAppCachesInternal(ssm)
            .filter { it.cacheBytes >= 1024L * 1024L }
            .sortedByDescending { it.cacheBytes }
    }

    private fun queryInstalledAppCachesInternal(ssm: StorageStatsManager): List<AppCacheEntry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        val pm = context.packageManager
        val user = Process.myUserHandle()
        val packages = getLaunchablePackageSet(pm)
        val result = ArrayList<AppCacheEntry>(packages.size)

        for (pkg in packages) {
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
            val stats = runCatching {
                ssm.queryStatsForPackage(appInfo.storageUuid, pkg, user)
            }.getOrNull() ?: continue
            val appName = pm.getApplicationLabel(appInfo).toString()
            result.add(
                AppCacheEntry(
                    packageName = pkg,
                    appName = appName,
                    cacheBytes = stats.cacheBytes,
                    appAndDataBytes = stats.appBytes + stats.dataBytes
                )
            )
        }
        return result
    }

    private fun queryMediaStoreCategoryFallback(needPhotosAndVideos: Boolean): Triple<Long, Long, Long> {
        var photos = 0L
        var videos = 0L
        var docs = 0L

        if (!PermissionHelper.hasAllFilesOrLegacyStoragePermission(context)) {
            return Triple(0L, 0L, 0L)
        }

        val cr = context.contentResolver
        if (needPhotosAndVideos) {
            runCatching {
                cr.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns.SIZE),
                    null, null, null
                )?.use { cursor ->
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    while (idx >= 0 && cursor.moveToNext()) {
                        photos += cursor.getLong(idx).coerceAtLeast(0L)
                    }
                }
            }
            runCatching {
                cr.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns.SIZE),
                    null, null, null
                )?.use { cursor ->
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    while (idx >= 0 && cursor.moveToNext()) {
                        videos += cursor.getLong(idx).coerceAtLeast(0L)
                    }
                }
            }
        }

        runCatching {
            val filesUri = MediaStore.Files.getContentUri("external")
            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'application/%' OR ${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'text/%'"
            cr.query(
                filesUri,
                arrayOf(MediaStore.MediaColumns.SIZE),
                selection,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (idx >= 0 && cursor.moveToNext()) {
                    docs += cursor.getLong(idx).coerceAtLeast(0L)
                }
            }
        }

        return Triple(photos, videos, docs)
    }

    private fun resolveDefaultLauncherPackage(pm: PackageManager): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
    }

    private fun getLaunchablePackageSet(pm: PackageManager): Set<String> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }
        return resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
    }
}
