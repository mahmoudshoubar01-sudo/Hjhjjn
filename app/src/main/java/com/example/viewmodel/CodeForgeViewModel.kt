package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.agent.*
import com.example.core.ai.AiPlanExecutor
import com.example.core.ai.AiProviderClient
import com.example.core.ai.LocalProjectPlanner
import com.example.core.apk.ApkManager
import com.example.core.build.AndroidBuildEngine
import com.example.core.build.ToolchainReport
import com.example.core.database.CodeForgeDatabase
import com.example.core.debugger.LogcatService
import com.example.core.editor.DiagnosticsAnalyzer
import com.example.core.git.GitManager
import com.example.core.index.ProjectIndexSnapshot
import com.example.core.index.ProjectIndexer
import com.example.core.localai.*
import com.example.core.model.*
import com.example.core.notifications.KodoNotificationCategory
import com.example.core.notifications.KodoNotificationManager
import com.example.core.privacy.NetworkActivityEntry
import com.example.core.privacy.NetworkPrivacyMonitor
import com.example.core.quality.*
import com.example.core.sdk.SdkManager
import com.example.core.security.SecureCredentialStore
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.ProjectTemplateGenerator
import com.example.core.storage.SettingsStore
import com.example.core.storage.WorkspaceManager
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class CodeForgeViewModel(application: Application) : AndroidViewModel(application) {

    val workspace = WorkspaceManager(application)
    val settingsStore = SettingsStore(application)
    val secureCreds = SecureCredentialStore(application)
    private val db = CodeForgeDatabase.getInstance(application)
    val shellEngine = ShellEngine(workspace)
    private val aiExecutor = AiPlanExecutor(workspace, db.operationHistoryDao())
    private val aiClient = AiProviderClient()
    val buildEngine = AndroidBuildEngine(workspace, shellEngine)
    val sdkManager = SdkManager(workspace)
    val apkManager = ApkManager(application, workspace)
    val gitManager = GitManager(shellEngine)
    private val logcatService = LogcatService()
    val qualityEngine = QualityEngine(
        context = application,
        workspace = workspace,
        buildEngine = buildEngine,
        shell = shellEngine,
        reportDao = db.qualityReportDao(),
        repairDao = db.repairHistoryDao(),
    )

    val patchEngine = SmartFilePatchEngine(workspace)
    val liveAgent = LiveCodingAgent(
        workspace = workspace,
        shell = shellEngine,
        buildValidator = qualityEngine.buildValidator,
        historyDao = db.operationHistoryDao(),
        aiClient = aiClient,
        patchEngine = patchEngine,
        repairExecutor = qualityEngine.patchExecutor,
    )
    val localAiRuntime = LocalAiRuntime(application, workspace)
    val projectIndexer = ProjectIndexer()
    val privacyMonitor = NetworkPrivacyMonitor(application)
    val notifications = KodoNotificationManager(application)
    val toolRegistry = LocalToolRegistry(workspace, patchEngine, projectIndexer, qualityEngine.buildValidator)

    private val lineIdGen = AtomicLong(1L)
    private var shellJob: Job? = null
    private var buildJob: Job? = null
    private var continuousTestJob: Job? = null

    // Navigation
    private val _currentDestination = MutableStateFlow(MainDestination.HOME)
    val currentDestination: StateFlow<MainDestination> = _currentDestination.asStateFlow()

    private val _activeTool = MutableStateFlow(ToolScreen.NONE)
    val activeTool: StateFlow<ToolScreen> = _activeTool.asStateFlow()

    // Toast / Banner feedback
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // Room-backed Reactive Streams
    val projects: StateFlow<List<ProjectEntity>> = db.projectDao().observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentFiles: StateFlow<List<RecentFileEntity>> = db.recentFileDao().observeRecentFiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val buildHistory: StateFlow<List<BuildRecordEntity>> = db.buildRecordDao().observeBuilds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val operationHistory: StateFlow<List<OperationHistoryEntity>> = db.operationHistoryDao().observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedQualityReports: StateFlow<List<QualityReportEntity>> = db.qualityReportDao().observeReports()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val repairHistory: StateFlow<List<RepairHistoryEntity>> = db.repairHistoryDao().observeRepairs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val qualityStages: StateFlow<List<StageProgress>> = qualityEngine.stages
    val qualityReport: StateFlow<QualityReport?> = qualityEngine.latestReport
    val proposedPatches: StateFlow<List<PatchProposal>> = qualityEngine.proposedPatches
    val repairLogs: StateFlow<List<RepairIterationLog>> = qualityEngine.repairLogs
    val qualityExecutionLogs: StateFlow<List<String>> = qualityEngine.executionLogs
    val isQualityRunning: StateFlow<Boolean> = qualityEngine.isRunning

    val agentState: StateFlow<AgentActivityState> = liveAgent.state
    val continuousTestEvents: StateFlow<List<ContinuousTestEvent>> = liveAgent.continuousTestEvents

    private val _fileVersions = MutableStateFlow<List<FileVersionEntry>>(emptyList())
    val fileVersions: StateFlow<List<FileVersionEntry>> = _fileVersions.asStateFlow()

    private val _activeDiffPreview = MutableStateFlow<FileDiff?>(null)
    val activeDiffPreview: StateFlow<FileDiff?> = _activeDiffPreview.asStateFlow()

    private val _agentCommandOutput = MutableStateFlow<List<AgentCommandResult>>(emptyList())
    val agentCommandOutput: StateFlow<List<AgentCommandResult>> = _agentCommandOutput.asStateFlow()

    val localModels: StateFlow<List<LocalModelEntry>> = localAiRuntime.models
    val localRuntimeStatus: StateFlow<LocalRuntimeStatus> = localAiRuntime.status
    val deviceMemory: StateFlow<DeviceMemorySnapshot> = localAiRuntime.memory
    val localInferenceConfig: StateFlow<LocalInferenceConfig> = localAiRuntime.config
    val networkEvents: StateFlow<List<NetworkActivityEntry>> = privacyMonitor.events

    private val _projectIndex = MutableStateFlow<ProjectIndexSnapshot?>(null)
    val projectIndex: StateFlow<ProjectIndexSnapshot?> = _projectIndex.asStateFlow()

    // Settings + Key availability flags
    private val _keyFlags = MutableStateFlow(
        Pair(
            secureCreds.hasSecret(SecureCredentialStore.KEY_GEMINI_API),
            secureCreds.hasSecret(SecureCredentialStore.KEY_OPENAI_API),
        )
    )
    val settings: StateFlow<AppSettings> = combine(
        settingsStore.settingsFlow,
        _keyFlags,
    ) { s, keys ->
        s.copy(hasGeminiKey = keys.first, hasOpenAiKey = keys.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val acceptedLicenses: StateFlow<Set<String>> = settingsStore.acceptedLicensesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // Active Project & Explorer
    private val _activeProject = MutableStateFlow<ProjectEntity?>(null)
    val activeProject: StateFlow<ProjectEntity?> = _activeProject.asStateFlow()

    private val _explorerDir = MutableStateFlow<String>(workspace.projectsDir.absolutePath)
    val explorerDir: StateFlow<String> = _explorerDir.asStateFlow()

    private val _explorerItems = MutableStateFlow<List<FileNode>>(emptyList())
    val explorerItems: StateFlow<List<FileNode>> = _explorerItems.asStateFlow()

    private val _fileSortOrder = MutableStateFlow(FileSortOrder.NAME_ASC)
    val fileSortOrder: StateFlow<FileSortOrder> = _fileSortOrder.asStateFlow()

    private val _clipboardNode = MutableStateFlow<Pair<FileNode, Boolean>?>(null) // node to isMove
    val clipboardNode: StateFlow<Pair<FileNode, Boolean>?> = _clipboardNode.asStateFlow()

    // Editor Tabs & Diagnostics
    private val _editorTabs = MutableStateFlow<List<EditorTab>>(emptyList())
    val editorTabs: StateFlow<List<EditorTab>> = _editorTabs.asStateFlow()

    private val _activeTabIndex = MutableStateFlow(0)
    val activeTabIndex: StateFlow<Int> = _activeTabIndex.asStateFlow()

    private val _diagnostics = MutableStateFlow<List<BuildDiagnostic>>(emptyList())
    val diagnostics: StateFlow<List<BuildDiagnostic>> = _diagnostics.asStateFlow()

    // Build Console
    private val _buildLogs = MutableStateFlow<List<String>>(emptyList())
    val buildLogs: StateFlow<List<String>> = _buildLogs.asStateFlow()

    private val _buildProgress = MutableStateFlow<Float?>(null)
    val buildProgress: StateFlow<Float?> = _buildProgress.asStateFlow()

    private val _isBuilding = MutableStateFlow(false)
    val isBuilding: StateFlow<Boolean> = _isBuilding.asStateFlow()

    private val _toolchainReport = MutableStateFlow(buildEngine.inspectToolchain())
    val toolchainReport: StateFlow<ToolchainReport> = _toolchainReport.asStateFlow()

    // Terminal Sessions
    private val _terminalSessions = MutableStateFlow(
        listOf(
            TerminalSession(
                id = "sess_1",
                title = "sh #1",
                workingDir = workspace.projectsDir.absolutePath,
                lines = listOf(
                    TerminalLine(lineIdGen.getAndIncrement(), "CodeForge IDE Native Shell initialized.", isSuccess = true),
                    TerminalLine(lineIdGen.getAndIncrement(), "Type 'help' or 'toolchain' to inspect available device binaries."),
                ),
            )
        )
    )
    val terminalSessions: StateFlow<List<TerminalSession>> = _terminalSessions.asStateFlow()

    private val _activeTerminalIndex = MutableStateFlow(0)
    val activeTerminalIndex: StateFlow<Int> = _activeTerminalIndex.asStateFlow()

    // AI Executor & Assistant
    private val _pendingPlan = MutableStateFlow<AiExecutionPlan?>(null)
    val pendingPlan: StateFlow<AiExecutionPlan?> = _pendingPlan.asStateFlow()

    private val _executionLogs = MutableStateFlow<List<AiOperationLog>>(emptyList())
    val executionLogs: StateFlow<List<AiOperationLog>> = _executionLogs.asStateFlow()

    private val _isExecutingPlan = MutableStateFlow(false)
    val isExecutingPlan: StateFlow<Boolean> = _isExecutingPlan.asStateFlow()

    private val _aiMessages = MutableStateFlow<List<AiMessage>>(
        listOf(
            AiMessage(
                id = "welcome",
                isUser = false,
                text = "CodeForge AI Engine ready. Use the built-in Local Template Planner with zero setup, or connect your own Gemini / OpenAI-compatible API key in Settings. External file context is never sent without your consent.",
                provider = "System",
            )
        )
    )
    val aiMessages: StateFlow<List<AiMessage>> = _aiMessages.asStateFlow()

    private val _isAiThinking = MutableStateFlow(false)
    val isAiThinking: StateFlow<Boolean> = _isAiThinking.asStateFlow()

    // Tools: SDK, APK, Git, Logcat, Storage
    private val _sdkComponents = MutableStateFlow<List<SdkComponent>>(emptyList())
    val sdkComponents: StateFlow<List<SdkComponent>> = _sdkComponents.asStateFlow()

    private val _sdkMessage = MutableStateFlow<String?>(null)
    val sdkMessage: StateFlow<String?> = _sdkMessage.asStateFlow()

    private val _apkArtifacts = MutableStateFlow<List<ApkArtifact>>(emptyList())
    val apkArtifacts: StateFlow<List<ApkArtifact>> = _apkArtifacts.asStateFlow()

    private val _keystores = MutableStateFlow<List<KeystoreProfile>>(emptyList())
    val keystores: StateFlow<List<KeystoreProfile>> = _keystores.asStateFlow()

    private val _gitStatus = MutableStateFlow<GitRepoStatus?>(null)
    val gitStatus: StateFlow<GitRepoStatus?> = _gitStatus.asStateFlow()

    private val _logcatEntries = MutableStateFlow<List<LogcatEntry>>(emptyList())
    val logcatEntries: StateFlow<List<LogcatEntry>> = _logcatEntries.asStateFlow()

    private val _storageBreakdown = MutableStateFlow<StorageBreakdown?>(null)
    val storageBreakdown: StateFlow<StorageBreakdown?> = _storageBreakdown.asStateFlow()

    // XML Designer target path
    private val _designerXmlPath = MutableStateFlow<String?>(null)
    val designerXmlPath: StateFlow<String?> = _designerXmlPath.asStateFlow()

    init {
        viewModelScope.launch {
            ensureStarterProjectExists()
            refreshStorage()
            refreshSdkCatalog()
            refreshApks()
        }
    }

    private suspend fun ensureStarterProjectExists() {
        val current = db.projectDao().observeProjects().first()
        if (current.isEmpty()) {
            createProject(
                name = "ForgeStarter",
                packageName = "com.codeforge.starter",
                template = TemplateType.ANDROID_COMPOSE,
                openImmediately = false,
            )
        } else {
            val active = current.first()
            _activeProject.value = active
            _explorerDir.value = active.path
            refreshExplorer()
        }
    }

    fun navigateTo(dest: MainDestination) {
        _activeTool.value = ToolScreen.NONE
        _currentDestination.value = dest
    }

    fun openTool(tool: ToolScreen) {
        _activeTool.value = tool
        when (tool) {
            ToolScreen.SDK_MANAGER -> refreshSdkCatalog()
            ToolScreen.APK_MANAGER -> refreshApks()
            ToolScreen.GIT_MANAGER -> refreshGit()
            ToolScreen.LOGCAT -> refreshLogcat()
            ToolScreen.EXPLORER -> refreshExplorer()
            ToolScreen.LOCAL_AI -> refreshLocalAiRuntime()
            else -> Unit
        }
    }

    fun closeTool() {
        _activeTool.value = ToolScreen.NONE
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun postMessage(msg: String) {
        _statusMessage.value = msg
    }

    // ---- PROJECTS ----

    fun createProject(
        name: String,
        packageName: String,
        template: TemplateType,
        openImmediately: Boolean = true,
    ) {
        viewModelScope.launch {
            val safeName = WorkspacePathValidator.sanitizeName(name, "ForgeApp")
            val safePkg = WorkspacePathValidator.sanitizePackageName(packageName)
            var folderName = safeName
            var idx = 1
            while (File(workspace.projectsDir, folderName).exists()) {
                idx++
                folderName = "${safeName}_$idx"
            }
            val dir = workspace.projectDir(folderName)
            val fileCount = ProjectTemplateGenerator.generate(dir, safeName, safePkg, template)
            val entity = ProjectEntity(
                id = UUID.randomUUID().toString(),
                name = safeName,
                packageName = safePkg,
                language = template.language.label,
                templateId = template.id,
                path = dir.canonicalPath,
                lastModified = System.currentTimeMillis(),
                buildStatus = BuildStatus.NEVER.name,
                fileCount = fileCount,
            )
            db.projectDao().upsert(entity)
            _activeProject.value = entity
            _explorerDir.value = entity.path
            settingsStore.setLastActiveProject(entity.id)
            refreshExplorer()
            refreshStorage()
            postMessage("Created project '$safeName' ($fileCount files).")
            if (openImmediately) {
                val entryFile = dir.walkTopDown().firstOrNull {
                    it.isFile && (it.name == "MainActivity.kt" || it.name == "MainActivity.java" ||
                        it.name == "Main.kt" || it.name == "index.php" || it.name == "index.html")
                }
                if (entryFile != null) openFileInEditor(entryFile)
                else openTool(ToolScreen.EXPLORER)
            }
        }
    }

    fun openProject(project: ProjectEntity, openExplorer: Boolean = true) {
        _activeProject.value = project
        _explorerDir.value = project.path
        viewModelScope.launch {
            settingsStore.setLastActiveProject(project.id)
            refreshExplorer()
            refreshGit()
        }
        if (openExplorer) openTool(ToolScreen.EXPLORER)
    }

    fun togglePinProject(project: ProjectEntity) {
        viewModelScope.launch {
            db.projectDao().updatePinned(project.id, !project.isPinned)
        }
    }

    fun deleteProject(project: ProjectEntity) {
        viewModelScope.launch {
            val dir = File(project.path)
            if (WorkspacePathValidator.isInsideRoot(workspace.projectsDir, dir)) {
                dir.deleteRecursively()
            }
            db.recentFileDao().deleteForProject(project.id)
            db.projectDao().deleteById(project.id)
            if (_activeProject.value?.id == project.id) {
                _activeProject.value = null
            }
            refreshStorage()
            postMessage("Deleted project '${project.name}'.")
        }
    }

    fun backupProject(project: ProjectEntity) {
        viewModelScope.launch {
            val zip = workspace.backupProjectToZip(File(project.path), project.name)
            refreshStorage()
            postMessage("Backed up to Backups/${zip.name}")
        }
    }

    fun importProjectZip(uri: Uri, projectName: String) {
        viewModelScope.launch {
            runCatching {
                val safeName = WorkspacePathValidator.sanitizeName(projectName, "ImportedApp")
                val targetDir = workspace.projectDir(safeName)
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    workspace.importZipSafely(stream, targetDir)
                } ?: error("Unable to open ZIP stream")
                val count = workspace.countFiles(targetDir)
                val entity = ProjectEntity(
                    id = UUID.randomUUID().toString(),
                    name = safeName,
                    packageName = "com.imported.${safeName.lowercase()}",
                    language = "Mixed",
                    templateId = "imported",
                    path = targetDir.canonicalPath,
                    fileCount = count,
                )
                db.projectDao().upsert(entity)
                _activeProject.value = entity
                _explorerDir.value = targetDir.canonicalPath
                refreshExplorer()
                refreshStorage()
                postMessage("Imported '$safeName' ($count files safely extracted).")
            }.onFailure {
                postMessage("ZIP import failed: ${it.message}")
            }
        }
    }

    fun exportActiveProjectZip(outputStream: OutputStream) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                workspace.exportProjectZip(File(project.path), outputStream)
                outputStream.close()
                postMessage("Exported ${project.name}.zip")
            }.onFailure {
                postMessage("Export failed: ${it.message}")
            }
        }
    }

    // ---- EXPLORER ----

    fun refreshExplorer() {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            val root = File(project.path)
            val dir = File(_explorerDir.value)
            val validDir = if (dir.exists() && dir.isDirectory &&
                WorkspacePathValidator.isInsideRoot(root, dir)
            ) dir else root
            _explorerDir.value = validDir.canonicalPath
            _explorerItems.value = workspace.listChildren(root, validDir, _fileSortOrder.value)
            db.projectDao().updateFileCount(project.id, workspace.countFiles(root))
        }
    }

    fun navigateExplorerTo(dirPath: String) {
        _explorerDir.value = dirPath
        refreshExplorer()
    }

    fun navigateExplorerUp() {
        val project = _activeProject.value ?: return
        val current = File(_explorerDir.value)
        val root = File(project.path)
        if (current.canonicalPath != root.canonicalPath) {
            current.parentFile?.let {
                _explorerDir.value = it.canonicalPath
                refreshExplorer()
            }
        }
    }

    fun setSortOrder(order: FileSortOrder) {
        _fileSortOrder.value = order
        refreshExplorer()
    }

    fun createFileOrFolder(name: String, isDirectory: Boolean) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                val root = File(project.path)
                val current = File(_explorerDir.value)
                val rel = current.canonicalPath.removePrefix(root.canonicalPath).trimStart(File.separatorChar)
                val fullRel = if (rel.isEmpty()) name else "$rel/$name"
                if (isDirectory) workspace.createDirectory(root, fullRel)
                else {
                    val created = workspace.createFile(root, fullRel, defaultContentFor(name))
                    openFileInEditor(created)
                }
                refreshExplorer()
            }.onFailure { postMessage("Error: ${it.message}") }
        }
    }

    private fun defaultContentFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "kt" -> "package com.example\n\nclass ${fileName.substringBeforeLast('.')} {\n    \n}\n"
        "java" -> "package com.example;\n\npublic class ${fileName.substringBeforeLast('.')} {\n    \n}\n"
        "xml" -> "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\"\n    android:orientation=\"vertical\">\n</LinearLayout>\n"
        "php" -> "<?php\n// Created in CodeForge IDE\n"
        "json" -> "{\n  \n}\n"
        else -> ""
    }

    fun renameNode(node: FileNode, newName: String) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                workspace.renameFile(File(project.path), File(node.path), newName)
                refreshExplorer()
                postMessage("Renamed to $newName")
            }.onFailure { postMessage("Rename failed: ${it.message}") }
        }
    }

    fun duplicateNode(node: FileNode) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                workspace.duplicateEntry(File(project.path), File(node.path))
                refreshExplorer()
            }.onFailure { postMessage("Duplicate failed: ${it.message}") }
        }
    }

    fun deleteNode(node: FileNode) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                workspace.deleteRecursively(File(project.path), File(node.path))
                _editorTabs.update { tabs -> tabs.filterNot { it.path == node.path } }
                db.recentFileDao().deleteByPath(node.path)
                refreshExplorer()
                postMessage("Deleted ${node.name}")
            }.onFailure { postMessage("Delete failed: ${it.message}") }
        }
    }

    fun setClipboard(node: FileNode, move: Boolean) {
        _clipboardNode.value = node to move
        postMessage(if (move) "Ready to move '${node.name}'" else "Copied '${node.name}'")
    }

    fun pasteClipboard() {
        val project = _activeProject.value ?: return
        val (node, isMove) = _clipboardNode.value ?: return
        viewModelScope.launch {
            runCatching {
                val root = File(project.path)
                val dest = File(_explorerDir.value)
                if (isMove) workspace.moveEntry(root, File(node.path), dest)
                else workspace.copyEntry(root, File(node.path), dest)
                if (isMove) _clipboardNode.value = null
                refreshExplorer()
                postMessage("Pasted '${node.name}'")
            }.onFailure { postMessage("Paste failed: ${it.message}") }
        }
    }

    // ---- EDITOR ----

    fun openFileInEditor(file: File, targetLine: Int = 1) {
        viewModelScope.launch {
            val existingIdx = _editorTabs.value.indexOfFirst { it.path == file.canonicalPath }
            if (existingIdx >= 0) {
                _activeTabIndex.value = existingIdx
                _editorTabs.update { list ->
                    list.mapIndexed { i, t -> if (i == existingIdx) t.copy(cursorLine = targetLine) else t }
                }
            } else {
                val text = workspace.readText(file)
                val lang = WorkspaceManager.detectLanguage(file.name)
                val tab = EditorTab(
                    path = file.canonicalPath,
                    name = file.name,
                    language = lang,
                    content = text,
                    savedContent = text,
                    cursorLine = targetLine,
                    diskModifiedAt = file.lastModified(),
                    diskHash = patchEngine.sha256OfFile(file),
                )
                _editorTabs.update { it + tab }
                _activeTabIndex.value = _editorTabs.value.lastIndex
                _diagnostics.value = DiagnosticsAnalyzer.analyze(tab.path, tab.name, lang, text)
            }
            val proj = _activeProject.value
            db.recentFileDao().upsert(
                RecentFileEntity(
                    path = file.canonicalPath,
                    projectId = proj?.id.orEmpty(),
                    projectName = proj?.name ?: "Workspace",
                    fileName = file.name,
                    language = WorkspaceManager.detectLanguage(file.name),
                )
            )
            navigateTo(MainDestination.EDITOR)
        }
    }

    fun selectTab(index: Int) {
        if (index in _editorTabs.value.indices) {
            _activeTabIndex.value = index
            val tab = _editorTabs.value[index]
            _diagnostics.value = DiagnosticsAnalyzer.analyze(tab.path, tab.name, tab.language, tab.content)
            checkExternalFileChange(tab.path)
        }
    }

    fun closeTab(index: Int) {
        _editorTabs.update { tabs -> tabs.filterIndexed { i, _ -> i != index } }
        _activeTabIndex.value = (_activeTabIndex.value).coerceAtMost((_editorTabs.value.size - 1).coerceAtLeast(0))
    }

    fun updateActiveTabContent(newText: String) {
        val idx = _activeTabIndex.value
        val current = _editorTabs.value.getOrNull(idx) ?: return
        if (current.content == newText) return
        val nextUndo = (current.undoStack + current.content).takeLast(30)
        val updated = current.copy(
            content = newText,
            isModified = newText != current.savedContent,
            undoStack = nextUndo,
            redoStack = emptyList(),
        )
        _editorTabs.update { list -> list.mapIndexed { i, t -> if (i == idx) updated else t } }
        _diagnostics.value = DiagnosticsAnalyzer.analyze(updated.path, updated.name, updated.language, newText)
        if (settings.value.autoSave) {
            saveTab(idx, silent = true)
        }
    }

    fun undoActiveTab() {
        val idx = _activeTabIndex.value
        val current = _editorTabs.value.getOrNull(idx) ?: return
        val prev = current.undoStack.lastOrNull() ?: return
        val updated = current.copy(
            content = prev,
            isModified = prev != current.savedContent,
            undoStack = current.undoStack.dropLast(1),
            redoStack = (current.redoStack + current.content).takeLast(30),
        )
        _editorTabs.update { list -> list.mapIndexed { i, t -> if (i == idx) updated else t } }
        _diagnostics.value = DiagnosticsAnalyzer.analyze(updated.path, updated.name, updated.language, prev)
    }

    fun redoActiveTab() {
        val idx = _activeTabIndex.value
        val current = _editorTabs.value.getOrNull(idx) ?: return
        val next = current.redoStack.lastOrNull() ?: return
        val updated = current.copy(
            content = next,
            isModified = next != current.savedContent,
            undoStack = (current.undoStack + current.content).takeLast(30),
            redoStack = current.redoStack.dropLast(1),
        )
        _editorTabs.update { list -> list.mapIndexed { i, t -> if (i == idx) updated else t } }
        _diagnostics.value = DiagnosticsAnalyzer.analyze(updated.path, updated.name, updated.language, next)
    }

    fun saveTab(index: Int = _activeTabIndex.value, silent: Boolean = false) {
        val tab = _editorTabs.value.getOrNull(index) ?: return
        viewModelScope.launch {
            val file = File(tab.path)
            patchEngine.atomicWrite(file, tab.content)
            val newHash = patchEngine.sha256OfFile(file)
            _editorTabs.update { list ->
                list.mapIndexed { i, t ->
                    if (i == index) t.copy(
                        savedContent = t.content,
                        isModified = false,
                        diskModifiedAt = file.lastModified(),
                        diskHash = newHash,
                        hasExternalConflict = false,
                        externalDiskContent = null,
                    ) else t
                }
            }
            if (!silent) postMessage("Saved ${tab.name}")
            if (settings.value.continuousTestingEnabled) {
                scheduleContinuousCheck(file)
            }
        }
    }

    fun openXmlInDesigner(path: String?) {
        _designerXmlPath.value = path
        openTool(ToolScreen.DESIGNER)
    }

    fun saveDesignerXml(xml: String) {
        val targetPath = _designerXmlPath.value ?: run {
            val proj = _activeProject.value ?: return
            File(proj.path, "app/src/main/res/layout/activity_designed.xml").canonicalPath
        }
        viewModelScope.launch {
            val file = File(targetPath)
            workspace.writeText(file, xml, createBackup = file.exists())
            _designerXmlPath.value = targetPath
            refreshExplorer()
            postMessage("Saved layout to ${file.name}")
        }
    }

    // ---- BUILD ----

    fun runBuild(task: String) {
        val project = _activeProject.value ?: run {
            postMessage("Open or create a project first.")
            return
        }
        buildJob?.cancel()
        val started = System.currentTimeMillis()
        _buildLogs.value = emptyList()
        _isBuilding.value = true
        _buildProgress.value = 0.05f
        _toolchainReport.value = buildEngine.inspectToolchain()
        buildJob = viewModelScope.launch {
            var finalStatus = BuildStatus.FAILED
            var artifact: String? = null
            buildEngine.runBuildTask(File(project.path), task).collect { event ->
                _buildLogs.update { it + event.line }
                event.progress?.let { _buildProgress.value = it }
                event.diagnostic?.let { diag -> _diagnostics.update { (it + diag).takeLast(50) } }
                event.artifactPath?.let { artifact = it }
                event.status?.let { finalStatus = it }
            }
            _isBuilding.value = false
            val duration = System.currentTimeMillis() - started
            db.projectDao().updateBuildStatus(project.id, finalStatus.name)
            db.buildRecordDao().insert(
                BuildRecordEntity(
                    projectId = project.id,
                    projectName = project.name,
                    taskName = task,
                    status = finalStatus.name,
                    durationMs = duration,
                    artifactPath = artifact,
                    logSummary = _buildLogs.value.lastOrNull().orEmpty(),
                )
            )
            refreshApks()
            notifications.notify(
                category = KodoNotificationCategory.BUILD,
                title = "KODO Build: ${finalStatus.label}",
                message = "${project.name} — $task (${duration}ms)",
            )
        }
    }

    fun cancelBuild() {
        buildEngine.cancelBuild()
        buildJob?.cancel()
        _isBuilding.value = false
        _buildProgress.value = null
        _buildLogs.update { it + "Build cancelled by user." }
    }

    // ---- TERMINAL ----

    fun addTerminalSession() {
        val nextNum = _terminalSessions.value.size + 1
        val startDir = _activeProject.value?.path ?: workspace.projectsDir.absolutePath
        _terminalSessions.update {
            it + TerminalSession(
                id = UUID.randomUUID().toString(),
                title = "sh #$nextNum",
                workingDir = startDir,
                lines = listOf(TerminalLine(lineIdGen.getAndIncrement(), "Session #$nextNum ready.")),
            )
        }
        _activeTerminalIndex.value = _terminalSessions.value.lastIndex
    }

    fun selectTerminalSession(index: Int) {
        if (index in _terminalSessions.value.indices) _activeTerminalIndex.value = index
    }

    fun clearActiveTerminal() {
        val idx = _activeTerminalIndex.value
        _terminalSessions.update { list ->
            list.mapIndexed { i, s -> if (i == idx) s.copy(lines = emptyList()) else s }
        }
    }

    fun cancelTerminalProcess() {
        shellEngine.cancelActiveProcess()
        shellJob?.cancel()
        val idx = _activeTerminalIndex.value
        _terminalSessions.update { list ->
            list.mapIndexed { i, s ->
                if (i == idx) s.copy(
                    isRunning = false,
                    lines = s.lines + TerminalLine(lineIdGen.getAndIncrement(), "[Process terminated]", isError = true),
                ) else s
            }
        }
    }

    fun runTerminalCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        if (trimmed == "clear") {
            clearActiveTerminal()
            return
        }
        val idx = _activeTerminalIndex.value
        val session = _terminalSessions.value.getOrNull(idx) ?: return
        _terminalSessions.update { list ->
            list.mapIndexed { i, s ->
                if (i == idx) s.copy(
                    lines = s.lines + TerminalLine(lineIdGen.getAndIncrement(), "$ $trimmed", isCommand = true),
                    history = (listOf(trimmed) + s.history.filterNot { it == trimmed }).take(40),
                    isRunning = true,
                ) else s
            }
        }
        shellJob?.cancel()
        shellJob = viewModelScope.launch {
            shellEngine.executeCommand(trimmed, File(session.workingDir)).collect { ev ->
                _terminalSessions.update { list ->
                    list.mapIndexed { i, s ->
                        if (i == idx) s.copy(
                            workingDir = ev.newWorkingDir ?: s.workingDir,
                            lastExitCode = ev.exitCode ?: s.lastExitCode,
                            lines = (s.lines + TerminalLine(
                                id = lineIdGen.getAndIncrement(),
                                text = ev.text,
                                isError = ev.isError,
                                isSuccess = ev.isSuccess,
                            )).takeLast(1200),
                        ) else s
                    }
                }
            }
            _terminalSessions.update { list ->
                list.mapIndexed { i, s -> if (i == idx) s.copy(isRunning = false) else s }
            }
        }
    }

    // ---- AI EXECUTOR & ASSISTANT ----

    fun generateExecutionPlan(prompt: String) {
        if (prompt.isBlank()) return
        _executionLogs.value = emptyList()
        viewModelScope.launch {
            val s = settings.value
            val useRemote = !s.offlineModeEnabled && s.aiProvider != "local_planner" && s.aiConsentExternalSend
            if (s.aiProvider != "local_planner" && s.offlineModeEnabled) {
                privacyMonitor.checkAndRecordOutbound(s.aiProvider, "AI plan generation")
            }
            val key = if (s.aiProvider == "gemini_rest") secureCreds.getSecret(SecureCredentialStore.KEY_GEMINI_API)
            else secureCreds.getSecret(SecureCredentialStore.KEY_OPENAI_API)

            if (useRemote && !key.isNullOrBlank()) {
                _isAiThinking.value = true
                val sys = """
                    You are CodeForge IDE's project planner. Return ONLY a valid JSON object matching:
                    {"project_name":"Name","summary":"Brief plan","operations":[{"operation_id":"op_1","operation_type":"CREATE_DIR|WRITE_FILE","relative_path":"Name/path","content":"full source code","execution_order":1}]}
                    Generate complete, working source files with no placeholders.
                """.trimIndent()
                val resp = aiClient.sendPrompt(s.aiProvider, key, s.aiModel, s.aiBaseUrl, sys, prompt)
                _isAiThinking.value = false
                resp.onSuccess { text ->
                    val parsed = aiClient.tryParsePlanJson(text, workspace.projectsDir)
                    if (parsed != null) {
                        _pendingPlan.value = parsed
                        return@launch
                    }
                }.onFailure {
                    postMessage("Remote AI error (${it.message}). Showing Local Planner preview.")
                }
            }
            _pendingPlan.value = LocalProjectPlanner.buildPlan(prompt, workspace.projectsDir)
        }
    }

    fun dismissPendingPlan() {
        _pendingPlan.value = null
    }

    fun executePendingPlan() {
        val plan = _pendingPlan.value ?: return
        _pendingPlan.value = null
        _isExecutingPlan.value = true
        _executionLogs.value = emptyList()
        viewModelScope.launch {
            val projectId = UUID.randomUUID().toString()
            aiExecutor.execute(plan, workspace.projectsDir, projectId).collect { log ->
                _executionLogs.update { it + log }
            }
            val dir = File(workspace.projectsDir, plan.projectName)
            if (dir.exists()) {
                val count = workspace.countFiles(dir)
                val lang = when {
                    dir.walkTopDown().any { it.extension == "kt" } -> "Kotlin"
                    dir.walkTopDown().any { it.extension == "php" } -> "PHP"
                    dir.walkTopDown().any { it.extension == "java" } -> "Java"
                    else -> "HTML/JS"
                }
                val entity = ProjectEntity(
                    id = projectId,
                    name = plan.projectName,
                    packageName = "com.codeforge.${plan.projectName.lowercase().filter { it.isLetterOrDigit() }}",
                    language = lang,
                    templateId = "ai_generated",
                    path = dir.canonicalPath,
                    fileCount = count,
                )
                db.projectDao().upsert(entity)
                _activeProject.value = entity
                _explorerDir.value = dir.canonicalPath
                refreshExplorer()
                refreshStorage()
            }
            _isExecutingPlan.value = false
            postMessage("Executed plan '${plan.projectName}'.")
        }
    }

    fun undoLastAiBatch() {
        viewModelScope.launch {
            val msg = aiExecutor.undoLastBatch(workspace.projectsDir)
            refreshExplorer()
            refreshStorage()
            postMessage(msg)
        }
    }

    fun sendAiAssistantMessage(prompt: String, includeActiveFile: Boolean) {
        if (prompt.isBlank()) return
        _aiMessages.update {
            it + AiMessage(UUID.randomUUID().toString(), isUser = true, text = prompt)
        }
        viewModelScope.launch {
            val s = settings.value
            val activeTab = _editorTabs.value.getOrNull(_activeTabIndex.value)
            val contextText = if (includeActiveFile && activeTab != null && !s.offlineModeEnabled && s.aiConsentExternalSend) {
                "\n\nActive file (${activeTab.name}):\n```\n${activeTab.content.take(6000)}\n```"
            } else ""

            val key = when (s.aiProvider) {
                "gemini_rest" -> secureCreds.getSecret(SecureCredentialStore.KEY_GEMINI_API)
                "openai_compatible" -> secureCreds.getSecret(SecureCredentialStore.KEY_OPENAI_API)
                else -> null
            }

            if (s.aiProvider != "local_planner" && s.offlineModeEnabled) {
                privacyMonitor.checkAndRecordOutbound(s.aiProvider, "AI chat message")
            }

            if (!s.offlineModeEnabled && s.aiProvider != "local_planner" && !key.isNullOrBlank() && s.aiConsentExternalSend) {
                _isAiThinking.value = true
                val sys = "You are CodeForge IDE's senior Android engineering assistant. Be concise, practical, and provide real working Kotlin/Java/XML/PHP/SQL code."
                val result = aiClient.sendPrompt(s.aiProvider, key, s.aiModel, s.aiBaseUrl, sys, prompt + contextText)
                _isAiThinking.value = false
                result.onSuccess { reply ->
                    _aiMessages.update {
                        it + AiMessage(UUID.randomUUID().toString(), false, reply, provider = s.aiProvider)
                    }
                }.onFailure { err ->
                    _aiMessages.update {
                        it + AiMessage(UUID.randomUUID().toString(), false, "Provider error: ${err.message}", provider = "Error")
                    }
                }
            } else {
                val plan = if (prompt.contains("create", true) || prompt.contains("build", true) || prompt.contains("generate", true)) {
                    LocalProjectPlanner.buildPlan(prompt, workspace.projectsDir)
                } else null
                val note = buildString {
                    appendLine("Mode: Local Offline Assistant (no remote API key active).")
                    if (plan != null) {
                        appendLine("I drafted a validated project plan for '${plan.projectName}' (${plan.fileCount} files, ${plan.dirCount} dirs). Tap 'Open in AI Executor' below to preview and run it on disk.")
                    } else if (activeTab != null) {
                        val diags = DiagnosticsAnalyzer.analyze(activeTab.path, activeTab.name, activeTab.language, activeTab.content)
                        val syms = DiagnosticsAnalyzer.extractSymbols(activeTab.language, activeTab.content)
                        appendLine("Static analysis of `${activeTab.name}`: ${activeTab.content.lines().size} lines, ${syms.size} symbols, ${diags.size} diagnostics.")
                        diags.take(5).forEach { appendLine("• Line ${it.line}: ${it.message}") }
                        appendLine("\nConnect an optional Gemini or OpenAI-compatible API key in Settings for free-form code generation and deep refactoring.")
                    } else {
                        appendLine("Open a file for static diagnostics, or ask me to 'Create a PHP e-commerce store named MyStore' to generate a structured file plan locally.")
                    }
                }
                _aiMessages.update {
                    it + AiMessage(UUID.randomUUID().toString(), false, note, provider = "Local Analyzer", plan = plan)
                }
            }
        }
    }

    fun stagePlanFromChat(plan: AiExecutionPlan) {
        _pendingPlan.value = plan
        navigateTo(MainDestination.TERMINAL)
    }

    // ---- SDK, APK, GIT, LOGCAT, STORAGE ----

    fun refreshSdkCatalog() {
        _sdkComponents.value = sdkManager.catalog(acceptedLicenses.value)
        _toolchainReport.value = buildEngine.inspectToolchain()
    }

    fun acceptSdkLicense(licenseName: String) {
        viewModelScope.launch {
            settingsStore.acceptLicense(licenseName)
            refreshSdkCatalog()
        }
    }

    fun installSdkComponent(component: SdkComponent) {
        viewModelScope.launch {
            sdkManager.installComponent(component).collect { p ->
                _sdkMessage.value = p.message
                _sdkComponents.update { list ->
                    list.map { if (it.id == component.id) it.copy(downloadProgress = if (p.completed) null else p.progress) else it }
                }
            }
            refreshSdkCatalog()
            refreshStorage()
        }
    }

    fun removeSdkComponent(component: SdkComponent) {
        viewModelScope.launch {
            sdkManager.removeComponent(component)
            refreshSdkCatalog()
            refreshStorage()
            postMessage("Removed ${component.name}")
        }
    }

    fun refreshApks() {
        viewModelScope.launch {
            _apkArtifacts.value = apkManager.scanArtifacts()
            _keystores.value = apkManager.listKeystores()
        }
    }

    fun installApk(artifact: ApkArtifact) {
        apkManager.installApk(artifact).onFailure { postMessage("Install failed: ${it.message}") }
    }

    fun shareArtifact(artifact: ApkArtifact) {
        apkManager.shareArtifact(artifact).onFailure { postMessage("Share failed: ${it.message}") }
    }

    fun deleteArtifact(artifact: ApkArtifact) {
        viewModelScope.launch {
            apkManager.deleteArtifact(artifact)
            refreshApks()
            refreshStorage()
        }
    }

    fun refreshGit() {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            _gitStatus.value = gitManager.inspectRepository(File(project.path))
        }
    }

    fun initGitRepo() {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            val msg = gitManager.initRepository(File(project.path))
            refreshGit()
            postMessage(msg)
        }
    }

    fun runGitCommand(cmd: String) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            val out = gitManager.runGitCommand(File(project.path), cmd)
            refreshGit()
            postMessage(out.take(180))
        }
    }

    fun refreshLogcat() {
        viewModelScope.launch {
            _logcatEntries.value = logcatService.captureLogs()
        }
    }

    fun clearLogcat() {
        viewModelScope.launch {
            logcatService.clearLogs()
            _logcatEntries.value = emptyList()
        }
    }

    fun refreshStorage() {
        viewModelScope.launch {
            _storageBreakdown.value = workspace.storageBreakdown()
        }
    }

    fun cleanWorkspaceCache() {
        viewModelScope.launch {
            val freed = workspace.cleanCache()
            refreshStorage()
            postMessage("Cleaned cache (${WorkspaceManager.formatBytes(freed)} freed).")
        }
    }

    fun saveApiKey(providerKey: String, value: String) {
        secureCreds.putSecret(providerKey, value.trim())
        _keyFlags.value = Pair(
            secureCreds.hasSecret(SecureCredentialStore.KEY_GEMINI_API),
            secureCreds.hasSecret(SecureCredentialStore.KEY_OPENAI_API),
        )
        postMessage(if (value.isBlank()) "API key removed." else "API key encrypted in Android Keystore.")
    }

    fun clearBuildHistory() {
        viewModelScope.launch { db.buildRecordDao().clearAll() }
    }

    // ---- QUALITY, TESTING & SELF-REPAIR ----

    fun runQualityCheck(gateProfile: String = "DEBUG", autoApply: Boolean = false, maxIterations: Int = 5) {
        val project = _activeProject.value ?: run {
            postMessage("Select or create a project first.")
            return
        }
        viewModelScope.launch {
            val report = qualityEngine.runFullPipeline(
                projectId = project.id,
                projectName = project.name,
                projectRoot = File(project.path),
                gateProfile = gateProfile,
                autoApplySafeRepairs = autoApply,
                maxRepairIterations = maxIterations,
                fromAiGeneration = false,
            )
            refreshExplorer()
            val summary = "Quality check finished: ${report.overallStatus.label} (${report.issues.size} findings)."
            postMessage(summary)
            notifications.notify(
                category = KodoNotificationCategory.BUILD,
                title = "KODO Quality Check",
                message = "${project.name}: ${report.overallStatus.label} (${report.issues.size} findings)",
            )
        }
    }

    fun runAiAutoDevelopment(prompt: String, maxIterations: Int = 5) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            val plan = LocalProjectPlanner.buildPlan(prompt, workspace.projectsDir)
            val projectId = UUID.randomUUID().toString()
            aiExecutor.execute(plan, workspace.projectsDir, projectId).collect { }
            val dir = File(workspace.projectsDir, plan.projectName)
            if (dir.exists()) {
                val count = workspace.countFiles(dir)
                val entity = ProjectEntity(
                    id = projectId,
                    name = plan.projectName,
                    packageName = "com.kodo.${plan.projectName.lowercase().filter { it.isLetterOrDigit() }}",
                    language = if (dir.walkTopDown().any { it.extension == "kt" }) "Kotlin" else "Java",
                    templateId = "ai_auto_dev",
                    path = dir.canonicalPath,
                    fileCount = count,
                )
                db.projectDao().upsert(entity)
                _activeProject.value = entity
                _explorerDir.value = dir.canonicalPath
                val report = qualityEngine.runFullPipeline(
                    projectId = projectId,
                    projectName = entity.name,
                    projectRoot = dir,
                    gateProfile = "DEBUG",
                    autoApplySafeRepairs = true,
                    maxRepairIterations = maxIterations,
                    fromAiGeneration = true,
                )
                refreshExplorer()
                refreshStorage()
                postMessage("AI Auto Dev completed for '${entity.name}': ${report.overallStatus.label}.")
            }
        }
    }

    fun acceptPatch(patch: PatchProposal) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            qualityEngine.acceptPatch(project.id, File(project.path), patch)
                .onSuccess {
                    refreshExplorer()
                    postMessage("Patch applied to ${patch.relativePath} (backup saved).")
                }
                .onFailure { postMessage("Patch failed: ${it.message}") }
        }
    }

    fun rejectPatch(patch: PatchProposal) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            qualityEngine.rejectPatch(project.id, patch)
            postMessage("Rejected patch for ${patch.relativePath}.")
        }
    }

    fun undoRepair(repairId: String) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            val ok = qualityEngine.undoRepair(repairId, File(project.path))
            refreshExplorer()
            postMessage(if (ok) "Restored original file from backup." else "Backup not found for undo.")
        }
    }

    fun exportQualityReport(format: String) {
        val report = qualityEngine.latestReport.value ?: return
        viewModelScope.launch {
            val file = QualityReportGenerator.saveReportFile(workspace, report, format)
            postMessage("Exported report to Logs/${file.name}")
        }
    }

    // ---- LIVE AI CODING AGENT, EDITOR SYNC & CONTINUOUS TESTING ----

    fun setAgentMode(mode: AgentControlMode) {
        liveAgent.setMode(mode)
        viewModelScope.launch { settingsStore.setAgentMode(mode.name) }
    }

    fun setContinuousTesting(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setContinuousTesting(enabled)
            postMessage(if (enabled) "Continuous testing enabled (runs after file saves)." else "Continuous testing disabled.")
        }
    }

    fun runLiveAgentTask(prompt: String, maxRepairAttempts: Int = 5) {
        val project = _activeProject.value ?: run {
            postMessage("Open or create a project first so the AI agent has a workspace.")
            return
        }
        if (prompt.isBlank()) return
        val s = settings.value
        val mode = runCatching { AgentControlMode.valueOf(s.agentControlMode) }.getOrDefault(AgentControlMode.ASSISTED)
        val key = when (s.aiProvider) {
            "gemini_rest" -> secureCreds.getSecret(SecureCredentialStore.KEY_GEMINI_API)
            "openai_compatible" -> secureCreds.getSecret(SecureCredentialStore.KEY_OPENAI_API)
            else -> null
        }

        val job = viewModelScope.launch {
            val report = liveAgent.runTask(
                projectId = project.id,
                projectName = project.name,
                projectRoot = File(project.path),
                prompt = prompt,
                mode = mode,
                maxRepairAttempts = maxRepairAttempts,
                remoteProvider = s.aiProvider,
                remoteApiKey = key,
                remoteModel = s.aiModel,
                remoteBaseUrl = s.aiBaseUrl,
                allowExternalSend = !s.offlineModeEnabled && s.aiConsentExternalSend,
                onFileEvent = { ev -> handleLiveFileEvent(ev) },
            )
            refreshExplorer()
            refreshFileVersions()
            refreshStorage()
            postMessage("Agent ${report.finalStatus.badge}: ${report.filesCreated.size} created, ${report.filesModified.size} modified.")
        }
        liveAgent.attachJob(job)
    }

    fun pauseAgent() = liveAgent.pause()
    fun resumeAgent() = liveAgent.resume()
    fun cancelAgent() = liveAgent.cancel()
    fun respondToAgentApproval(approved: Boolean) = liveAgent.respondToApproval(approved)

    fun undoLastAgentTask() {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            val msg = liveAgent.undoLastTask(File(project.path))
            _editorTabs.value.forEach { tab -> checkExternalFileChange(tab.path, forceReloadIfClean = true) }
            refreshExplorer()
            refreshFileVersions()
            refreshStorage()
            postMessage(msg)
        }
    }

    fun runAgentCommand(command: String) {
        val project = _activeProject.value ?: return
        if (command.isBlank()) return
        viewModelScope.launch {
            val result = liveAgent.runAllowlistedCommand(File(project.path), command)
            _agentCommandOutput.update { (listOf(result) + it).take(20) }
            refreshExplorer()
        }
    }

    fun refreshFileVersions(relativePath: String? = null) {
        _fileVersions.value = patchEngine.listVersions(relativePath)
    }

    fun restoreFileVersion(entry: FileVersionEntry) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            val op = AgentFileOperation(
                id = "restore_${System.currentTimeMillis()}",
                type = AgentFileOpType.RESTORE_VERSION,
                relativePath = entry.relativePath,
                targetPath = entry.backupPath,
                reason = "User requested version restore",
            )
            val res = patchEngine.execute(File(project.path), op) { ev -> handleLiveFileEvent(ev) }
            refreshExplorer()
            refreshFileVersions()
            postMessage(res.executionResult)
        }
    }

    fun openTabDiffReview(tabPath: String) {
        val tab = _editorTabs.value.firstOrNull { it.path == tabPath } ?: return
        val compareTarget = tab.externalDiskContent ?: tab.savedContent
        _activeDiffPreview.value = UnifiedDiffGenerator.diff(tab.name, compareTarget, tab.content)
    }

    fun closeTabDiffReview() {
        _activeDiffPreview.value = null
    }

    fun dismissAiModifiedBanner(tabPath: String) {
        _editorTabs.update { list ->
            list.map { if (it.path == tabPath) it.copy(aiModifiedBanner = false) else it }
        }
    }

    fun resolveEditorConflict(tabPath: String, acceptDisk: Boolean) {
        _editorTabs.update { list ->
            list.map { tab ->
                if (tab.path != tabPath) tab
                else if (acceptDisk) {
                    val diskText = tab.externalDiskContent ?: runCatching { File(tabPath).readText(Charsets.UTF_8) }.getOrDefault(tab.content)
                    val newCursor = tab.cursorLine.coerceIn(1, maxOf(1, diskText.lines().size))
                    val f = File(tabPath)
                    _diagnostics.value = DiagnosticsAnalyzer.analyze(tab.path, tab.name, tab.language, diskText)
                    tab.copy(
                        content = diskText,
                        savedContent = diskText,
                        cursorLine = newCursor,
                        isModified = false,
                        hasExternalConflict = false,
                        externalDiskContent = null,
                        aiModifiedBanner = false,
                        diskModifiedAt = f.lastModified(),
                        diskHash = patchEngine.sha256OfFile(f),
                    )
                } else {
                    tab.copy(hasExternalConflict = false, externalDiskContent = null)
                }
            }
        }
    }

    private fun handleLiveFileEvent(ev: FileChangeEvent) {
        _editorTabs.update { tabs ->
            tabs.mapNotNull { tab ->
                if (tab.path != ev.absolutePath) return@mapNotNull tab
                when (ev.changeType) {
                    "DELETED" -> {
                        if (tab.isModified) tab.copy(hasExternalConflict = true, externalDiskContent = "")
                        else null
                    }
                    else -> {
                        val diskText = ev.newContent ?: runCatching { File(ev.absolutePath).readText(Charsets.UTF_8) }.getOrDefault(tab.content)
                        if (tab.isModified) {
                            // Never silently overwrite unsaved user edits!
                            tab.copy(
                                hasExternalConflict = true,
                                externalDiskContent = diskText,
                                lastBackupPath = ev.backupPath ?: tab.lastBackupPath,
                            )
                        } else {
                            if (_editorTabs.value.getOrNull(_activeTabIndex.value)?.path == tab.path) {
                                _diagnostics.value = DiagnosticsAnalyzer.analyze(tab.path, tab.name, tab.language, diskText)
                            }
                            tab.copy(
                                content = diskText,
                                savedContent = diskText,
                                cursorLine = tab.cursorLine.coerceIn(1, maxOf(1, diskText.lines().size)),
                                diskModifiedAt = ev.newDiskModifiedAt,
                                diskHash = ev.newDiskHash,
                                aiModifiedBanner = true,
                                hasExternalConflict = false,
                                externalDiskContent = null,
                                lastBackupPath = ev.backupPath ?: tab.lastBackupPath,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkExternalFileChange(tabPath: String, forceReloadIfClean: Boolean = false) {
        viewModelScope.launch {
            val file = File(tabPath)
            if (!file.exists()) return@launch
            val diskHash = patchEngine.sha256OfFile(file)
            val currentTab = _editorTabs.value.firstOrNull { it.path == tabPath } ?: return@launch
            if (diskHash.isNotEmpty() && diskHash != currentTab.diskHash) {
                val diskText = workspace.readText(file)
                if (currentTab.isModified) {
                    _editorTabs.update { list ->
                        list.map {
                            if (it.path == tabPath) it.copy(hasExternalConflict = true, externalDiskContent = diskText) else it
                        }
                    }
                } else if (forceReloadIfClean || currentTab.diskHash.isNotEmpty()) {
                    _editorTabs.update { list ->
                        list.map {
                            if (it.path == tabPath) it.copy(
                                content = diskText,
                                savedContent = diskText,
                                diskModifiedAt = file.lastModified(),
                                diskHash = diskHash,
                                aiModifiedBanner = true,
                            ) else it
                        }
                    }
                }
            }
        }
    }

    private fun scheduleContinuousCheck(changedFile: File) {
        val project = _activeProject.value ?: return
        continuousTestJob?.cancel()
        continuousTestJob = viewModelScope.launch {
            kotlinx.coroutines.delay(1800)
            val event = liveAgent.runContinuousCheckForFile(File(project.path), changedFile)
            projectIndexer.updateFileIncremental(File(project.path), changedFile)
            if (event.errorCount > 0) {
                postMessage("Continuous Test: ${event.relativePath} has ${event.errorCount} error(s).")
            }
        }
    }

    // ---- LOCAL AI RUNTIME, PROJECT INDEXER & OFFLINE PRIVACY ----

    fun setOfflineMode(enabled: Boolean) {
        privacyMonitor.setOfflineMode(enabled)
        viewModelScope.launch {
            settingsStore.setOfflineMode(enabled)
            postMessage(if (enabled) "Strict Offline Mode enabled." else "Optional network access enabled.")
        }
    }

    fun clearNetworkEvents() = privacyMonitor.clearEvents()

    fun refreshLocalAiRuntime() {
        viewModelScope.launch {
            localAiRuntime.refreshMemoryAndModels()
            privacyMonitor.setOfflineMode(settings.value.offlineModeEnabled)
        }
    }

    fun importGgufModel(uri: Uri, displayName: String) {
        viewModelScope.launch {
            localAiRuntime.importModelFromUri(uri, displayName)
                .onSuccess {
                    val msg = "Imported local model '${it.metadata.modelName}' (${it.compatibility.label})."
                    postMessage(msg)
                    notifications.notify(KodoNotificationCategory.DOWNLOAD, "KODO Model Imported", msg)
                }
                .onFailure {
                    postMessage("Model import failed: ${it.message}")
                    notifications.notify(KodoNotificationCategory.DOWNLOAD, "KODO Model Import Failed", it.message ?: "Unknown error")
                }
        }
    }

    fun loadLocalModel(entry: LocalModelEntry) {
        localAiRuntime.loadModel(entry)
            .onSuccess { postMessage(it) }
            .onFailure { postMessage("Cannot load model: ${it.message}") }
    }

    fun unloadLocalModel() {
        localAiRuntime.unloadModel()
        postMessage("Local model unloaded and RAM released.")
    }

    fun deleteLocalModel(entry: LocalModelEntry) {
        val ok = localAiRuntime.deleteModel(entry)
        postMessage(if (ok) "Deleted ${entry.fileName}" else "Failed to delete model.")
    }

    fun updateLocalInferenceConfig(config: LocalInferenceConfig) {
        localAiRuntime.updateConfig(config)
    }

    fun rebuildProjectIndex() {
        val project = _activeProject.value ?: run {
            postMessage("Open or create a project first.")
            return
        }
        viewModelScope.launch {
            val snap = projectIndexer.indexProject(File(project.path), project.name)
            _projectIndex.value = snap
            postMessage("Indexed ${snap.fileCount} files (${snap.symbols.size} symbols).")
        }
    }
}
