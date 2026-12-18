package com.example.system

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import com.example.domain.AppDataUsage
import com.example.domain.DailyDataPoint
import com.example.domain.DataUsageOverview
import com.example.domain.DiagnosticsCalculator
import com.example.domain.HealthStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DataUsageMonitor(private val context: Context) {

    @Suppress("DEPRECATION")
    suspend fun getDataUsageOverview(
        cycleStartDay: Int,
        monthlyCapGb: Float
    ): DataUsageOverview = withContext(Dispatchers.IO) {
        val hasUsageAccess = PermissionHelper.hasUsageStatsPermission(context)
        val nowMs = System.currentTimeMillis()
        val (cycleStartMs, cycleEndMs) = DiagnosticsCalculator.computeBillingCycleBounds(nowMs, cycleStartDay)
        val (prevStartMs, prevEndMs) = DiagnosticsCalculator.computePreviousCycleBounds(cycleStartMs, cycleStartDay)

        if (!hasUsageAccess) {
            val emptyForecast = DiagnosticsCalculator.buildDataForecast(
                nowMs = nowMs,
                cycleStartDay = cycleStartDay,
                currentMobileBytes = 0L,
                previousMobileBytes = 0L,
                currentWifiBytes = 0L,
                previousWifiBytes = 0L,
                monthlyCapGb = monthlyCapGb,
                dailyPoints = emptyList()
            )
            return@withContext DataUsageOverview(
                forecast = emptyForecast,
                status = HealthStatus.HEALTHY,
                insight = "Grant Usage Access to view per-app mobile and Wi-Fi usage.",
                hasUsagePermission = false
            )
        }

        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return@withContext DataUsageOverview(hasUsagePermission = true)

        val currentMobileTotal = queryDeviceTotal(nsm, ConnectivityManager.TYPE_MOBILE, cycleStartMs, nowMs)
        val prevMobileTotal = queryDeviceTotal(nsm, ConnectivityManager.TYPE_MOBILE, prevStartMs, prevEndMs)
        val currentWifiTotal = queryDeviceTotal(nsm, ConnectivityManager.TYPE_WIFI, cycleStartMs, nowMs)
        val prevWifiTotal = queryDeviceTotal(nsm, ConnectivityManager.TYPE_WIFI, prevStartMs, prevEndMs)

        // Per-UID foreground/background accumulation for current and previous cycle
        val currMobileByUid = queryByUid(nsm, ConnectivityManager.TYPE_MOBILE, cycleStartMs, nowMs)
        val currWifiByUid = queryByUid(nsm, ConnectivityManager.TYPE_WIFI, cycleStartMs, nowMs)
        val prevMobileByUid = queryByUid(nsm, ConnectivityManager.TYPE_MOBILE, prevStartMs, prevEndMs)
        val prevWifiByUid = queryByUid(nsm, ConnectivityManager.TYPE_WIFI, prevStartMs, prevEndMs)

        val allUids = (currMobileByUid.keys + currWifiByUid.keys + prevMobileByUid.keys + prevWifiByUid.keys).toSet()
        val pm = context.packageManager

        val appUsages = allUids.mapNotNull { uid ->
            val cm = currMobileByUid[uid] ?: UidSplit()
            val cw = currWifiByUid[uid] ?: UidSplit()
            val pmUsage = prevMobileByUid[uid] ?: UidSplit()
            val pwUsage = prevWifiByUid[uid] ?: UidSplit()

            val totalCurr = cm.total + cw.total
            if (totalCurr < 100_000L && (pmUsage.total + pwUsage.total) < 100_000L) {
                return@mapNotNull null
            }

            val (pkgName, appName) = resolveUidLabel(pm, uid)
            AppDataUsage(
                uid = uid,
                packageName = pkgName,
                appName = appName,
                mobileForegroundBytes = cm.foreground,
                mobileBackgroundBytes = cm.background,
                wifiForegroundBytes = cw.foreground,
                wifiBackgroundBytes = cw.background,
                prevMonthMobileBytes = pmUsage.total,
                prevMonthWifiBytes = pwUsage.total
            )
        }.sortedByDescending { it.mobileTotalBytes + it.wifiTotalBytes }

        val dailyPoints = queryDailySeries(nsm, cycleStartMs, nowMs)
        val forecast = DiagnosticsCalculator.buildDataForecast(
            nowMs = nowMs,
            cycleStartDay = cycleStartDay,
            currentMobileBytes = currentMobileTotal,
            previousMobileBytes = prevMobileTotal,
            currentWifiBytes = currentWifiTotal,
            previousWifiBytes = prevWifiTotal,
            monthlyCapGb = monthlyCapGb,
            dailyPoints = dailyPoints
        )

        val bgMobileBytes = appUsages.sumOf { it.mobileBackgroundBytes }
        val status = when {
            forecast.projectedOverCap -> HealthStatus.ATTENTION
            prevMobileTotal > 0L && currentMobileTotal > prevMobileTotal * 1.1 -> HealthStatus.CAUTION
            forecast.projectedMobileEndOfCycleBytes > forecast.monthlyCapBytes * 0.85 -> HealthStatus.CAUTION
            else -> HealthStatus.HEALTHY
        }

        val insight = when {
            currentMobileTotal == 0L && currentWifiTotal == 0L ->
                "No mobile or Wi-Fi data recorded yet in this billing cycle."
            forecast.projectedOverCap ->
                "Projected ${DiagnosticsCalculator.formatBytes(forecast.projectedMobileEndOfCycleBytes)} exceeds your ${monthlyCapGb.toInt()} GB cap."
            prevMobileTotal > 0L && currentMobileTotal < prevMobileTotal -> {
                val pctLower = (((prevMobileTotal - currentMobileTotal).toDouble() / prevMobileTotal.toDouble()) * 100).toInt()
                "Mobile data is ${pctLower}% lower than last month (${DiagnosticsCalculator.formatBytes(bgMobileBytes)} background)."
            }
            bgMobileBytes > 50L * 1024 * 1024 ->
                "${DiagnosticsCalculator.formatBytes(bgMobileBytes)} of mobile data used in the background this cycle."
            else ->
                "On track within your ${monthlyCapGb.toInt()} GB monthly mobile data plan."
        }

        DataUsageOverview(
            currentMobileBytes = currentMobileTotal,
            previousMobileBytes = prevMobileTotal,
            currentWifiBytes = currentWifiTotal,
            previousWifiBytes = prevWifiTotal,
            backgroundMobileBytes = bgMobileBytes,
            appUsages = appUsages,
            forecast = forecast,
            status = status,
            insight = insight,
            hasUsagePermission = true
        )
    }

    @Suppress("DEPRECATION")
    private fun queryDeviceTotal(
        nsm: NetworkStatsManager,
        networkType: Int,
        startMs: Long,
        endMs: Long
    ): Long {
        if (endMs <= startMs) return 0L
        return runCatching {
            val bucket = nsm.querySummaryForDevice(networkType, null, startMs, endMs)
            (bucket.rxBytes + bucket.txBytes).coerceAtLeast(0L)
        }.getOrDefault(0L)
    }

    private data class UidSplit(val foreground: Long = 0L, val background: Long = 0L) {
        val total: Long get() = foreground + background
    }

    @Suppress("DEPRECATION")
    private fun queryByUid(
        nsm: NetworkStatsManager,
        networkType: Int,
        startMs: Long,
        endMs: Long
    ): Map<Int, UidSplit> {
        if (endMs <= startMs) return emptyMap()
        val map = HashMap<Int, UidSplit>()
        runCatching {
            val stats = nsm.querySummary(networkType, null, startMs, endMs)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val bytes = (bucket.rxBytes + bucket.txBytes).coerceAtLeast(0L)
                if (bytes == 0L) continue
                val existing = map[bucket.uid] ?: UidSplit()
                map[bucket.uid] = if (bucket.state == NetworkStats.Bucket.STATE_FOREGROUND) {
                    existing.copy(foreground = existing.foreground + bytes)
                } else {
                    existing.copy(background = existing.background + bytes)
                }
            }
            stats.close()
        }
        return map
    }

    @Suppress("DEPRECATION")
    private fun queryDailySeries(
        nsm: NetworkStatsManager,
        cycleStartMs: Long,
        nowMs: Long
    ): List<DailyDataPoint> {
        val msPerDay = 86_400_000L
        val elapsedDays = (((nowMs - cycleStartMs) / msPerDay).toInt() + 1).coerceIn(1, 31)
        val df = SimpleDateFormat("d", Locale.US)
        val points = ArrayList<DailyDataPoint>(elapsedDays)

        for (day in 0 until elapsedDays) {
            val dayStart = cycleStartMs + day * msPerDay
            val dayEnd = minOf(nowMs, dayStart + msPerDay - 1L)
            val mobile = queryDeviceTotal(nsm, ConnectivityManager.TYPE_MOBILE, dayStart, dayEnd)
            val wifi = queryDeviceTotal(nsm, ConnectivityManager.TYPE_WIFI, dayStart, dayEnd)
            points.add(
                DailyDataPoint(
                    dayIndex = day + 1,
                    label = df.format(Date(dayStart)),
                    mobileBytes = mobile,
                    wifiBytes = wifi
                )
            )
        }
        return points
    }

    private fun resolveUidLabel(pm: PackageManager, uid: Int): Pair<String, String> {
        if (uid == android.os.Process.SYSTEM_UID) return "android" to "Android System"
        if (uid < 10000) return "system_$uid" to "System Services"
        val packages = runCatching { pm.getPackagesForUid(uid) }.getOrNull()
        val pkg = packages?.firstOrNull() ?: return "uid_$uid" to "App #$uid"
        val appName = runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
        return pkg to appName
    }
}
