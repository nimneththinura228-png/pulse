package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.AppDataUsage
import com.example.domain.DataForecast
import com.example.domain.DiagnosticsCalculator
import com.example.ui.PulseUiState
import com.example.ui.components.HealthStatusPill
import com.example.ui.components.PermissionExplainCard
import com.example.ui.components.ProLockBadge
import com.example.ui.theme.MonoMetricMedium
import com.example.ui.theme.MonoMetricSmall
import com.example.ui.theme.PulseThemeTokens
import kotlin.math.roundToInt

@Composable
fun DataUsageScreen(
    uiState: PulseUiState,
    onRequestUsagePermission: () -> Unit,
    onOpenUpgradeSheet: (String) -> Unit,
    onSaveBillingSettings: (Int, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val data = uiState.dataUsageOverview
    var showCycleDialog by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 700.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!data.hasUsagePermission) {
                item {
                    PermissionExplainCard(
                        title = "Usage Access required for network statistics",
                        explanation = "Android requires Usage Access to query NetworkStatsManager for mobile vs. Wi-Fi usage and detect background data per app.",
                        primaryLabel = "Grant Usage Access",
                        onPrimaryClick = onRequestUsagePermission,
                        modifier = Modifier.testTag("data_usage_permission_card")
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NetworkTotalCard(
                        title = "Mobile Data",
                        currentBytes = data.currentMobileBytes,
                        previousBytes = data.previousMobileBytes,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    NetworkTotalCard(
                        title = "Wi-Fi Data",
                        currentBytes = data.currentWifiBytes,
                        previousBytes = data.previousWifiBytes,
                        accent = PulseThemeTokens.colors.chartSecondary,
                        modifier = Modifier.weight(1f)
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
                                    text = "Billing Cycle Forecast",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Day ${data.forecast.daysElapsed} of ${data.forecast.totalDaysInCycle} • ${uiState.prefs.monthlyDataCapGb.toInt()} GB monthly target",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { showCycleDialog = true },
                                modifier = Modifier.testTag("billing_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = "Configure billing cycle and data cap",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (uiState.prefs.isPulsePlus) {
                            ForecastDetailBody(forecast = data.forecast)
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "See your projected end-of-cycle mobile usage, daily burn rate, and cap alerts with Pulse Plus.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    ProLockBadge(
                                        label = "Unlock Data Forecasting",
                                        onClick = {
                                            onOpenUpgradeSheet("Billing-cycle projections and daily trend forecasting are included in Pulse Plus.")
                                        },
                                        modifier = Modifier.testTag("unlock_forecast_button")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Top Consumers (${data.appUsages.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    HealthStatusPill(status = data.status)
                }
            }

            if (data.appUsages.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (data.hasUsagePermission) "No app network traffic above 100 KB recorded in this cycle."
                            else "Grant Usage Access above to inspect per-app mobile, Wi-Fi, and background consumption.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                val maxTotal = data.appUsages.maxOf { it.totalBytes }.coerceAtLeast(1L)
                items(data.appUsages.take(35), key = { "${it.uid}_${it.packageName}" }) { app ->
                    AppDataUsageRow(app = app, maxBytes = maxTotal)
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    if (showCycleDialog) {
        BillingCycleConfigDialog(
            initialStartDay = uiState.prefs.billingCycleStartDay,
            initialCapGb = uiState.prefs.monthlyDataCapGb,
            onDismiss = { showCycleDialog = false },
            onSave = { day, cap ->
                showCycleDialog = false
                onSaveBillingSettings(day, cap)
            }
        )
    }
}

@Composable
private fun NetworkTotalCard(
    title: String,
    currentBytes: Long,
    previousBytes: Long,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = DiagnosticsCalculator.formatBytes(currentBytes),
                style = MonoMetricMedium,
                color = accent
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Prev: ${DiagnosticsCalculator.formatBytes(previousBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = PulseThemeTokens.colors.textTertiary
            )
        }
    }
}

@Composable
private fun ForecastDetailBody(forecast: DataForecast) {
    val tokens = PulseThemeTokens.colors
    val projectedColor = if (forecast.projectedOverCap) tokens.healthCoral else tokens.healthGreen
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Projected cycle end",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = DiagnosticsCalculator.formatBytes(forecast.projectedMobileEndOfCycleBytes),
                    style = MonoMetricMedium,
                    color = projectedColor
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Daily average",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${DiagnosticsCalculator.formatBytes(forecast.dailyMobileRateBytes)}/day",
                    style = MonoMetricMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (forecast.dailyPoints.size >= 2) {
            CumulativeDataChart(forecast = forecast)
        }
    }
}

@Composable
private fun CumulativeDataChart(forecast: DataForecast) {
    val points = forecast.dailyPoints
    val maxY = maxOf(
        forecast.projectedMobileEndOfCycleBytes,
        forecast.monthlyCapBytes,
        1L
    ).toFloat()
    val tokens = PulseThemeTokens.colors
    val primaryColor = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.surfaceVariant

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(MaterialTheme.shapes.small)
            .background(bgColor)
            .padding(10.dp)
    ) {
        val capY = size.height * (1f - (forecast.monthlyCapBytes.toFloat() / maxY).coerceIn(0f, 1f))
        drawLine(
            color = tokens.healthAmber.copy(alpha = 0.55f),
            start = Offset(0f, capY),
            end = Offset(size.width, capY),
            strokeWidth = 2.dp.toPx()
        )

        var running = 0L
        val actualPath = Path()
        val totalDays = forecast.totalDaysInCycle.coerceAtLeast(2)
        points.forEachIndexed { idx, pt ->
            running += pt.mobileBytes
            val x = size.width * (idx.toFloat() / (totalDays - 1).toFloat())
            val y = size.height * (1f - (running.toFloat() / maxY).coerceIn(0f, 1f))
            if (idx == 0) actualPath.moveTo(x, y) else actualPath.lineTo(x, y)
        }
        drawPath(
            path = actualPath,
            color = primaryColor,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )

        val lastIdx = (points.size - 1).coerceAtLeast(0)
        val startX = size.width * (lastIdx.toFloat() / (totalDays - 1).toFloat())
        val startY = size.height * (1f - (running.toFloat() / maxY).coerceIn(0f, 1f))
        val endY = size.height * (1f - (forecast.projectedMobileEndOfCycleBytes.toFloat() / maxY).coerceIn(0f, 1f))
        drawLine(
            color = if (forecast.projectedOverCap) tokens.healthCoral else tokens.healthGreen,
            start = Offset(startX, startY),
            end = Offset(size.width, endY),
            strokeWidth = 2.dp.toPx()
        )
    }
}

@Composable
private fun AppDataUsageRow(
    app: AppDataUsage,
    maxBytes: Long
) {
    val tokens = PulseThemeTokens.colors
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Mobile ${DiagnosticsCalculator.formatBytes(app.mobileTotalBytes)} • Wi-Fi ${DiagnosticsCalculator.formatBytes(app.wifiTotalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = DiagnosticsCalculator.formatBytes(app.totalBytes),
                    style = MonoMetricSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            val totalF = (app.totalBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.02f, 1f)
            val mobShare = if (app.totalBytes > 0L) app.mobileTotalBytes.toFloat() / app.totalBytes.toFloat() else 0f
            Row(
                modifier = Modifier
                    .fillMaxWidth(totalF)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (mobShare > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight(mobShare)
                            .height(6.dp)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                val wifiShare = (1f - mobShare).coerceAtLeast(0f)
                if (wifiShare > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight(wifiShare)
                            .height(6.dp)
                            .background(tokens.chartSecondary)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val prevTotal = app.prevMonthMobileBytes + app.prevMonthWifiBytes
                Text(
                    text = "Background: ${DiagnosticsCalculator.formatBytes(app.backgroundTotalBytes)} • Prev mo: ${DiagnosticsCalculator.formatBytes(prevTotal)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textTertiary
                )

                if (app.isHighBackgroundConsumer) {
                    Surface(
                        color = tokens.healthAmberContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = "High background data warning",
                                tint = tokens.healthAmber,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "High BG",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.healthAmber
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BillingCycleConfigDialog(
    initialStartDay: Int,
    initialCapGb: Float,
    onDismiss: () -> Unit,
    onSave: (Int, Float) -> Unit
) {
    var startDay by remember { mutableIntStateOf(initialStartDay) }
    var capGb by remember { mutableFloatStateOf(initialCapGb) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Billing Cycle Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Cycle resets on day $startDay of each month",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = startDay.toFloat(),
                    onValueChange = { startDay = it.roundToInt().coerceIn(1, 28) },
                    valueRange = 1f..28f
                )
                Text(
                    text = "Monthly mobile cap: ${capGb.roundToInt()} GB",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = capGb,
                    onValueChange = { capGb = it.roundToInt().toFloat() },
                    valueRange = 2f..100f
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(startDay, capGb) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
