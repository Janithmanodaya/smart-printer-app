package com.swiftprint.pro

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.swiftprint.pro.ui.SwiftPrintViewModel
import com.swiftprint.pro.ui.components.EditPricingDialog
import com.swiftprint.pro.ui.dashboard.DashboardScreen
import com.swiftprint.pro.ui.history.HistoryAndSettingsScreen
import com.swiftprint.pro.ui.history.PrinterManagerDialog
import com.swiftprint.pro.ui.print.IdCardToolDialog
import com.swiftprint.pro.ui.print.QuickPrintScreen
import com.swiftprint.pro.ui.print.ShareToQueueOverlay
import com.swiftprint.pro.ui.queue.QueueScreen
import com.swiftprint.pro.ui.theme.SwiftPrintProTheme

private enum class BottomTab(val route: String, val label: String, val icon: ImageVector) {
    DASHBOARD("dashboard", "Dashboard", Icons.Default.Dashboard),
    QUICK_PRINT("quick_print", "Quick Print", Icons.Default.Print),
    QUEUE("queue", "Queue", Icons.Default.Queue),
    HISTORY("history", "History", Icons.Default.History)
}

class MainActivity : ComponentActivity() {

    private val viewModel: SwiftPrintViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            SwiftPrintProTheme(darkThemeMode = settings.darkThemeMode) {
                SwiftPrintRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) uris.add(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (list != null) uris.addAll(list)
            }
        }
        if (uris.isNotEmpty()) {
            viewModel.setIncomingSharedUris(uris)
        }
    }
}

