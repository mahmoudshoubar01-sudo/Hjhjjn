package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.MainDestination
import com.example.core.model.ToolScreen
import com.example.feature.ai.AiAssistantScreen
import com.example.feature.dashboard.DashboardScreen
import com.example.feature.designer.XmlDesignerScreen
import com.example.feature.editor.EditorScreen
import com.example.feature.localai.LocalAiRuntimeScreen
import com.example.feature.projects.ExplorerScreen
import com.example.feature.projects.ProjectsScreen
import com.example.feature.quality.QualityDashboardScreen
import com.example.feature.settings.SettingsScreen
import com.example.feature.terminal.TerminalScreen
import com.example.feature.tools.*
import com.example.ui.theme.CodeForgeTheme
import com.example.viewmodel.CodeForgeViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: CodeForgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CodeForgeApp(viewModel)
        }
    }
}

private data class NavItem(
    val dest: MainDestination,
    val labelRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val mainNavItems = listOf(
    NavItem(MainDestination.HOME, R.string.nav_home, Icons.Outlined.Home, Icons.Filled.Home),
    NavItem(MainDestination.PROJECTS, R.string.nav_projects, Icons.Outlined.Folder, Icons.Filled.Folder),
    NavItem(MainDestination.EDITOR, R.string.nav_editor, Icons.Outlined.Code, Icons.Filled.Code),
    NavItem(MainDestination.TERMINAL, R.string.nav_terminal, Icons.Outlined.Terminal, Icons.Filled.Terminal),
    NavItem(MainDestination.AI, R.string.nav_ai, Icons.Outlined.AutoAwesome, Icons.Filled.AutoAwesome),
    NavItem(MainDestination.SETTINGS, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
)

@Composable
fun CodeForgeApp(vm: CodeForgeViewModel) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val destination by vm.currentDestination.collectAsStateWithLifecycle()
    val activeTool by vm.activeTool.collectAsStateWithLifecycle()
    val statusMsg by vm.statusMessage.collectAsStateWithLifecycle()

    val projects by vm.projects.collectAsStateWithLifecycle()
    val recentFiles by vm.recentFiles.collectAsStateWithLifecycle()
    val buildHistory by vm.buildHistory.collectAsStateWithLifecycle()
    val activeProject by vm.activeProject.collectAsStateWithLifecycle()
    val explorerDir by vm.explorerDir.collectAsStateWithLifecycle()
    val explorerItems by vm.explorerItems.collectAsStateWithLifecycle()
    val sortOrder by vm.fileSortOrder.collectAsStateWithLifecycle()
    val clipboardNode by vm.clipboardNode.collectAsStateWithLifecycle()

    val editorTabs by vm.editorTabs.collectAsStateWithLifecycle()
    val activeTabIndex by vm.activeTabIndex.collectAsStateWithLifecycle()
    val diagnostics by vm.diagnostics.collectAsStateWithLifecycle()
    val buildLogs by vm.buildLogs.collectAsStateWithLifecycle()
    val buildProgress by vm.buildProgress.collectAsStateWithLifecycle()
    val isBuilding by vm.isBuilding.collectAsStateWithLifecycle()
    val toolchain by vm.toolchainReport.collectAsStateWithLifecycle()

    val terminalSessions by vm.terminalSessions.collectAsStateWithLifecycle()
    val activeTerminalIndex by vm.activeTerminalIndex.collectAsStateWithLifecycle()

    val pendingPlan by vm.pendingPlan.collectAsStateWithLifecycle()
    val executionLogs by vm.executionLogs.collectAsStateWithLifecycle()
    val isExecutingPlan by vm.isExecutingPlan.collectAsStateWithLifecycle()
    val aiMessages by vm.aiMessages.collectAsStateWithLifecycle()
    val isAiThinking by vm.isAiThinking.collectAsStateWithLifecycle()

    val sdkComponents by vm.sdkComponents.collectAsStateWithLifecycle()
    val sdkMessage by vm.sdkMessage.collectAsStateWithLifecycle()
    val apkArtifacts by vm.apkArtifacts.collectAsStateWithLifecycle()
    val keystores by vm.keystores.collectAsStateWithLifecycle()
    val gitStatus by vm.gitStatus.collectAsStateWithLifecycle()
    val logcatEntries by vm.logcatEntries.collectAsStateWithLifecycle()
    val storageBreakdown by vm.storageBreakdown.collectAsStateWithLifecycle()
    val designerXmlPath by vm.designerXmlPath.collectAsStateWithLifecycle()
    val qualityStages by vm.qualityStages.collectAsStateWithLifecycle()
    val qualityReport by vm.qualityReport.collectAsStateWithLifecycle()
    val proposedPatches by vm.proposedPatches.collectAsStateWithLifecycle()
    val repairLogs by vm.repairLogs.collectAsStateWithLifecycle()
    val savedQualityReports by vm.savedQualityReports.collectAsStateWithLifecycle()
    val repairHistory by vm.repairHistory.collectAsStateWithLifecycle()
    val qualityExecutionLogs by vm.qualityExecutionLogs.collectAsStateWithLifecycle()
    val isQualityRunning by vm.isQualityRunning.collectAsStateWithLifecycle()
    val agentState by vm.agentState.collectAsStateWithLifecycle()
    val continuousEvents by vm.continuousTestEvents.collectAsStateWithLifecycle()
    val fileVersions by vm.fileVersions.collectAsStateWithLifecycle()
    val activeDiffPreview by vm.activeDiffPreview.collectAsStateWithLifecycle()
    val agentCommandOutput by vm.agentCommandOutput.collectAsStateWithLifecycle()
    val localModels by vm.localModels.collectAsStateWithLifecycle()
    val localRuntimeStatus by vm.localRuntimeStatus.collectAsStateWithLifecycle()
    val deviceMemory by vm.deviceMemory.collectAsStateWithLifecycle()
    val localInferenceConfig by vm.localInferenceConfig.collectAsStateWithLifecycle()
    val networkEvents by vm.networkEvents.collectAsStateWithLifecycle()
    val projectIndex by vm.projectIndex.collectAsStateWithLifecycle()

    var showCreateProjectOnNav by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearStatusMessage()
        }
    }

    // Real SAF ZIP Import & Export launchers (zero broad storage permissions)
    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importProjectZip(uri, "Imported_${System.currentTimeMillis() % 10000}")
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.let { out ->
                vm.exportActiveProjectZip(out)
            }
        }
    }

    val importGgufLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "local_model.gguf" } ?: "local_model.gguf"
            vm.importGgufModel(uri, name)
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !vm.notifications.hasNotificationPermission()) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Proper native Android Back button behavior: close active tool first, then return to Home
    BackHandler(enabled = activeTool != ToolScreen.NONE || destination != MainDestination.HOME) {
        if (activeTool != ToolScreen.NONE) {
            vm.closeTool()
        } else {
            vm.navigateTo(MainDestination.HOME)
        }
    }

    val layoutDirection = if (settings.languageCode == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        CodeForgeTheme(themeMode = settings.themeMode) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                val mainContent: @Composable (Modifier) -> Unit = { contentModifier ->
                    Box(modifier = contentModifier) {
                        when (activeTool) {
                            ToolScreen.EXPLORER -> ExplorerScreen(
                                project = activeProject,
                                currentDirPath = explorerDir,
                                items = explorerItems,
                                sortOrder = sortOrder,
                                clipboardNode = clipboardNode,
                                onBack = { vm.closeTool() },
                                onNavigateDir = { vm.navigateExplorerTo(it) },
                                onNavigateUp = { vm.navigateExplorerUp() },
                                onOpenFile = { vm.openFileInEditor(it) },
                                onOpenXmlDesigner = { vm.openXmlInDesigner(it) },
                                onRefresh = { vm.refreshExplorer() },
                                onSetSortOrder = { vm.setSortOrder(it) },
                                onCreateEntry = { name, isDir -> vm.createFileOrFolder(name, isDir) },
                                onRename = { node, newName -> vm.renameNode(node, newName) },
                                onDuplicate = { vm.duplicateNode(it) },
                                onDelete = { vm.deleteNode(it) },
                                onCopy = { vm.setClipboard(it, move = false) },
                                onMove = { vm.setClipboard(it, move = true) },
                                onPaste = { vm.pasteClipboard() },
                                onExportZip = {
                                    val name = activeProject?.name ?: "KodoProject"
                                    exportZipLauncher.launch("$name.zip")
                                },
                            )
                            ToolScreen.DESIGNER -> XmlDesignerScreen(
                                xmlPath = designerXmlPath,
                                onBack = { vm.closeTool() },
                                onSaveXml = { vm.saveDesignerXml(it) },
                            )
                            ToolScreen.SDK_MANAGER -> SdkManagerScreen(
                                components = sdkComponents,
                                deviceAbi = vm.sdkManager.deviceAbi(),
                                statusMessage = sdkMessage,
                                onBack = { vm.closeTool() },
                                onAcceptLicense = { vm.acceptSdkLicense(it) },
                                onInstall = { vm.installSdkComponent(it) },
                                onRemove = { vm.removeSdkComponent(it) },
                                onRefresh = { vm.refreshSdkCatalog() },
                            )
                            ToolScreen.APK_MANAGER -> ApkManagerScreen(
                                artifacts = apkArtifacts,
                                keystores = keystores,
                                onBack = { vm.closeTool() },
                                onInstall = { vm.installApk(it) },
                                onShare = { vm.shareArtifact(it) },
                                onDelete = { vm.deleteArtifact(it) },
                                onRefresh = { vm.refreshApks() },
                                onCopiedNotice = { vm.postMessage(it) },
                            )
                            ToolScreen.GIT_MANAGER -> GitManagerScreen(
                                project = activeProject,
                                status = gitStatus,
                                onBack = { vm.closeTool() },
                                onInitRepo = { vm.initGitRepo() },
                                onRunGit = { vm.runGitCommand(it) },
                                onRefresh = { vm.refreshGit() },
                            )
                            ToolScreen.LOGCAT -> LogcatScreen(
                                entries = logcatEntries,
                                onBack = { vm.closeTool() },
                                onRefresh = { vm.refreshLogcat() },
                                onClear = { vm.clearLogcat() },
                            )
                            ToolScreen.BUILD_HISTORY -> BuildHistoryScreen(
                                records = buildHistory,
                                onBack = { vm.closeTool() },
                                onClear = { vm.clearBuildHistory() },
                            )
                            ToolScreen.TEMPLATES -> TemplatesScreen(
                                onBack = { vm.closeTool() },
                                onUseTemplate = { tpl ->
                                    vm.createProject(
                                        name = tpl.title.replace(" ", "").take(18),
                                        packageName = "com.kodo.${tpl.id.replace("_", "")}",
                                        template = tpl,
                                    )
                                    vm.closeTool()
                                },
                            )
                            ToolScreen.QUALITY -> QualityDashboardScreen(
                                project = activeProject,
                                stages = qualityStages,
                                report = qualityReport,
                                proposedPatches = proposedPatches,
                                repairLogs = repairLogs,
                                savedReports = savedQualityReports,
                                repairHistory = repairHistory,
                                isRunning = isQualityRunning,
                                executionLogs = qualityExecutionLogs,
                                onBack = { vm.closeTool() },
                                onRunQualityCheck = { profile, auto, maxIter ->
                                    vm.runQualityCheck(profile, auto, maxIter)
                                },
                                onRunAiAutoDev = { prompt, maxIter ->
                                    vm.runAiAutoDevelopment(prompt, maxIter)
                                },
                                onAcceptPatch = { vm.acceptPatch(it) },
                                onRejectPatch = { vm.rejectPatch(it) },
                                onUndoRepair = { vm.undoRepair(it) },
                                onOpenIssueInEditor = { file, line -> vm.openFileInEditor(file, line) },
                                onExportReport = { fmt -> vm.exportQualityReport(fmt) },
                            )
                            ToolScreen.LOCAL_AI -> LocalAiRuntimeScreen(
                                project = activeProject,
                                runtimeStatus = localRuntimeStatus,
                                models = localModels,
                                memory = deviceMemory,
                                config = localInferenceConfig,
                                offlineMode = settings.offlineModeEnabled,
                                networkEvents = networkEvents,
                                projectIndex = projectIndex,
                                onBack = { vm.closeTool() },
                                onSetOfflineMode = { vm.setOfflineMode(it) },
                                onClearNetworkEvents = { vm.clearNetworkEvents() },
                                onImportModelClick = { importGgufLauncher.launch(arrayOf("*/*")) },
                                onLoadModel = { vm.loadLocalModel(it) },
                                onUnloadModel = { vm.unloadLocalModel() },
                                onDeleteModel = { vm.deleteLocalModel(it) },
                                onUpdateConfig = { vm.updateLocalInferenceConfig(it) },
                                onRefreshRuntime = { vm.refreshLocalAiRuntime() },
                                onRebuildIndex = { vm.rebuildProjectIndex() },
                                onOpenSymbolInEditor = { file, line ->
                                    vm.closeTool()
                                    vm.openFileInEditor(file, line)
                                },
                            )
                            ToolScreen.NONE -> when (destination) {
                                MainDestination.HOME -> DashboardScreen(
                                    projects = projects,
                                    recentFiles = recentFiles,
                                    storage = storageBreakdown,
                                    toolchain = toolchain,
                                    onNewProject = {
                                        showCreateProjectOnNav = true
                                        vm.navigateTo(MainDestination.PROJECTS)
                                    },
                                    onImportZip = { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                                    onOpenProject = { vm.openProject(it) },
                                    onOpenRecentFile = { vm.openFileInEditor(it) },
                                    onNavigate = { vm.navigateTo(it) },
                                    onOpenTool = { vm.openTool(it) },
                                )
                                MainDestination.PROJECTS -> ProjectsScreen(
                                    projects = projects,
                                    onCreateProject = { n, p, t -> vm.createProject(n, p, t) },
                                    onImportZip = { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                                    onOpenProject = { vm.openProject(it) },
                                    onTogglePin = { vm.togglePinProject(it) },
                                    onBackupProject = { vm.backupProject(it) },
                                    onDeleteProject = { vm.deleteProject(it) },
                                    onOpenTemplates = { vm.openTool(ToolScreen.TEMPLATES) },
                                    showCreateDialogInitially = showCreateProjectOnNav,
                                    onDismissInitialCreate = { showCreateProjectOnNav = false },
                                )
                                MainDestination.EDITOR -> EditorScreen(
                                    project = activeProject,
                                    tabs = editorTabs,
                                    activeTabIndex = activeTabIndex,
                                    diagnostics = diagnostics,
                                    settings = settings,
                                    buildLogs = buildLogs,
                                    buildProgress = buildProgress,
                                    isBuilding = isBuilding,
                                    activeDiffPreview = activeDiffPreview,
                                    onSelectTab = { vm.selectTab(it) },
                                    onCloseTab = { vm.closeTab(it) },
                                    onContentChange = { vm.updateActiveTabContent(it) },
                                    onUndo = { vm.undoActiveTab() },
                                    onRedo = { vm.redoActiveTab() },
                                    onSave = { vm.saveTab() },
                                    onOpenExplorer = { vm.openTool(ToolScreen.EXPLORER) },
                                    onOpenXmlDesigner = { vm.openXmlInDesigner(it) },
                                    onRunBuild = { vm.runBuild(it) },
                                    onCancelBuild = { vm.cancelBuild() },
                                    onOpenSdkManager = { vm.openTool(ToolScreen.SDK_MANAGER) },
                                    onReviewDiff = { vm.openTabDiffReview(it) },
                                    onCloseDiff = { vm.closeTabDiffReview() },
                                    onResolveConflict = { p, accept -> vm.resolveEditorConflict(p, accept) },
                                    onDismissAiBanner = { vm.dismissAiModifiedBanner(it) },
                                    onUndoLastAgentTask = { vm.undoLastAgentTask() },
                                )
                                MainDestination.TERMINAL -> TerminalScreen(
                                    sessions = terminalSessions,
                                    activeSessionIndex = activeTerminalIndex,
                                    pendingPlan = pendingPlan,
                                    executionLogs = executionLogs,
                                    isExecutingPlan = isExecutingPlan,
                                    isAiThinking = isAiThinking,
                                    onSelectSession = { vm.selectTerminalSession(it) },
                                    onAddSession = { vm.addTerminalSession() },
                                    onRunCommand = { vm.runTerminalCommand(it) },
                                    onCancelProcess = { vm.cancelTerminalProcess() },
                                    onClearTerminal = { vm.clearActiveTerminal() },
                                    onGeneratePlan = { vm.generateExecutionPlan(it) },
                                    onExecutePlan = { vm.executePendingPlan() },
                                    onDismissPlan = { vm.dismissPendingPlan() },
                                    onUndoLastBatch = { vm.undoLastAiBatch() },
                                    onOpenExplorer = { vm.openTool(ToolScreen.EXPLORER) },
                                    onCopiedNotice = { vm.postMessage(it) },
                                )
                                MainDestination.AI -> AiAssistantScreen(
                                    activeProject = activeProject,
                                    messages = aiMessages,
                                    settings = settings,
                                    activeFileName = editorTabs.getOrNull(activeTabIndex)?.name,
                                    isThinking = isAiThinking,
                                    agentState = agentState,
                                    continuousEvents = continuousEvents,
                                    fileVersions = fileVersions,
                                    agentCommandOutput = agentCommandOutput,
                                    onSendMessage = { p, ctx -> vm.sendAiAssistantMessage(p, ctx) },
                                    onStagePlan = { vm.stagePlanFromChat(it) },
                                    onOpenSettings = { vm.navigateTo(MainDestination.SETTINGS) },
                                    onSetAgentMode = { vm.setAgentMode(it) },
                                    onSetContinuousTesting = { vm.setContinuousTesting(it) },
                                    onRunAgentTask = { p, maxIter -> vm.runLiveAgentTask(p, maxIter) },
                                    onPauseAgent = { vm.pauseAgent() },
                                    onResumeAgent = { vm.resumeAgent() },
                                    onCancelAgent = { vm.cancelAgent() },
                                    onRespondAgentApproval = { vm.respondToAgentApproval(it) },
                                    onUndoLastAgentTask = { vm.undoLastAgentTask() },
                                    onRunAgentCommand = { vm.runAgentCommand(it) },
                                    onRefreshVersions = { vm.refreshFileVersions() },
                                    onRestoreVersion = { vm.restoreFileVersion(it) },
                                    onOpenExplorer = { vm.openTool(ToolScreen.EXPLORER) },
                                )
                                MainDestination.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    storage = storageBreakdown,
                                    onThemeModeChange = { vm.viewModelScope.launch { vm.settingsStore.setThemeMode(it) } },
                                    onLanguageChange = { vm.viewModelScope.launch { vm.settingsStore.setLanguage(it) } },
                                    onEditorThemeChange = { vm.viewModelScope.launch { vm.settingsStore.setEditorTheme(it) } },
                                    onFontSizeChange = { vm.viewModelScope.launch { vm.settingsStore.setEditorFontSize(it) } },
                                    onAutoSaveChange = { vm.viewModelScope.launch { vm.settingsStore.setAutoSave(it) } },
                                    onWordWrapChange = { vm.viewModelScope.launch { vm.settingsStore.setWordWrap(it) } },
                                    onAiProviderChange = { vm.viewModelScope.launch { vm.settingsStore.setAiProvider(it) } },
                                    onAiModelChange = { vm.viewModelScope.launch { vm.settingsStore.setAiModel(it) } },
                                    onAiConsentChange = { vm.viewModelScope.launch { vm.settingsStore.setAiConsent(it) } },
                                    onOfflineModeChange = { vm.setOfflineMode(it) },
                                    onSaveApiKey = { k, v -> vm.saveApiKey(k, v) },
                                    onCleanCache = { vm.cleanWorkspaceCache() },
                                )
                            }
                        }
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        if (!useRail && activeTool == ToolScreen.NONE) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = WindowInsets.navigationBars,
                            ) {
                                mainNavItems.forEach { item ->
                                    val selected = destination == item.dest
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { vm.navigateTo(item.dest) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.icon,
                                                contentDescription = stringResource(item.labelRes),
                                            )
                                        },
                                        label = { Text(stringResource(item.labelRes), maxLines = 1) },
                                        modifier = Modifier.testTag("nav_${item.dest.route}"),
                                    )
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    if (useRail) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (activeTool == ToolScreen.NONE) {
                                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                                    mainNavItems.forEach { item ->
                                        val selected = destination == item.dest
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { vm.navigateTo(item.dest) },
                                            icon = {
                                                Icon(
                                                    if (selected) item.selectedIcon else item.icon,
                                                    contentDescription = stringResource(item.labelRes),
                                                )
                                            },
                                            label = { Text(stringResource(item.labelRes)) },
                                        )
                                    }
                                }
                            }
                            mainContent(Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        mainContent(
                            Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        )
                    }
                }
            }
        }
    }
}
