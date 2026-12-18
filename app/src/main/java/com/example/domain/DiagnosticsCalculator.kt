package com.example.domain

import android.graphics.Bitmap
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

object DiagnosticsCalculator {

    private const val ONE_KB = 1024.0
    private const val ONE_MB = ONE_KB * 1024.0
    private const val ONE_GB = ONE_MB * 1024.0

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= ONE_GB -> String.format(Locale.US, "%.1f GB", safe / ONE_GB)
            safe >= ONE_MB -> String.format(Locale.US, "%.1f MB", safe / ONE_MB)
            safe >= ONE_KB -> String.format(Locale.US, "%.0f KB", safe / ONE_KB)
            else -> "$safe B"
        }
    }

    fun computeSha256(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var read = inputStream.read(buffer)
        while (read != -1) {
            digest.update(buffer, 0, read)
            read = inputStream.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeQuickSignature(file: File): String {
        val size = file.length()
        if (size <= 16_384L) {
            return FileInputStream(file).use { computeSha256(it) }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val head = ByteArray(8192)
        val tail = ByteArray(8192)
        FileInputStream(file).use { stream ->
            val headRead = stream.read(head)
            if (headRead > 0) digest.update(head, 0, headRead)
            val skipBytes = size - 8192L
            if (skipBytes > 8192L) {
                var skippedTotal = 0L
                while (skippedTotal < skipBytes) {
                    val s = stream.skip(skipBytes - skippedTotal)
                    if (s <= 0L) break
                    skippedTotal += s
                }
                val tailRead = stream.read(tail)
                if (tailRead > 0) digest.update(tail, 0, tailRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Computes a 64-bit difference hash (dHash) on a 9x8 scaled grayscale grid.
     * Comparing horizontal gradients captures structural similarity across resized or burst shots.
     */
    fun computeDHash64(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val leftLuma = pixelLuminance(scaled.getPixel(x, y))
                val rightLuma = pixelLuminance(scaled.getPixel(x + 1, y))
                if (leftLuma > rightLuma) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        if (scaled != bitmap) {
            scaled.recycle()
        }
        return hash
    }

    private fun pixelLuminance(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    fun hammingDistance(a: Long, b: Long): Int {
        return java.lang.Long.bitCount(a xor b)
    }

    /**
     * Groups files with identical SHA-256 content hashes.
     * Always sorts oldest first and marks index 0 as originalKeep = true.
     */
    fun groupDuplicates(files: List<ScannedFileItem>): List<DuplicateFileGroup> {
        return files
            .filter { !it.contentHash.isNullOrBlank() }
            .groupBy { it.contentHash!! }
            .values
            .filter { it.size >= 2 }
            .map { group ->
                val sorted = group.sortedWith(
                    compareBy<ScannedFileItem> { it.lastModifiedMs }.thenBy { it.path }
                ).mapIndexed { index, item ->
                    item.copy(isOriginalKeep = index == 0)
                }
                val wasted = sorted.drop(1).sumOf { it.sizeBytes }
                DuplicateFileGroup(
                    groupId = "dup_${sorted.first().contentHash}",
                    label = sorted.first().name,
                    items = sorted,
                    wastedBytes = wasted
                )
            }
            .sortedByDescending { it.wastedBytes }
    }

    /**
     * Clusters visually similar photos using perceptual dHash Hamming distance.
     * Excludes exact content-hash duplicates so items aren't double-counted.
     */
    fun groupSimilarPhotos(
        photos: List<ScannedFileItem>,
        exactDuplicateIds: Set<String>,
        maxHammingDistance: Int = 6
    ): List<DuplicateFileGroup> {
        val candidates = photos
            .filter { it.perceptualHash != null && it.id !in exactDuplicateIds }
            .sortedBy { it.lastModifiedMs }

        val visited = BooleanArray(candidates.size)
        val groups = mutableListOf<DuplicateFileGroup>()

        for (i in candidates.indices) {
            if (visited[i]) continue
            val seed = candidates[i]
            val seedHash = seed.perceptualHash ?: continue
            val cluster = mutableListOf(seed)
            visited[i] = true

            for (j in i + 1 until candidates.size) {
                if (visited[j]) continue
                val other = candidates[j]
                val otherHash = other.perceptualHash ?: continue
                if (hammingDistance(seedHash, otherHash) <= maxHammingDistance) {
                    cluster.add(other)
                    visited[j] = true
                }
            }

            if (cluster.size >= 2) {
                val sorted = cluster.sortedWith(
                    compareBy<ScannedFileItem> { it.lastModifiedMs }.thenBy { it.path }
                ).mapIndexed { index, item ->
                    item.copy(isOriginalKeep = index == 0)
                }
                val wasted = sorted.drop(1).sumOf { it.sizeBytes }
                groups.add(
                    DuplicateFileGroup(
                        groupId = "sim_${sorted.first().id.hashCode()}",
                        label = "Similar shot • ${sorted.first().name}",
                        items = sorted,
                        wastedBytes = wasted
                    )
                )
            }
        }
        return groups.sortedByDescending { it.wastedBytes }
    }

    fun computeBillingCycleBounds(
        nowMs: Long,
        cycleStartDay: Int
    ): Pair<Long, Long> {
        val clampedDay = cycleStartDay.coerceIn(1, 28)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val currentDay = cal.get(Calendar.DAY_OF_MONTH)

        val startCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (currentDay < clampedDay) {
                add(Calendar.MONTH, -1)
            }
            set(Calendar.DAY_OF_MONTH, clampedDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
        }

        val endCal = Calendar.getInstance().apply {
            timeInMillis = startCal.timeInMillis
            add(Calendar.MONTH, 1)
            add(Calendar.MILLISECOND, -1)
        }

        return startCal.timeInMillis to endCal.timeInMillis
    }

    fun computePreviousCycleBounds(currentCycleStartMs: Long, cycleStartDay: Int): Pair<Long, Long> {
        val clampedDay = cycleStartDay.coerceIn(1, 28)
        val prevStart = Calendar.getInstance().apply {
            timeInMillis = currentCycleStartMs
            add(Calendar.MONTH, -1)
            set(Calendar.DAY_OF_MONTH, clampedDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
        }
        val prevEnd = Calendar.getInstance().apply {
            timeInMillis = currentCycleStartMs - 1L
        }
        return prevStart.timeInMillis to prevEnd.timeInMillis
    }

    fun buildDataForecast(
        nowMs: Long,
        cycleStartDay: Int,
        currentMobileBytes: Long,
        previousMobileBytes: Long,
        currentWifiBytes: Long,
        previousWifiBytes: Long,
        monthlyCapGb: Float,
        dailyPoints: List<DailyDataPoint>
    ): DataForecast {
        val (cycleStartMs, cycleEndMs) = computeBillingCycleBounds(nowMs, cycleStartDay)
        val msPerDay = 86_400_000L
        val totalDays = ((cycleEndMs - cycleStartMs + msPerDay - 1) / msPerDay).toInt().coerceIn(28, 31)
        val elapsedDays = (((nowMs - cycleStartMs) / msPerDay).toInt() + 1).coerceIn(1, totalDays)
        val dailyRate = currentMobileBytes / elapsedDays
        val projectedEnd = dailyRate * totalDays
        val capBytes = (monthlyCapGb * ONE_GB).toLong().coerceAtLeast(1L)

        return DataForecast(
            cycleStartMs = cycleStartMs,
            cycleEndMs = cycleEndMs,
            daysElapsed = elapsedDays,
            totalDaysInCycle = totalDays,
            currentMobileBytes = currentMobileBytes,
            previousMobileBytes = previousMobileBytes,
            currentWifiBytes = currentWifiBytes,
            previousWifiBytes = previousWifiBytes,
            dailyMobileRateBytes = dailyRate,
            projectedMobileEndOfCycleBytes = projectedEnd,
            monthlyCapBytes = capBytes,
            projectedOverCap = projectedEnd > capBytes,
            dailyPoints = dailyPoints
        )
    }

    fun calculateHealthReport(
        ramSummary: RamSummary,
        storageOverview: StorageOverview,
        dataOverview: DataUsageOverview,
        storageFreedBytes: Long,
        duplicatesRemovedCount: Int,
        backgroundAppsStoppedCount: Int,
        dataSavedBytes: Long,
        lastScanAtMs: Long,
        nowMs: Long
    ): HealthReportSummary {
        // 1. RAM Component (0..30)
        val ramScore = when {
            ramSummary.usedPercent <= 60 -> 30
            ramSummary.usedPercent >= 95 -> 6
            else -> (30 - ((ramSummary.usedPercent - 60) * 24f / 35f)).roundToInt()
        }.coerceIn(0, 30)

        // 2. Storage Component (0..35)
        val baseStorageScore = when {
            storageOverview.usedPercent <= 60 -> 35
            storageOverview.usedPercent >= 96 -> 5
            else -> (35 - ((storageOverview.usedPercent - 60) * 30f / 36f)).roundToInt()
        }
        val duplicatePenalty = if (storageOverview.totalBytes > 0L) {
            val dupRatio = storageOverview.duplicateBytesEstimate.toFloat() / storageOverview.totalBytes.toFloat()
            (dupRatio * 100f).roundToInt().coerceIn(0, 6)
        } else 0
        val storageScore = (baseStorageScore - duplicatePenalty).coerceIn(0, 35)

        // 3. Data Component (0..20)
        val capBytes = dataOverview.forecast.monthlyCapBytes.coerceAtLeast(1L)
        val projectedRatio = dataOverview.forecast.projectedMobileEndOfCycleBytes.toFloat() / capBytes.toFloat()
        val dataScore = when {
            !dataOverview.hasUsagePermission -> 15
            projectedRatio <= 0.75f -> 20
            projectedRatio >= 1.35f -> 5
            else -> (20 - ((projectedRatio - 0.75f) / 0.60f * 15f)).roundToInt()
        }.coerceIn(0, 20)

        // 4. Hygiene Component (0..15)
        val recentScanBonus = if (lastScanAtMs > 0L && (nowMs - lastScanAtMs) <= 7L * 86_400_000L) 4 else 0
        val actionBonus = when {
            storageFreedBytes > 0L || duplicatesRemovedCount > 0 -> 4
            backgroundAppsStoppedCount > 0 -> 2
            else -> 0
        }
        val hygieneScore = (7 + recentScanBonus + actionBonus).coerceIn(0, 15)

        val totalScore = (ramScore + storageScore + dataScore + hygieneScore).coerceIn(0, 100)
        val label = when {
            totalScore >= 80 -> "Healthy"
            totalScore >= 60 -> "Fair"
            else -> "Needs Attention"
        }

        val notes = buildList {
            if (ramSummary.usedPercent >= 80) {
                add("Memory usage is elevated at ${ramSummary.usedPercent}%.")
            } else {
                add("Memory headroom looks steady at ${100 - ramSummary.usedPercent}% free.")
            }
            if (storageOverview.usedPercent >= 85) {
                add("Storage is ${storageOverview.usedPercent}% full — reviewing duplicates and old screenshots can help.")
            } else {
                add("Storage capacity is comfortable (${storageOverview.usedPercent}% used).")
            }
            val flaggedBg = dataOverview.appUsages.count { it.isHighBackgroundConsumer }
            if (flaggedBg > 0) {
                add("$flaggedBg apps show notable background data activity.")
            }
        }

        val totalFlaggedBgBytes = dataOverview.appUsages
            .filter { it.isHighBackgroundConsumer }
            .sumOf { it.backgroundTotalBytes }

        return HealthReportSummary(
            generatedAtMs = nowMs,
            healthScore = totalScore,
            ramScoreComponent = ramScore,
            storageScoreComponent = storageScore,
            dataScoreComponent = dataScore,
            hygieneScoreComponent = hygieneScore,
            storageFreedBytes = storageFreedBytes,
            duplicatesRemovedCount = duplicatesRemovedCount,
            backgroundAppsStoppedCount = backgroundAppsStoppedCount,
            dataSavedBytes = dataSavedBytes,
            totalBackgroundDataFlaggedBytes = totalFlaggedBgBytes,
            scoreLabel = label,
            summaryNotes = notes
        )
    }

    fun isFreeWeeklyScanAvailable(lastScanAtMs: Long, isPulsePlus: Boolean, nowMs: Long): Boolean {
        if (isPulsePlus) return true
        if (lastScanAtMs <= 0L) return true
        val sevenDaysMs = 7L * 86_400_000L
        return (nowMs - lastScanAtMs) >= sevenDaysMs
    }

    fun daysUntilNextFreeScan(lastScanAtMs: Long, nowMs: Long): Int {
        if (lastScanAtMs <= 0L) return 0
        val sevenDaysMs = 7L * 86_400_000L
        val remaining = (lastScanAtMs + sevenDaysMs) - nowMs
        if (remaining <= 0L) return 0
        return ((remaining + 86_399_999L) / 86_400_000L).toInt().coerceIn(1, 7)
    }
}