@Composable
private fun SwiftPrintRootApp(viewModel: SwiftPrintViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val printers by viewModel.printers.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val activeQueue by viewModel.activeQueue.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val savedDrafts by viewModel.savedDrafts.collectAsStateWithLifecycle()
    val errorLogs by viewModel.errorLogs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val metrics by viewModel.dashboardMetrics.collectAsStateWithLifecycle()
    val liveStatuses by viewModel.livePrinterStatuses.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val discoveredPrinters by viewModel.discoveredPrinters.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanningPrinters.collectAsStateWithLifecycle()
    val interruptedCount by viewModel.interruptedCount.collectAsStateWithLifecycle()
    val sharedUris by viewModel.sharedUrisPending.collectAsStateWithLifecycle()
    val sharedPreviewThumbs by viewModel.sharedPreviewThumbs.collectAsStateWithLifecycle()
    val sharedPreviewLoading by viewModel.sharedPreviewLoading.collectAsStateWithLifecycle()
    val sharedDocTitle by viewModel.sharedDocTitle.collectAsStateWithLifecycle()
    val sharedPageCount by viewModel.sharedPageCount.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val isPolling by viewModel.isPollingPrinter.collectAsStateWithLifecycle()

    var showPrinterDialog by remember { mutableStateOf(false) }
    var showIdCardDialog by remember { mutableStateOf(false) }
    var showPricingDialog by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {}

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeToast()
    }

    fun navigateToTab(tab: BottomTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentDest = navBackStackEntry?.destination
            val errorCount = remember(errorLogs) { errorLogs.count { it.severity == "ERROR" } }
            Column {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    BottomTab.entries.forEach { tab ->
                        val selected = currentDest?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTab(tab) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                            icon = {
                                when {
                                    tab == BottomTab.QUEUE && activeQueue.isNotEmpty() -> {
                                        BadgedBox(badge = { Badge { Text("${activeQueue.size}") } }) {
                                            Icon(tab.icon, contentDescription = tab.label)
                                        }
                                    }
                                    tab == BottomTab.HISTORY && errorCount > 0 -> {
                                        BadgedBox(badge = { Badge() }) {
                                            Icon(tab.icon, contentDescription = tab.label)
                                        }
                                    }
                                    else -> {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BottomTab.DASHBOARD.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(BottomTab.DASHBOARD.route) {
                DashboardScreen(
                    printers = printers,
                    liveStatuses = liveStatuses,
                    isPollingPrinter = isPolling,
                    metrics = metrics,
                    activeQueue = activeQueue,
                    interruptedCount = interruptedCount,
                    onSelectDefaultPrinter = viewModel::setDefaultPrinter,
                    onRefreshPrinter = viewModel::refreshDefaultPrinterStatus,
                    onOpenPrinterManager = { showPrinterDialog = true },
                    onQuickPrintPdf = { navigateToTab(BottomTab.QUICK_PRINT) },
                    onOpenIdCardTool = { showIdCardDialog = true },
                    onBatchQueueClick = { navigateToTab(BottomTab.QUEUE) },
                    onOpenQueueTab = { navigateToTab(BottomTab.QUEUE) },
                    onEditPricingClick = { showPricingDialog = true },
                    onResumeInterrupted = {
                        viewModel.resumeInterruptedQueue()
                        navigateToTab(BottomTab.QUEUE)
                    },
                    onDismissInterrupted = viewModel::dismissInterruptedBanner
                )
            }

            composable(BottomTab.QUICK_PRINT.route) {
                QuickPrintScreen(
                    printers = printers,
                    liveStatuses = liveStatuses,
                    draft = draft,
                    presets = presets,
                    savedDrafts = savedDrafts,
                    businessSettings = settings,
                    instantQueueEnabled = settings.instantQueueOnPresetTap,
                    onSelectDefaultPrinter = viewModel::setDefaultPrinter,
                    onOpenPrinterManager = { showPrinterDialog = true },
                    onPickUris = { uris, glossy -> viewModel.ingestDocuments(uris, glossy) },
                    onLoadSavedDraft = viewModel::loadSavedDraft,
                    onDeleteSavedDraft = viewModel::deleteSavedDraft,
                    onClearDraft = viewModel::clearDraftDocuments,
                    onToggleExcludePage = viewModel::toggleExcludePage,
                    onRotatePage = viewModel::rotatePage90,
                    onSelectPreset = { preset -> viewModel.applyPreset(preset) },
                    onUpdatePreset = viewModel::updateExistingPreset,
                    onSaveNewPreset = viewModel::savePresetAsNew,
                    onDeletePreset = viewModel::deletePreset,
                    onUpdateOptions = viewModel::updateOptions,
                    onPrintOrQueue = {
                        viewModel.enqueueCurrentDraft {
                            navigateToTab(BottomTab.QUEUE)
                        }
                    },
                    onSystemPrint = { viewModel.launchSystemPrintForDraft(context) },
                    onOpenIdCardTool = { showIdCardDialog = true }
                )
            }

            composable(BottomTab.QUEUE.route) {
                QueueScreen(
                    queue = activeQueue,
                    isGloballyPaused = settings.queueGloballyPaused,
                    hasBackupPrinter = printers.any { it.isBackup },
                    onToggleGlobalPause = viewModel::toggleGlobalQueuePause,
                    onResumeJob = viewModel::resumeJob,
                    onReprintLastPageAndResume = viewModel::reprintLastPageAndResume,
                    onContinueManualDuplex = viewModel::continueManualDuplex,
                    onPauseJob = viewModel::pauseJob,
                    onCancelJob = viewModel::cancelJob,
                    onBumpToNext = viewModel::bumpJobToNext,
                    onSwapJobs = viewModel::swapJobOrder,
                    onFailoverToBackup = viewModel::failoverQueuedToBackup,
                    onClearFinished = viewModel::clearFinishedJobs,
                    onSystemPrintJob = { job -> viewModel.launchSystemPrintForJob(context, job) }
                )
            }

            composable(BottomTab.HISTORY.route) {
                HistoryAndSettingsScreen(
                    history = history,
                    printers = printers,
                    errorLogs = errorLogs,
                    liveStatuses = liveStatuses,
                    settings = settings,
                    onReprintHistory = { entry ->
                        viewModel.reprintFromHistory(entry)
                        navigateToTab(BottomTab.QUEUE)
                    },
                    onOpenAddPrinter = { showPrinterDialog = true },
                    onRefreshAllPrinters = viewModel::refreshAllPrintersStatus,
                    onSetDefaultPrinter = viewModel::setDefaultPrinter,
                    onSetBackupPrinter = viewModel::setBackupPrinter,
                    onTestPrinter = viewModel::testPrinterConnection,
                    onSendTestPage = { printer ->
                        viewModel.sendTestPrintPage(printer)
                        navigateToTab(BottomTab.QUEUE)
                    },
                    onDeletePrinter = viewModel::deletePrinter,
                    onClearErrorLogs = viewModel::clearErrorLogs,
                    onUpdatePricing = viewModel::updatePricing,
                    onUpdateAutomation = viewModel::updateAutomation
                )
            }
        }
    }

    if (showPrinterDialog) {
        PrinterManagerDialog(
            savedPrinterIps = printers.map { it.ipAddress }.toSet(),
            discoveredPrinters = discoveredPrinters,
            isScanning = isScanning,
            onStartScan = viewModel::startPrinterDiscovery,
            onStopScan = viewModel::stopPrinterDiscovery,
            onAddDiscovered = viewModel::addDiscoveredPrinter,
            onAddStaticIp = viewModel::addStaticIpPrinter,
            onDismiss = { showPrinterDialog = false }
        )
    }

    if (showIdCardDialog) {
        IdCardToolDialog(
            onDismiss = { showIdCardDialog = false },
            onCreateAndPrint = { front, back, grayscale, guides ->
                viewModel.createAndQueueIdCard(front, back, grayscale, guides) {
                    showIdCardDialog = false
                    navigateToTab(BottomTab.QUEUE)
                }
            }
        )
    }

    if (showPricingDialog) {
        EditPricingDialog(
            settings = settings,
            onSave = viewModel::updatePricing,
            onDismiss = { showPricingDialog = false }
        )
    }

    if (sharedUris.isNotEmpty()) {
        ShareToQueueOverlay(
            fileCount = sharedUris.size,
            documentTitle = sharedDocTitle,
            totalDocPages = sharedPageCount,
            previewThumbs = sharedPreviewThumbs,
            isLoadingPreview = sharedPreviewLoading,
            presets = presets,
            lastUsedPresetId = draft.selectedPresetId,
            lastUsedPresetName = draft.selectedPresetName,
            lastUsedOptions = draft.options,
            businessSettings = settings,
            onConfirmQueue = { presetId, presetName, opts ->
                viewModel.enqueueSharedWithOptions(presetId, presetName, opts)
                navigateToTab(BottomTab.QUEUE)
            },
            onDismiss = viewModel::dismissShareOverlay
        )
    }
}
