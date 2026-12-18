package com.example

import com.example.domain.DataForecast
import com.example.domain.DataUsageOverview
import com.example.domain.DiagnosticsCalculator
import com.example.domain.RamSummary
import com.example.domain.ScannedFileItem
import com.example.domain.StorageOverview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DiagnosticsCalculatorTest {

    @Test
    fun `sha256 detects identical content regardless of filename`() {
        val payload = "Pulse diagnostic duplicate payload 1234567890".toByteArray()
        val hashA = DiagnosticsCalculator.computeSha256(ByteArrayInputStream(payload))
        val hashB = DiagnosticsCalculator.computeSha256(ByteArrayInputStream(payload))
        val hashC = DiagnosticsCalculator.computeSha256(ByteArrayInputStream("Different".toByteArray()))

        assertEquals(hashA, hashB)
        assertFalse(hashA == hashC)
    }

    @Test
    fun `groupDuplicates keeps oldest copy and computes wasted bytes`() {
        val items = listOf(
            ScannedFileItem(
                id = "/sdcard/Download/photo_copy.jpg",
                name = "photo_copy.jpg",
                path = "/sdcard/Download/photo_copy.jpg",
                sizeBytes = 5_000_000L,
                lastModifiedMs = 2_000_000L,
                contentHash = "abc123"
            ),
            ScannedFileItem(
                id = "/sdcard/DCIM/IMG_001.jpg",
                name = "IMG_001.jpg",
                path = "/sdcard/DCIM/IMG_001.jpg",
                sizeBytes = 5_000_000L,
                lastModifiedMs = 1_000_000L,
                contentHash = "abc123"
            ),
            ScannedFileItem(
                id = "/sdcard/DCIM/IMG_002.jpg",
                name = "IMG_002.jpg",
                path = "/sdcard/DCIM/IMG_002.jpg",
                sizeBytes = 5_000_000L,
                lastModifiedMs = 3_000_000L,
                contentHash = "abc123"
            )
        )

        val groups = DiagnosticsCalculator.groupDuplicates(items)
        assertEquals(1, groups.size)
        val group = groups.first()
        assertEquals(10_000_000L, group.wastedBytes)
        assertEquals("IMG_001.jpg", group.items.first().name)
        assertTrue(group.items[0].isOriginalKeep)
        assertFalse(group.items[1].isOriginalKeep)
        assertFalse(group.items[2].isOriginalKeep)
    }

    @Test
    fun `groupSimilarPhotos clusters near-identical perceptual hashes`() {
        val photos = listOf(
            ScannedFileItem(
                id = "p1", name = "burst_1.jpg", path = "/DCIM/burst_1.jpg",
                sizeBytes = 2_000_000L, lastModifiedMs = 1000L, perceptualHash = 0b11110000L
            ),
            ScannedFileItem(
                id = "p2", name = "burst_2.jpg", path = "/DCIM/burst_2.jpg",
                sizeBytes = 2_100_000L, lastModifiedMs = 2000L, perceptualHash = 0b11110011L // hamming 2
            ),
            ScannedFileItem(
                id = "p3", name = "sunset.jpg", path = "/DCIM/sunset.jpg",
                sizeBytes = 3_000_000L, lastModifiedMs = 1500L, perceptualHash = 0x0F0F0F0F0F0F0F0FL
            )
        )

        val groups = DiagnosticsCalculator.groupSimilarPhotos(photos, exactDuplicateIds = emptySet())
        assertEquals(1, groups.size)
        assertEquals(2, groups.first().items.size)
        assertTrue(groups.first().items.first().isOriginalKeep)
        assertEquals("burst_1.jpg", groups.first().items.first().name)
    }

    @Test
    fun `weekly scan quota enforces 7 days for free tier and allows unlimited for plus`() {
        val now = 100L * 86_400_000L
        val twoDaysAgo = now - 2L * 86_400_000L
        val eightDaysAgo = now - 8L * 86_400_000L

        assertFalse(DiagnosticsCalculator.isFreeWeeklyScanAvailable(twoDaysAgo, isPulsePlus = false, nowMs = now))
        assertTrue(DiagnosticsCalculator.isFreeWeeklyScanAvailable(twoDaysAgo, isPulsePlus = true, nowMs = now))
        assertTrue(DiagnosticsCalculator.isFreeWeeklyScanAvailable(eightDaysAgo, isPulsePlus = false, nowMs = now))
        assertEquals(5, DiagnosticsCalculator.daysUntilNextFreeScan(twoDaysAgo, now))
    }

    @Test
    fun `health report score stays in 0 to 100 and rewards cleanup`() {
        val ram = RamSummary(usedPercent = 55)
        val storage = StorageOverview(usedPercent = 60, totalBytes = 100_000_000_000L, duplicateBytesEstimate = 0L)
        val data = DataUsageOverview(
            hasUsagePermission = true,
            forecast = DataForecast(
                projectedMobileEndOfCycleBytes = 10L * 1024 * 1024 * 1024,
                monthlyCapBytes = 20L * 1024 * 1024 * 1024
            )
        )

        val baseline = DiagnosticsCalculator.calculateHealthReport(
            ramSummary = ram,
            storageOverview = storage,
            dataOverview = data,
            storageFreedBytes = 0L,
            duplicatesRemovedCount = 0,
            backgroundAppsStoppedCount = 0,
            dataSavedBytes = 0L,
            lastScanAtMs = 0L,
            nowMs = 1_000_000_000L
        )
        val afterCleanup = DiagnosticsCalculator.calculateHealthReport(
            ramSummary = ram,
            storageOverview = storage,
            dataOverview = data,
            storageFreedBytes = 1_500_000_000L,
            duplicatesRemovedCount = 12,
            backgroundAppsStoppedCount = 3,
            dataSavedBytes = 0L,
            lastScanAtMs = 999_000_000L,
            nowMs = 1_000_000_000L
        )

        assertTrue(baseline.healthScore in 0..100)
        assertEquals(100, afterCleanup.healthScore)
        assertTrue(afterCleanup.healthScore > baseline.healthScore)
    }
}
