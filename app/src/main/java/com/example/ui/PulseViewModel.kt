package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.PlusPlanType
import com.example.data.PulsePreferencesRepository
import com.example.data.PulsePreferencesState
import com.example.domain.AnalyzerGroupType
import com.example.domain.BackgroundAppProcess
import com.example.domain.DataUsageOverview
import com.example.domain.DiagnosticsCalculator
import com.example.domain.HealthReportSummary
import com.example.domain.PermissionStatusSnapshot
import com.example.domain.RamSummary
import com.example.domain.ScanProgress
import com.example.domain.ScannedFileItem
import com.example.domain.StorageOverview
import com.example.domain.StorageScanResult
import com.example.system.DataUsageMonitor
import com.example.system.PermissionHelper
import com.example.system.ReportExporter
import com.example.system.StorageAnalyzerEngine
import com.example.system.SystemHealthRepository
import com.example.ui.theme.AppAccentColor
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PulseUiState(
    val prefs: PulsePreferencesState = PulsePreferencesState(),
    val permissions: PermissionStatusSnapshot = PermissionStatusSnapshot(),
    val isRefreshing: Boolean = false,
    val ramSummary: RamSummary = RamSummary(),
    val storageOverview: StorageOverview = StorageOverview(),
    val dataUsageOverview: DataUsageOverview = DataUsageOverview(),
    val backgroundApps: List<BackgroundAppProcess> = emptyList(),
    val selectedBackgroundPackages: Set<String> = emptySet(),
    val scanResult: StorageScanResult? = null,
    val isScanning: Boolean = false,
    val scanProgress: ScanProgress = ScanProgress(),
    val activeAnalyzerTab: AnalyzerGroupType = AnalyzerGroupType.DUPLICATES,
    val selectedFileIds: Set<String> = emptySet(),
    val pendingDeleteItems: List<ScannedFileItem> = emptyList(),
    val healthReport: HealthReportSummary = HealthReportSummary(),
    val showPrivacyModal: Boolean = false,
    val showPaywallSheet: Boolean = false,
    val showAppearanceSheet: Boolean = false,
    val paywallReason: String = "",
    val isExporting: Boolean = false,
    val statusMessage: String? = null
)

class PulseViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = PulsePreferencesRepository(appContext)
    private val systemHealthRepo = SystemHealthRepository(appContext)
    private val storageAnalyzer = StorageAnalyzerEngine(appContext, systemHealthRepo)
    private val dataUsageMonitor = DataUsageMonitor(appContext)
    private val reportExporter = ReportExporter(appContext)

    private val _uiState = MutableStateFlow(PulseUiState())
    val uiState: StateFlow<PulseUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            prefsRepo.state.collect { prefs ->
                _uiState.update { current ->
                    val permSnapshot = PermissionHelper.getSnapshot(appContext, prefs.safFolderUri)
                    val updated = current.copy(
                        prefs = prefs,
                        permissions = permSnapshot,
                        showPrivacyModal = !prefs.hasAcceptedPrivacy || current.showPrivacyModal
                    )
                    updated.copy(healthReport = buildReport(updated))
                }
            }
        }
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            val prefs = prefsRepo.state.first()
            val perms = PermissionHelper.getSnapshot(appContext, prefs.safFolderUri)

            val bgApps = systemHealthRepo.getBackgroundApps()
            val ram = systemHealthRepo.getRamSummary(backgroundAppsCountHint = bgApps.size)
            val dupEstimate = _uiState.value.scanResult?.let {
                it.duplicateWastedBytes + it.similarPhotosWastedBytes
            } ?: 0L
            val storage = systemHealthRepo.getStorageOverview(duplicateEstimateBytes = dupEstimate)
            val dataOverview = dataUsageMonitor.getDataUsageOverview(
                cycleStartDay = prefs.billingCycleStartDay,
                monthlyCapGb = prefs.monthlyDataCapGb
            )

            _uiState.update { current ->
                val next = current.copy(
                    isRefreshing = false,
                    permissions = perms,
                    ramSummary = ram,
                    storageOverview = storage,
                    dataUsageOverview = dataOverview,
                    backgroundApps = bgApps
                )
                next.copy(healthReport = buildReport(next))
            }
        }
    }

    fun acceptPrivacyStatement() {
        viewModelScope.launch {
            prefsRepo.acceptPrivacyStatement()
            _uiState.update { it.copy(showPrivacyModal = false) }
        }
    }

    fun openPrivacyModal() {
        _uiState.update { it.copy(showPrivacyModal = true) }
    }

    fun dismissPrivacyModal() {
        if (_uiState.value.prefs.hasAcceptedPrivacy) {
            _uiState.update { it.copy(showPrivacyModal = false) }
        }
    }

    fun onSafFolderPicked(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            prefsRepo.setSafFolderUri(uri.toString())
            refreshAll()
            showStatus("Folder access saved for on-device scanning.")
        }
    }

    fun selectAnalyzerTab(tab: AnalyzerGroupType) {
        _uiState.update { it.copy(activeAnalyzerTab = tab) }
    }

    fun startStorageScan() {
        val state = _uiState.value
        if (state.isScanning) return

        val nowMs = System.currentTimeMillis()
        val scanAllowed = DiagnosticsCalculator.isFreeWeeklyScanAvailable(
            lastScanAtMs = state.prefs.lastStorageScanTimestampMs,
            isPulsePlus = state.prefs.isPulsePlus,
            nowMs = nowMs
        )
        if (!scanAllowed) {
            val daysLeft = DiagnosticsCalculator.daysUntilNextFreeScan(
                lastScanAtMs = state.prefs.lastStorageScanTimestampMs,
                nowMs = nowMs
            )
            openUpgradeSheet("Your free weekly scan was used recently. Next free scan unlocks in $daysLeft day(s), or unlock unlimited on-demand scans with Pulse Plus.")
            return
        }

        if (!state.permissions.canScanStorage && !state.permissions.hasUsageStatsAccess) {
            showStatus("Grant storage or folder access to scan files on your device.")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanning = true,
                    scanProgress = ScanProgress(0, "Starting local scan..."),
                    selectedFileIds = emptySet()
                )
            }

            val result = storageAnalyzer.runFullScan(
                safTreeUriString = state.prefs.safFolderUri,
                onProgress = { progress ->
                    _uiState.update { it.copy(scanProgress = progress) }
                }
            )
            prefsRepo.recordStorageScan(result.scannedAtMs)
            val updatedStorage = systemHealthRepo.getStorageOverview(
                duplicateEstimateBytes = result.duplicateWastedBytes + result.similarPhotosWastedBytes
            )

            _uiState.update { current ->
                val next = current.copy(
                    isScanning = false,
                    scanResult = result,
                    storageOverview = updatedStorage
                )
                next.copy(healthReport = buildReport(next))
            }
            showStatus("Scanned ${result.filesScannedCount} files locally.")
        }
    }

    fun toggleFileSelection(item: ScannedFileItem) {
        if (item.isOriginalKeep) {
            showStatus("Oldest copy is kept by default to protect your original file.")
            return
        }
        _uiState.update { current ->
            val nextSet = current.selectedFileIds.toMutableSet()
            if (item.id in nextSet) {
                nextSet.remove(item.id)
            } else {
                nextSet.add(item.id)
            }
            current.copy(selectedFileIds = nextSet)
        }
    }

    fun selectAllDuplicatesKeepingOldest() {
        val result = _uiState.value.scanResult ?: return
        val nonOriginals = result.duplicateGroups
            .flatMap { it.items }
            .filter { !it.isOriginalKeep }
            .map { it.id }
        _uiState.update { it.copy(selectedFileIds = it.selectedFileIds + nonOriginals) }
    }

    fun selectAllSimilarKeepingOldest() {
        val result = _uiState.value.scanResult ?: return
        val nonOriginals = result.similarPhotoGroups
            .flatMap { it.items }
            .filter { !it.isOriginalKeep }
            .map { it.id }
        _uiState.update { it.copy(selectedFileIds = it.selectedFileIds + nonOriginals) }
    }

    fun clearFileSelection() {
        _uiState.update { it.copy(selectedFileIds = emptySet()) }
    }

    fun requestDeleteConfirmation() {
        val state = _uiState.value
        val result = state.scanResult ?: return
        val selectedIds = state.selectedFileIds
        if (selectedIds.isEmpty()) return

        val allItems = buildMap<String, ScannedFileItem> {
            result.duplicateGroups.flatMap { it.items }.forEach { put(it.id, it) }
            result.similarPhotoGroups.flatMap { it.items }.forEach { put(it.id, it) }
            result.largeFiles.forEach { put(it.id, it) }
            result.oldScreenshots.forEach { put(it.id, it) }
        }
        val toDelete = selectedIds.mapNotNull { allItems[it] }.filter { !it.isOriginalKeep }
        if (toDelete.isEmpty()) return
        _uiState.update { it.copy(pendingDeleteItems = toDelete) }
    }

    fun dismissDeleteConfirmation() {
        _uiState.update { it.copy(pendingDeleteItems = emptyList()) }
    }

    fun confirmDeletePendingItems() {
        val state = _uiState.value
        val items = state.pendingDeleteItems
        if (items.isEmpty()) return
        val currentResult = state.scanResult ?: return

        val dupIds = (currentResult.duplicateGroups + currentResult.similarPhotoGroups)
            .flatMap { it.items }
            .filter { !it.isOriginalKeep }
            .map { it.id }
            .toSet()

        viewModelScope.launch {
            val deletion = storageAnalyzer.deleteConfirmedItems(items, dupIds)
            if (deletion.deletedCount > 0) {
                prefsRepo.recordDeletedFiles(deletion.freedBytes, deletion.duplicatesRemovedCount)
            }

            val deletedSet = items.filter { it.name !in deletion.failedNames }.map { it.id }.toSet()
            val prunedResult = pruneDeletedFromResult(currentResult, deletedSet)
            val updatedStorage = systemHealthRepo.getStorageOverview(
                duplicateEstimateBytes = prunedResult.duplicateWastedBytes + prunedResult.similarPhotosWastedBytes
            )

            _uiState.update { current ->
                val next = current.copy(
                    scanResult = prunedResult,
                    selectedFileIds = current.selectedFileIds - deletedSet,
                    pendingDeleteItems = emptyList(),
                    storageOverview = updatedStorage
                )
                next.copy(healthReport = buildReport(next))
            }

            val msg = if (deletion.failedNames.isEmpty()) {
                "Deleted ${deletion.deletedCount} file(s), freed ${DiagnosticsCalculator.formatBytes(deletion.freedBytes)}."
            } else {
                "Freed ${DiagnosticsCalculator.formatBytes(deletion.freedBytes)}. ${deletion.failedNames.size} file(s) could not be removed."
            }
            showStatus(msg)
        }
    }

    private fun pruneDeletedFromResult(result: StorageScanResult, deletedIds: Set<String>): StorageScanResult {
        val newDupGroups = result.duplicateGroups.mapNotNull { g ->
            val remaining = g.items.filter { it.id !in deletedIds }
            if (remaining.size < 2) null
            else {
                val retagged = remaining.mapIndexed { idx, item -> item.copy(isOriginalKeep = idx == 0) }
                g.copy(items = retagged, wastedBytes = retagged.drop(1).sumOf { it.sizeBytes })
            }
        }
        val newSimGroups = result.similarPhotoGroups.mapNotNull { g ->
            val remaining = g.items.filter { it.id !in deletedIds }
            if (remaining.size < 2) null
            else {
                val retagged = remaining.mapIndexed { idx, item -> item.copy(isOriginalKeep = idx == 0) }
                g.copy(items = retagged, wastedBytes = retagged.drop(1).sumOf { it.sizeBytes })
            }
        }
        return result.copy(
            largeFiles = result.largeFiles.filter { it.id !in deletedIds },
            duplicateGroups = newDupGroups,
            similarPhotoGroups = newSimGroups,
            oldScreenshots = result.oldScreenshots.filter { it.id !in deletedIds }
        )
    }

    fun toggleBackgroundAppSelection(packageName: String) {
        _uiState.update { current ->
            val next = current.selectedBackgroundPackages.toMutableSet()
            if (packageName in next) next.remove(packageName) else next.add(packageName)
            current.copy(selectedBackgroundPackages = next)
        }
    }

    fun stopBackgroundApp(packageName: String) {
        viewModelScope.launch {
            val target = _uiState.value.backgroundApps.find { it.packageName == packageName }
            val stopped = systemHealthRepo.stopBackgroundApp(packageName)
            if (stopped) {
                prefsRepo.recordStoppedApps(1)
                val remaining = _uiState.value.backgroundApps.filterNot { it.packageName == packageName }
                val ram = systemHealthRepo.getRamSummary(backgroundAppsCountHint = remaining.size)
                _uiState.update { current ->
                    val next = current.copy(
                        backgroundApps = remaining,
                        selectedBackgroundPackages = current.selectedBackgroundPackages - packageName,
                        ramSummary = ram
                    )
                    next.copy(healthReport = buildReport(next))
                }
                showStatus("Temporarily stopped ${target?.appName ?: packageName}.")
            }
        }
    }

    fun stopSelectedBackgroundApps() {
        val selected = _uiState.value.selectedBackgroundPackages.toList()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            var count = 0
            for (pkg in selected) {
                if (systemHealthRepo.stopBackgroundApp(pkg)) count++
            }
            if (count > 0) {
                prefsRepo.recordStoppedApps(count)
            }
            val remaining = _uiState.value.backgroundApps.filterNot { it.packageName in selected }
            val ram = systemHealthRepo.getRamSummary(backgroundAppsCountHint = remaining.size)
            _uiState.update { current ->
                val next = current.copy(
                    backgroundApps = remaining,
                    selectedBackgroundPackages = emptySet(),
                    ramSummary = ram
                )
                next.copy(healthReport = buildReport(next))
            }
            showStatus("Temporarily stopped $count background app(s).")
        }
    }

    fun updateBillingSettings(startDay: Int, monthlyCapGb: Float) {
        viewModelScope.launch {
            prefsRepo.updateBillingSettings(startDay, monthlyCapGb)
            refreshAll()
            showStatus("Updated billing cycle settings.")
        }
    }

    fun openUpgradeSheet(reason: String) {
        _uiState.update { it.copy(showPaywallSheet = true, paywallReason = reason) }
    }

    fun dismissUpgradeSheet() {
        _uiState.update { it.copy(showPaywallSheet = false) }
    }

    fun openAppearanceSheet() {
        _uiState.update { it.copy(showAppearanceSheet = true) }
    }

    fun dismissAppearanceSheet() {
        _uiState.update { it.copy(showAppearanceSheet = false) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            prefsRepo.setThemeMode(mode)
        }
    }

    fun setAccentColor(accent: AppAccentColor) {
        viewModelScope.launch {
            prefsRepo.setAccentColor(accent)
        }
    }

    fun selectPlusPlan(planType: PlusPlanType) {
        viewModelScope.launch {
            prefsRepo.setPulsePlusPlan(planType)
            _uiState.update { it.copy(showPaywallSheet = false) }
            val msg = if (planType == PlusPlanType.FREE) {
                "Switched back to Free tier."
            } else {
                "${planType.label} active — unlimited scans, forecasting, and report export unlocked."
            }
            showStatus(msg)
        }
    }

    fun exportReportAsPng() {
        val state = _uiState.value
        if (!state.prefs.isPulsePlus) {
            openUpgradeSheet("Exporting shareable PNG and PDF health reports is part of Pulse Plus.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            runCatching {
                val uri = reportExporter.exportPng(state.healthReport)
                reportExporter.launchShareSheet(uri, "image/png", "Share Pulse Health Report (PNG)")
            }.onFailure {
                showStatus("Could not export PNG report.")
            }
            _uiState.update { it.copy(isExporting = false) }
        }
    }

    fun exportReportAsPdf() {
        val state = _uiState.value
        if (!state.prefs.isPulsePlus) {
            openUpgradeSheet("Exporting shareable PNG and PDF health reports is part of Pulse Plus.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            runCatching {
                val uri = reportExporter.exportPdf(state.healthReport)
                reportExporter.launchShareSheet(uri, "application/pdf", "Share Pulse Health Report (PDF)")
            }.onFailure {
                showStatus("Could not export PDF report.")
            }
            _uiState.update { it.copy(isExporting = false) }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private fun buildReport(state: PulseUiState): HealthReportSummary {
        return DiagnosticsCalculator.calculateHealthReport(
            ramSummary = state.ramSummary,
            storageOverview = state.storageOverview,
            dataOverview = state.dataUsageOverview,
            storageFreedBytes = state.prefs.weeklyStorageFreedBytes,
            duplicatesRemovedCount = state.prefs.weeklyDuplicatesRemoved,
            backgroundAppsStoppedCount = state.prefs.weeklyAppsStopped,
            dataSavedBytes = state.prefs.weeklyDataSavedBytes,
            lastScanAtMs = state.prefs.lastStorageScanTimestampMs,
            nowMs = System.currentTimeMillis()
        )
    }
}
