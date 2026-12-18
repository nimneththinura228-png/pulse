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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.DiagnosticsCalculator
import com.example.domain.HealthStatus
import com.example.ui.PulseUiState
import com.example.ui.components.HealthStatusPill
import com.example.ui.components.InsightRow
import com.example.ui.components.PermissionExplainCard
import com.example.ui.components.SegmentedStorageBar
import com.example.ui.components.healthPaletteFor
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricSmall
import com.example.ui.theme.PulseThemeTokens

@Composable
fun DashboardScreen(
    uiState: PulseUiState,
    onNavigateToRam: () -> Unit,
    onNavigateToStorage: () -> Unit,
    onNavigateToData: () -> Unit,
    onNavigateToReport: () -> Unit,
    onRequestUsagePermission: () -> Unit,
    onStartScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val nowMs = System.currentTimeMillis()
    val scanAvailable = DiagnosticsCalculator.isFreeWeeklyScanAvailable(
        lastScanAtMs = uiState.prefs.lastStorageScanTimestampMs,
        isPulsePlus = uiState.prefs.isPulsePlus,
        nowMs = nowMs
    )
    val daysUntilNext = DiagnosticsCalculator.daysUntilNextFreeScan(
        lastScanAtMs = uiState.prefs.lastStorageScanTimestampMs,
        nowMs = nowMs
    )

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 700.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!uiState.permissions.hasUsageStatsAccess) {
                item {
                    PermissionExplainCard(
                        title = "Usage Access recommended",
                        explanation = "Pulse uses Android's Usage Access solely on-device to measure per-app cache sizes, recent background activity, and mobile vs. Wi-Fi usage.",
                        primaryLabel = "Enable Usage Access",
                        onPrimaryClick = onRequestUsagePermission,
                        modifier = Modifier.testTag("dashboard_usage_permission_card")
                    )
                }
            }

            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Device Health Score",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = "${uiState.healthReport.healthScore}",
                                        style = MonoMetricLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = " / 100 • ${uiState.healthReport.scoreLabel}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 3.dp)
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onNavigateToReport,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dashboard_view_report_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Assessment,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Report")
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = {
                                onNavigateToStorage()
                                onStartScan()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_run_scan_button"),
                            shape = MaterialTheme.shapes.small,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CleaningServices,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val btnText = when {
                                uiState.prefs.isPulsePlus -> "Run Storage & Duplicate Scan"
                                scanAvailable -> "Run Free Weekly Scan"
                                else -> "Weekly Scan Used • Next in ${daysUntilNext}d"
                            }
                            Text(btnText)
                        }
                    }
                }
            }

            item {
                val ram = uiState.ramSummary
                DiagnosticMetricCard(
                    title = "Memory (RAM)",
                    icon = Icons.Outlined.Memory,
                    primaryValue = "${DiagnosticsCalculator.formatBytes(ram.usedBytes)} / ${DiagnosticsCalculator.formatBytes(ram.totalBytes)}",
                    badgeText = "${ram.usedPercent}% used",
                    status = ram.status,
                    insight = ram.insight,
                    onClick = onNavigateToRam,
                    testTag = "dashboard_ram_card"
                ) {
                    val palette = healthPaletteFor(ram.status)
                    LinearProgressIndicator(
                        progress = { (ram.usedPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = palette.accent,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${DiagnosticsCalculator.formatBytes(ram.availableBytes)} free",
                            style = MonoMetricSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${ram.activeBackgroundCount} background apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                val storage = uiState.storageOverview
                DiagnosticMetricCard(
                    title = "Storage",
                    icon = Icons.Outlined.Storage,
                    primaryValue = "${DiagnosticsCalculator.formatBytes(storage.usedBytes)} / ${DiagnosticsCalculator.formatBytes(storage.totalBytes)}",
                    badgeText = "${storage.usedPercent}% full",
                    status = storage.status,
                    insight = storage.insight,
                    onClick = onNavigateToStorage,
                    testTag = "dashboard_storage_card"
                ) {
                    SegmentedStorageBar(
                        slices = storage.categories,
                        totalBytes = storage.totalBytes
                    )
                }
            }

            item {
                val data = uiState.dataUsageOverview
                DiagnosticMetricCard(
                    title = "Mobile Data",
                    icon = Icons.Outlined.CellTower,
                    primaryValue = DiagnosticsCalculator.formatBytes(data.currentMobileBytes),
                    badgeText = "vs ${DiagnosticsCalculator.formatBytes(data.previousMobileBytes)} last mo",
                    status = data.status,
                    insight = data.insight,
                    onClick = onNavigateToData,
                    testTag = "dashboard_data_card"
                ) {
                    val maxRef = maxOf(
                        data.currentMobileBytes,
                        data.previousMobileBytes,
                        data.forecast.monthlyCapBytes,
                        1L
                    )
                    val currentRatio = (data.currentMobileBytes.toFloat() / maxRef.toFloat()).coerceIn(0f, 1f)
                    val prevRatio = (data.previousMobileBytes.toFloat() / maxRef.toFloat()).coerceIn(0f, 1f)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComparisonBarRow(
                            label = "This cycle",
                            valueText = DiagnosticsCalculator.formatBytes(data.currentMobileBytes),
                            fraction = currentRatio,
                            color = healthPaletteFor(data.status).accent
                        )
                        ComparisonBarRow(
                            label = "Last cycle",
                            valueText = DiagnosticsCalculator.formatBytes(data.previousMobileBytes),
                            fraction = prevRatio,
                            color = PulseThemeTokens.colors.chartSecondary.copy(alpha = 0.75f)
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun DiagnosticMetricCard(
    title: String,
    icon: ImageVector,
    primaryValue: String,
    badgeText: String,
    status: HealthStatus,
    insight: String,
    onClick: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    val palette = healthPaletteFor(status)
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HealthStatusPill(status = status)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Open $title details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = primaryValue,
                    style = MonoMetricLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = badgeText,
                    style = MonoMetricSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            content()
            Spacer(modifier = Modifier.height(14.dp))
            InsightRow(insight = insight, accent = palette.accent)
        }
    }
}

@Composable
private fun ComparisonBarRow(
    label: String,
    valueText: String,
    fraction: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = valueText, style = MonoMetricSmall, color = MaterialTheme.colorScheme.onSurface)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round
        )
    }
}
