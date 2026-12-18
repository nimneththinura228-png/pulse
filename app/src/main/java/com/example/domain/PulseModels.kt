package com.example.domain

enum class HealthStatus {
    HEALTHY,
    CAUTION,
    ATTENTION
}

enum class StorageCategory(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    APPS("Apps"),
    DOCUMENTS("Documents"),
    CACHE("Cache"),
    OTHER("System & Other")
}

data class StorageCategorySlice(
    val category: StorageCategory,
    val bytes: Long
)

data class RamSummary(
    val totalBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val usedPercent: Int = 0,
    val lowMemory: Boolean = false,
    val thresholdBytes: Long = 0L,
    val activeBackgroundCount: Int = 0,
    val status: HealthStatus = HealthStatus.HEALTHY,
    val insight: String = "Checking device memory..."
)

data class StorageOverview(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val usedPercent: Int = 0,
    val categories: List<StorageCategorySlice> = emptyList(),
    val duplicateBytesEstimate: Long = 0L,
    val cacheBytes: Long = 0L,
    val status: HealthStatus = HealthStatus.HEALTHY,
    val insight: String = "Checking storage breakdown..."
)

data class ScannedFileItem(
    val id: String,
    val name: String,
    val path: String,
    val contentUri: String? = null,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String = "",
    val contentHash: String? = null,
    val perceptualHash: Long? = null,
    val isOriginalKeep: Boolean = false
)

data class DuplicateFileGroup(
    val groupId: String,
    val label: String,
    val items: List<ScannedFileItem>,
    val wastedBytes: Long
)

data class AppCacheEntry(
    val packageName: String,
    val appName: String,
    val cacheBytes: Long,
    val appAndDataBytes: Long
)

enum class AnalyzerGroupType(val title: String, val subtitle: String) {
    DUPLICATES("Duplicate files", "SHA-256 content match • Oldest copy kept"),
    SIMILAR_PHOTOS("Similar photos", "Near-identical shots • Oldest kept"),
    LARGE_FILES("Large files", "Files 25 MB or larger"),
    OLD_SCREENSHOTS("Old screenshots", "Screenshots older than 30 days"),
    APP_CACHES("App caches", "Temporary cache reported by Android")
}

data class ScanProgress(
    val filesExamined: Int = 0,
    val currentStage: String = "Preparing scan..."
)

data class StorageScanResult(
    val scannedAtMs: Long = 0L,
    val filesScannedCount: Int = 0,
    val largeFiles: List<ScannedFileItem> = emptyList(),
    val duplicateGroups: List<DuplicateFileGroup> = emptyList(),
    val similarPhotoGroups: List<DuplicateFileGroup> = emptyList(),
    val oldScreenshots: List<ScannedFileItem> = emptyList(),
    val appCaches: List<AppCacheEntry> = emptyList()
) {
    val duplicateWastedBytes: Long
        get() = duplicateGroups.sumOf { it.wastedBytes }

    val similarPhotosWastedBytes: Long
        get() = similarPhotoGroups.sumOf { it.wastedBytes }

    val largeFilesBytes: Long
        get() = largeFiles.sumOf { it.sizeBytes }

    val oldScreenshotsBytes: Long
        get() = oldScreenshots.sumOf { it.sizeBytes }

    val appCachesBytes: Long
        get() = appCaches.sumOf { it.cacheBytes }

    val totalReclaimableBytes: Long
        get() = duplicateWastedBytes + similarPhotosWastedBytes + oldScreenshotsBytes + appCachesBytes
}

data class DeletionResult(
    val deletedCount: Int,
    val freedBytes: Long,
    val duplicatesRemovedCount: Int,
    val failedNames: List<String>
)

data class BackgroundAppProcess(
    val packageName: String,
    val appName: String,
    val memoryBytes: Long,
    val isLivePss: Boolean,
    val lastUsedMs: Long,
    val isSystemApp: Boolean,
    val importanceLabel: String
)

data class AppDataUsage(
    val uid: Int,
    val packageName: String,
    val appName: String,
    val mobileForegroundBytes: Long,
    val mobileBackgroundBytes: Long,
    val wifiForegroundBytes: Long,
    val wifiBackgroundBytes: Long,
    val prevMonthMobileBytes: Long,
    val prevMonthWifiBytes: Long
) {
    val mobileTotalBytes: Long
        get() = mobileForegroundBytes + mobileBackgroundBytes

    val wifiTotalBytes: Long
        get() = wifiForegroundBytes + wifiBackgroundBytes

    val totalBytes: Long
        get() = mobileTotalBytes + wifiTotalBytes

    val backgroundTotalBytes: Long
        get() = mobileBackgroundBytes + wifiBackgroundBytes

    val backgroundRatio: Float
        get() = if (totalBytes > 0L) backgroundTotalBytes.toFloat() / totalBytes.toFloat() else 0f

    val isHighBackgroundConsumer: Boolean
        get() = (mobileBackgroundBytes >= 50L * 1024 * 1024) ||
            (totalBytes >= 20L * 1024 * 1024 && backgroundRatio >= 0.35f)
}

data class DailyDataPoint(
    val dayIndex: Int,
    val label: String,
    val mobileBytes: Long,
    val wifiBytes: Long
)

data class DataForecast(
    val cycleStartMs: Long = 0L,
    val cycleEndMs: Long = 0L,
    val daysElapsed: Int = 1,
    val totalDaysInCycle: Int = 30,
    val currentMobileBytes: Long = 0L,
    val previousMobileBytes: Long = 0L,
    val currentWifiBytes: Long = 0L,
    val previousWifiBytes: Long = 0L,
    val dailyMobileRateBytes: Long = 0L,
    val projectedMobileEndOfCycleBytes: Long = 0L,
    val monthlyCapBytes: Long = 20L * 1024 * 1024 * 1024,
    val projectedOverCap: Boolean = false,
    val dailyPoints: List<DailyDataPoint> = emptyList()
)

data class DataUsageOverview(
    val currentMobileBytes: Long = 0L,
    val previousMobileBytes: Long = 0L,
    val currentWifiBytes: Long = 0L,
    val previousWifiBytes: Long = 0L,
    val backgroundMobileBytes: Long = 0L,
    val appUsages: List<AppDataUsage> = emptyList(),
    val forecast: DataForecast = DataForecast(),
    val status: HealthStatus = HealthStatus.HEALTHY,
    val insight: String = "Checking mobile and Wi-Fi usage...",
    val hasUsagePermission: Boolean = false
)

data class HealthReportSummary(
    val generatedAtMs: Long = 0L,
    val healthScore: Int = 85,
    val ramScoreComponent: Int = 25,
    val storageScoreComponent: Int = 30,
    val dataScoreComponent: Int = 18,
    val hygieneScoreComponent: Int = 12,
    val storageFreedBytes: Long = 0L,
    val duplicatesRemovedCount: Int = 0,
    val backgroundAppsStoppedCount: Int = 0,
    val dataSavedBytes: Long = 0L,
    val totalBackgroundDataFlaggedBytes: Long = 0L,
    val scoreLabel: String = "Good",
    val summaryNotes: List<String> = emptyList()
)

data class PermissionStatusSnapshot(
    val hasUsageStatsAccess: Boolean = false,
    val hasStorageAccess: Boolean = false,
    val hasSafFolderAccess: Boolean = false
) {
    val canScanStorage: Boolean
        get() = hasStorageAccess || hasSafFolderAccess
}
