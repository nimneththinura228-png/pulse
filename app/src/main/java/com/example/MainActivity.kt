package com.example

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.system.PermissionHelper
import com.example.ui.PulseViewModel
import com.example.ui.components.AppearanceSheet
import com.example.ui.components.DeleteConfirmationSheet
import com.example.ui.components.FirstLaunchPrivacyDialog
import com.example.ui.components.PulsePlusSheet
import com.example.ui.components.PulseTopBar
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DataUsageScreen
import com.example.ui.screens.RamMonitorScreen
import com.example.ui.screens.ReportScreen
import com.example.ui.screens.StorageAnalyzerScreen
import com.example.ui.theme.PulseTheme
import com.example.ui.theme.isPulseDarkTheme

object PulseRoutes {
    const val DASHBOARD = "dashboard"
    const val STORAGE = "storage"
    const val RAM = "ram"
    const val DATA = "data"
    const val REPORT = "report"
}

private data class PulseNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val navItems = listOf(
    PulseNavItem(PulseRoutes.DASHBOARD, "Overview", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    PulseNavItem(PulseRoutes.STORAGE, "Storage", Icons.Filled.Storage, Icons.Outlined.Storage),
    PulseNavItem(PulseRoutes.RAM, "Memory", Icons.Filled.Memory, Icons.Outlined.Memory),
    PulseNavItem(PulseRoutes.DATA, "Data", Icons.Filled.CellTower, Icons.Outlined.CellTower),
    PulseNavItem(PulseRoutes.REPORT, "Report", Icons.Filled.Assessment, Icons.Outlined.Assessment)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            val viewModel: PulseViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val isDark = isPulseDarkTheme(uiState.prefs.themeMode)

            LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            PulseTheme(
                themeMode = uiState.prefs.themeMode,
                accentColor = uiState.prefs.accentColor
            ) {
                PulseApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun PulseApp(viewModel: PulseViewModel = viewModel()) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: PulseRoutes.DASHBOARD
    val snackbarHostState = remember { SnackbarHostState() }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshAll()
    }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshAll()
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.onSafFolderPicked(uri)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshAll()
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val requestUsageAccess = {
        runCatching {
            settingsLauncher.launch(PermissionHelper.usageAccessSettingsIntent(context))
        }
        Unit
    }

    val requestStorageAccess = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                settingsLauncher.launch(PermissionHelper.manageAllFilesSettingsIntent(context))
            }
        } else {
            legacyStorageLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        Unit
    }

    val navigateToRoute: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val currentTitle = when (currentRoute) {
        PulseRoutes.STORAGE -> "Storage Analyzer"
        PulseRoutes.RAM -> "RAM & Background"
        PulseRoutes.DATA -> "Data Usage"
        PulseRoutes.REPORT -> "Health Report"
        else -> "Pulse"
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                PulseTopBar(
                    title = currentTitle,
                    isPulsePlus = uiState.prefs.isPulsePlus,
                    isRefreshing = uiState.isRefreshing,
                    onPrivacyClick = { viewModel.openPrivacyModal() },
                    onPlanClick = {
                        viewModel.openUpgradeSheet("Upgrade to Pulse Plus for unlimited storage scans, billing forecasting, and PNG/PDF report export.")
                    },
                    onAppearanceClick = { viewModel.openAppearanceSheet() },
                    onRefreshClick = { viewModel.refreshAll() }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToRoute(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_${item.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToRoute(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("rail_${item.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = PulseRoutes.DASHBOARD
                    ) {
                        composable(PulseRoutes.DASHBOARD) {
                            DashboardScreen(
                                uiState = uiState,
                                onNavigateToRam = { navigateToRoute(PulseRoutes.RAM) },
                                onNavigateToStorage = { navigateToRoute(PulseRoutes.STORAGE) },
                                onNavigateToData = { navigateToRoute(PulseRoutes.DATA) },
                                onNavigateToReport = { navigateToRoute(PulseRoutes.REPORT) },
                                onRequestUsagePermission = requestUsageAccess,
                                onStartScan = { viewModel.startStorageScan() }
                            )
                        }
                        composable(PulseRoutes.STORAGE) {
                            StorageAnalyzerScreen(
                                uiState = uiState,
                                onSelectTab = { viewModel.selectAnalyzerTab(it) },
                                onStartScan = { viewModel.startStorageScan() },
                                onRequestStoragePermission = requestStorageAccess,
                                onPickSafFolder = { safFolderLauncher.launch(null) },
                                onOpenAppStorageSettings = { pkg ->
                                    runCatching {
                                        context.startActivity(PermissionHelper.appDetailsSettingsIntent(pkg))
                                    }
                                },
                                onToggleFileSelection = { viewModel.toggleFileSelection(it) },
                                onSelectAllDuplicatesKeepOldest = { viewModel.selectAllDuplicatesKeepingOldest() },
                                onSelectAllSimilarKeepOldest = { viewModel.selectAllSimilarKeepingOldest() },
                                onClearSelection = { viewModel.clearFileSelection() },
                                onReviewAndDelete = { viewModel.requestDeleteConfirmation() }
                            )
                        }
                        composable(PulseRoutes.RAM) {
                            RamMonitorScreen(
                                uiState = uiState,
                                onToggleAppSelection = { viewModel.toggleBackgroundAppSelection(it) },
                                onStopSingleApp = { viewModel.stopBackgroundApp(it) },
                                onStopSelectedApps = { viewModel.stopSelectedBackgroundApps() },
                                onRequestUsagePermission = requestUsageAccess
                            )
                        }
                        composable(PulseRoutes.DATA) {
                            DataUsageScreen(
                                uiState = uiState,
                                onRequestUsagePermission = requestUsageAccess,
                                onOpenUpgradeSheet = { reason -> viewModel.openUpgradeSheet(reason) },
                                onSaveBillingSettings = { day, cap -> viewModel.updateBillingSettings(day, cap) }
                            )
                        }
                        composable(PulseRoutes.REPORT) {
                            ReportScreen(
                                uiState = uiState,
                                onExportPng = { viewModel.exportReportAsPng() },
                                onExportPdf = { viewModel.exportReportAsPdf() }
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.showPrivacyModal) {
        FirstLaunchPrivacyDialog(
            canDismiss = uiState.prefs.hasAcceptedPrivacy,
            onAccept = { viewModel.acceptPrivacyStatement() },
            onDismiss = { viewModel.dismissPrivacyModal() }
        )
    }

    if (uiState.showAppearanceSheet) {
        AppearanceSheet(
            currentThemeMode = uiState.prefs.themeMode,
            currentAccentColor = uiState.prefs.accentColor,
            onSelectThemeMode = { viewModel.setThemeMode(it) },
            onSelectAccentColor = { viewModel.setAccentColor(it) },
            onDismiss = { viewModel.dismissAppearanceSheet() }
        )
    }

    if (uiState.pendingDeleteItems.isNotEmpty()) {
        DeleteConfirmationSheet(
            items = uiState.pendingDeleteItems,
            onConfirmDelete = { viewModel.confirmDeletePendingItems() },
            onDismiss = { viewModel.dismissDeleteConfirmation() }
        )
    }

    if (uiState.showPaywallSheet) {
        PulsePlusSheet(
            currentPlan = uiState.prefs.planType,
            reason = uiState.paywallReason,
            onSelectPlan = { viewModel.selectPlusPlan(it) },
            onDismiss = { viewModel.dismissUpgradeSheet() }
        )
    }
}
