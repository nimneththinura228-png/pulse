package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.AnalyzerGroupType
import com.example.domain.AppCacheEntry
import com.example.domain.DiagnosticsCalculator
import com.example.domain.DuplicateFileGroup
import com.example.domain.ScannedFileItem
import com.example.ui.PulseUiState
import com.example.ui.components.PermissionExplainCard
import com.example.ui.theme.MonoMetricSmall
import com.example.ui.theme.PulseThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StorageAnalyzerScreen(
    uiState: PulseUiState,
    onSelectTab: (AnalyzerGroupType) -> Unit,
    onStartScan: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onPickSafFolder: () -> Unit,
    onOpenAppStorageSettings: (String) -> Unit,
    onToggleFileSelection: (ScannedFileItem) -> Unit,
    onSelectAllDuplicatesKeepOldest: () -> Unit,
    onSelectAllSimilarKeepOldest: () -> Unit,
    onClearSelection: () -> Unit,
    onReviewAndDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scanResult = uiState.scanResult
    val selectedIds = uiState.selectedFileIds

    val selectedBytes = if (scanResult == null) 0L else {
        val map = buildMap {
            scanResult.duplicateGroups.flatMap { it.items }.forEach { put(it.id, it.sizeBytes) }
            scanResult.similarPhotoGroups.flatMap { it.items }.forEach { put(it.id, it.sizeBytes) }
            scanResult.largeFiles.forEach { put(it.id, it.sizeBytes) }
            scanResult.oldScreenshots.forEach { put(it.id, it.sizeBytes) }
        }
        selectedIds.sumOf { map[it] ?: 0L }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 700.dp)
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!uiState.permissions.canScanStorage) {
                    item {
                        PermissionExplainCard(
                            title = "Storage access needed for file scan",
                            explanation = "Pulse hashes files locally (SHA-256) to find true duplicates, large files, and old screenshots. Grant All Files Access or choose a specific folder.",
                            primaryLabel = "Grant File Access",
                            onPrimaryClick = onRequestStoragePermission,
                            secondaryLabel = "Pick Folder",
                            onSecondaryClick = onPickSafFolder,
                            modifier = Modifier.testTag("storage_permission_card")
                        )
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (scanResult == null) "On-Device Storage Analyzer"
                                        else "${DiagnosticsCalculator.formatBytes(scanResult.totalReclaimableBytes)} reclaimable",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val sub = if (scanResult == null) {
                                        "Uses SHA-256 content hashing — never deletes originals"
                                    } else {
                                        "${scanResult.filesScannedCount} files indexed • Oldest copy protected"
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = onStartScan,
                                    enabled = !uiState.isScanning,
                                    shape = MaterialTheme.shapes.small,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("storage_scan_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CleaningServices,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (uiState.isScanning) "Scanning..." else if (scanResult == null) "Scan" else "Rescan")
                                }
                            }

                            if (uiState.isScanning) {
                                Spacer(modifier = Modifier.height(12.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = uiState.scanProgress.currentStage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(AnalyzerGroupType.entries) { group ->
                            val groupBytes = when (group) {
                                AnalyzerGroupType.DUPLICATES -> scanResult?.duplicateWastedBytes ?: 0L
                                AnalyzerGroupType.SIMILAR_PHOTOS -> scanResult?.similarPhotosWastedBytes ?: 0L
                                AnalyzerGroupType.LARGE_FILES -> scanResult?.largeFilesBytes ?: 0L
                                AnalyzerGroupType.OLD_SCREENSHOTS -> scanResult?.oldScreenshotsBytes ?: 0L
                                AnalyzerGroupType.APP_CACHES -> scanResult?.appCachesBytes ?: 0L
                            }
                            FilterChip(
                                selected = uiState.activeAnalyzerTab == group,
                                onClick = { onSelectTab(group) },
                                label = {
                                    val sizeHint = if (scanResult != null) " (${DiagnosticsCalculator.formatBytes(groupBytes)})" else ""
                                    Text("${group.title}$sizeHint")
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("analyzer_tab_${group.name.lowercase()}")
                            )
                        }
                    }
                }

                item {
                    val active = uiState.activeAnalyzerTab
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = active.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = active.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (scanResult != null && active == AnalyzerGroupType.DUPLICATES && scanResult.duplicateGroups.isNotEmpty()) {
                            TextButton(
                                onClick = onSelectAllDuplicatesKeepOldest,
                                modifier = Modifier.testTag("select_duplicate_copies_button")
                            ) {
                                Text("Select copies")
                            }
                        } else if (scanResult != null && active == AnalyzerGroupType.SIMILAR_PHOTOS && scanResult.similarPhotoGroups.isNotEmpty()) {
                            TextButton(
                                onClick = onSelectAllSimilarKeepOldest,
                                modifier = Modifier.testTag("select_similar_copies_button")
                            ) {
                                Text("Select extra shots")
                            }
                        }
                    }
                }

                if (scanResult == null) {
                    item {
                        EmptyScanCard(
                            onStartScan = onStartScan,
                            canScan = uiState.permissions.canScanStorage || uiState.permissions.hasUsageStatsAccess
                        )
                    }
                } else {
                    when (uiState.activeAnalyzerTab) {
                        AnalyzerGroupType.DUPLICATES -> {
                            if (scanResult.duplicateGroups.isEmpty()) {
                                item { CleanCategoryNotice("No duplicate files detected by SHA-256 hash.") }
                            } else {
                                items(scanResult.duplicateGroups, key = { it.groupId }) { group ->
                                    DuplicateGroupCard(
                                        group = group,
                                        selectedIds = selectedIds,
                                        onToggleItem = onToggleFileSelection
                                    )
                                }
                            }
                        }

                        AnalyzerGroupType.SIMILAR_PHOTOS -> {
                            if (scanResult.similarPhotoGroups.isEmpty()) {
                                item { CleanCategoryNotice("No near-identical photo clusters found.") }
                            } else {
                                items(scanResult.similarPhotoGroups, key = { it.groupId }) { group ->
                                    DuplicateGroupCard(
                                        group = group,
                                        selectedIds = selectedIds,
                                        onToggleItem = onToggleFileSelection
                                    )
                                }
                            }
                        }

                        AnalyzerGroupType.LARGE_FILES -> {
                            if (scanResult.largeFiles.isEmpty()) {
                                item { CleanCategoryNotice("No files 25 MB or larger found.") }
                            } else {
                                items(scanResult.largeFiles, key = { it.id }) { file ->
                                    SelectableFileRow(
                                        item = file,
                                        isSelected = file.id in selectedIds,
                                        onToggle = { onToggleFileSelection(file) }
                                    )
                                }
                            }
                        }

                        AnalyzerGroupType.OLD_SCREENSHOTS -> {
                            if (scanResult.oldScreenshots.isEmpty()) {
                                item { CleanCategoryNotice("No screenshots older than 30 days found.") }
                            } else {
                                items(scanResult.oldScreenshots, key = { it.id }) { file ->
                                    SelectableFileRow(
                                        item = file,
                                        isSelected = file.id in selectedIds,
                                        onToggle = { onToggleFileSelection(file) }
                                    )
                                }
                            }
                        }

                        AnalyzerGroupType.APP_CACHES -> {
                            if (!uiState.permissions.hasUsageStatsAccess) {
                                item {
                                    CleanCategoryNotice("Enable Usage Access on the Overview tab to inspect per-app cache sizes.")
                                }
                            } else if (scanResult.appCaches.isEmpty()) {
                                item { CleanCategoryNotice("No app caches above 1 MB reported.") }
                            } else {
                                items(scanResult.appCaches, key = { it.packageName }) { entry ->
                                    AppCacheRow(
                                        entry = entry,
                                        onOpenSettings = { onOpenAppStorageSettings(entry.packageName) }
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }

            if (selectedIds.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${selectedIds.size} selected",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${DiagnosticsCalculator.formatBytes(selectedBytes)} to free",
                                style = MonoMetricSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(onClick = onClearSelection) {
                            Text("Clear")
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = onReviewAndDelete,
                            colors = ButtonDefaults.buttonColors(containerColor = PulseThemeTokens.colors.healthCoral),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("review_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Review")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateFileGroup,
    selectedIds: Set<String>,
    onToggleItem: (ScannedFileItem) -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${group.items.size} copies • ${group.label}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${DiagnosticsCalculator.formatBytes(group.wastedBytes)} extra",
                    style = MonoMetricSmall,
                    color = PulseThemeTokens.colors.healthAmber
                )
            }

            group.items.forEach { item ->
                SelectableFileRow(
                    item = item,
                    isSelected = item.id in selectedIds,
                    onToggle = { onToggleItem(item) }
                )
            }
        }
    }
}

@Composable
private fun SelectableFileRow(
    item: ScannedFileItem,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    val dateLabel = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(item.lastModifiedMs))
    val tokens = PulseThemeTokens.colors
    Surface(
        onClick = onToggle,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.isOriginalKeep) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "Oldest original kept by default",
                        tint = tokens.healthGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggle() },
                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isOriginalKeep) {
                        Surface(
                            color = tokens.healthGreenContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Original • Kept",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.healthGreen,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "$dateLabel • ${item.path}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = DiagnosticsCalculator.formatBytes(item.sizeBytes),
                style = MonoMetricSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun AppCacheRow(
    entry: AppCacheEntry,
    onOpenSettings: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.appName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Cache: ${DiagnosticsCalculator.formatBytes(entry.cacheBytes)}",
                    style = MonoMetricSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            OutlinedButton(
                onClick = onOpenSettings,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("App Info")
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open system storage settings for ${entry.appName}",
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyScanCard(onStartScan: () -> Unit, canScan: Boolean) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.Verified,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Ready to analyze storage",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Pulse computes SHA-256 content hashes locally to find exact duplicates, near-identical photos, large files, and old screenshots without touching originals.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (canScan) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onStartScan,
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Start Storage Scan")
                }
            }
        }
    }
}

@Composable
private fun CleanCategoryNotice(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Verified,
                contentDescription = null,
                tint = PulseThemeTokens.colors.healthGreen,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
