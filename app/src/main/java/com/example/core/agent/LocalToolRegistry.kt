package com.example.core.agent

import com.example.core.index.ProjectIndexer
import com.example.core.quality.BuildValidationEngine
import com.example.core.quality.ProjectInspector
import com.example.core.quality.StaticAnalysisEngine
import com.example.core.quality.TestOrchestrator
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import java.io.File

enum class LocalAgentTool(val id: String, val category: String, val description: String, val requiresConfirm: Boolean = false) {
    READ_FILE("READ_FILE", "Files", "Read file contents inside workspace"),
    WRITE_FILE("WRITE_FILE", "Files", "Write complete file contents atomically"),
    CREATE_FILE("CREATE_FILE", "Files", "Create a new file with initial contents"),
    CREATE_DIRECTORY("CREATE_DIRECTORY", "Files", "Create directory hierarchy"),
    UPDATE_FILE("UPDATE_FILE", "Files", "Update existing file with version backup"),
    DELETE_FILE("DELETE_FILE", "Files", "Delete file with automatic backup", requiresConfirm = true),
    RENAME_FILE("RENAME_FILE", "Files", "Rename file within workspace"),
    MOVE_FILE("MOVE_FILE", "Files", "Move file within workspace"),
    COPY_FILE("COPY_FILE", "Files", "Copy file within workspace"),
    SEARCH_FILES("SEARCH_FILES", "Search", "Search files by name or text"),
    SEARCH_SYMBOLS("SEARCH_SYMBOLS", "Search", "Search indexed classes, functions & IDs"),
    REPLACE_TEXT("REPLACE_TEXT", "Edit", "Targeted substring replacement"),
    APPLY_PATCH("APPLY_PATCH", "Edit", "Apply validated minimal patch"),
    COMPARE_FILES("COMPARE_FILES", "Edit", "Compute line-by-line unified diff"),
    RESTORE_BACKUP("RESTORE_BACKUP", "Edit", "Restore file from SHA-256 backup", requiresConfirm = true),
    RUN_COMPILER("RUN_COMPILER", "Build", "Run local compiler if toolchain installed"),
    RUN_TESTS("RUN_TESTS", "Test", "Run available local unit/static test suites"),
    RUN_LINT("RUN_LINT", "Test", "Run Android Lint / static analysis checks"),
    RUN_BUILD("RUN_BUILD", "Build", "Run Gradle build (reports TOOLCHAIN MISSING if absent)"),
    INSPECT_APK("INSPECT_APK", "Build", "Inspect APK ZIP structure & signature"),
    READ_BUILD_LOGS("READ_BUILD_LOGS", "Build", "Read latest local build logs"),
    ANALYZE_ERRORS("ANALYZE_ERRORS", "Analysis", "Run static & security error detection"),
    CHECK_DEPENDENCIES("CHECK_DEPENDENCIES", "Analysis", "Inspect Gradle dependencies & graph"),
}

data class ToolCallRequest(
    val tool: LocalAgentTool,
    val relativePath: String = "",
    val targetPath: String = "",
    val query: String = "",
    val content: String = "",
    val searchText: String = "",
)

data class ToolCallResult(
    val tool: LocalAgentTool,
    val ok: Boolean,
    val summary: String,
    val output: String = "",
    val blockedReason: String? = null,
)

/**
 * Validated local execution engine for all 23 structured agent tools.
 * Every filesystem call is strictly sandboxed to the active project directory.
 */
class LocalToolRegistry(
    private val workspace: WorkspaceManager,
    private val patchEngine: SmartFilePatchEngine,
    private val indexer: ProjectIndexer,
    private val buildValidator: BuildValidationEngine,
) {
    private val inspector = ProjectInspector()
    private val staticAnalyzer = StaticAnalysisEngine()
    private val testOrchestrator = TestOrchestrator(buildValidator)

    suspend fun dispatch(
        projectRoot: File,
        projectName: String,
        request: ToolCallRequest,
        onFileEvent: (FileChangeEvent) -> Unit = {},
    ): ToolCallResult {
        if (request.relativePath.isNotBlank()) {
            val safeCheck = runCatching { WorkspacePathValidator.resolveSafe(projectRoot, request.relativePath) }
            if (safeCheck.isFailure) {
                return ToolCallResult(
                    tool = request.tool,
                    ok = false,
                    summary = "Blocked unsafe path: ${request.relativePath}",
                    blockedReason = safeCheck.exceptionOrNull()?.message,
                )
            }
        }

        return when (request.tool) {
            LocalAgentTool.READ_FILE -> runFileTool(projectRoot, AgentFileOpType.READ_FILE, request, onFileEvent)
            LocalAgentTool.WRITE_FILE, LocalAgentTool.UPDATE_FILE -> runFileTool(projectRoot, AgentFileOpType.UPDATE_FILE, request, onFileEvent)
            LocalAgentTool.CREATE_FILE -> runFileTool(projectRoot, AgentFileOpType.CREATE_FILE, request, onFileEvent)
            LocalAgentTool.CREATE_DIRECTORY -> runFileTool(projectRoot, AgentFileOpType.CREATE_DIRECTORY, request, onFileEvent)
            LocalAgentTool.DELETE_FILE -> runFileTool(projectRoot, AgentFileOpType.DELETE_FILE, request, onFileEvent)
            LocalAgentTool.RENAME_FILE -> runFileTool(projectRoot, AgentFileOpType.RENAME_FILE, request, onFileEvent)
            LocalAgentTool.MOVE_FILE -> runFileTool(projectRoot, AgentFileOpType.MOVE_FILE, request, onFileEvent)
            LocalAgentTool.COPY_FILE -> runFileTool(projectRoot, AgentFileOpType.COPY_FILE, request, onFileEvent)
            LocalAgentTool.SEARCH_FILES -> runFileTool(projectRoot, AgentFileOpType.SEARCH_FILES, request, onFileEvent)
            LocalAgentTool.REPLACE_TEXT -> runFileTool(projectRoot, AgentFileOpType.REPLACE_TEXT, request, onFileEvent)
            LocalAgentTool.APPLY_PATCH -> runFileTool(projectRoot, AgentFileOpType.APPLY_PATCH, request, onFileEvent)
            LocalAgentTool.COMPARE_FILES -> runFileTool(projectRoot, AgentFileOpType.COMPARE_FILES, request, onFileEvent)
            LocalAgentTool.RESTORE_BACKUP -> runFileTool(projectRoot, AgentFileOpType.RESTORE_VERSION, request, onFileEvent)
            LocalAgentTool.SEARCH_SYMBOLS -> {
                val snap = indexer.indexProject(projectRoot, projectName)
                val hits = snap.searchSymbols(request.query)
                ToolCallResult(
                    tool = request.tool,
                    ok = true,
                    summary = "Found ${hits.size} symbol(s) for '${request.query}'",
                    output = hits.take(25).joinToString("\n") { "${it.kind.label} ${it.name} (${it.relativePath}:${it.line})" },
                )
            }
            LocalAgentTool.RUN_COMPILER, LocalAgentTool.RUN_BUILD -> {
                val res = buildValidator.runGradleValidation(projectRoot, "assembleDebug")
                ToolCallResult(
                    tool = request.tool,
                    ok = res.status == com.example.core.quality.QualityStatus.PASSED,
                    summary = "Build status: ${res.status.label}",
                    output = res.logLines.takeLast(12).joinToString("\n"),
                )
            }
            LocalAgentTool.RUN_TESTS -> {
                val results = testOrchestrator.runAllAvailable(projectRoot)
                val summary = results.joinToString(" | ") { "${it.category}: ${it.status.label}" }
                ToolCallResult(
                    tool = request.tool,
                    ok = results.none { it.status == com.example.core.quality.QualityStatus.FAILED },
                    summary = summary,
                    output = results.joinToString("\n") { "${it.category}: P=${it.passed} F=${it.failed} S=${it.skipped} NR=${it.notRun} (${it.environmentNote})" },
                )
            }
            LocalAgentTool.RUN_LINT, LocalAgentTool.ANALYZE_ERRORS -> {
                val issues = staticAnalyzer.analyzeProject(projectRoot)
                ToolCallResult(
                    tool = request.tool,
                    ok = issues.none { it.severity >= com.example.core.quality.IssueSeverity.ERROR },
                    summary = "Static analysis: ${issues.size} finding(s)",
                    output = issues.take(15).joinToString("\n") { "[${it.severity.name}] ${it.relativePath}:${it.line} — ${it.message}" },
                )
            }
            LocalAgentTool.INSPECT_APK -> {
                val apks = workspace.apkDir.listFiles()?.filter { it.extension.equals("apk", true) }.orEmpty()
                ToolCallResult(
                    tool = request.tool,
                    ok = true,
                    summary = "${apks.size} APK artifact(s) in workspace",
                    output = apks.joinToString("\n") { "${it.name} (${WorkspaceManager.formatBytes(it.length())})" },
                )
            }
            LocalAgentTool.READ_BUILD_LOGS -> {
                val logs = workspace.logsDir.listFiles()?.sortedByDescending { it.lastModified() }?.take(3).orEmpty()
                ToolCallResult(
                    tool = request.tool,
                    ok = true,
                    summary = "${logs.size} recent log/report file(s)",
                    output = logs.joinToString("\n") { it.name },
                )
            }
            LocalAgentTool.CHECK_DEPENDENCIES -> {
                val insp = inspector.inspect(projectRoot)
                ToolCallResult(
                    tool = request.tool,
                    ok = true,
                    summary = "${insp.dependencies.size} dependencies, ${insp.dependencyGraph.size} edges",
                    output = insp.dependencies.take(25).joinToString("\n"),
                )
            }
        }
    }

    private suspend fun runFileTool(
        projectRoot: File,
        type: AgentFileOpType,
        request: ToolCallRequest,
        onFileEvent: (FileChangeEvent) -> Unit,
    ): ToolCallResult {
        val op = AgentFileOperation(
            id = "tool_${System.currentTimeMillis()}",
            type = type,
            relativePath = request.relativePath,
            targetPath = request.targetPath,
            searchText = request.searchText.ifBlank { request.query },
            content = request.content,
            reason = "Tool registry dispatch: ${request.tool.id}",
        )
        val res = patchEngine.execute(projectRoot, op, onFileEvent)
        return ToolCallResult(
            tool = request.tool,
            ok = res.succeeded,
            summary = res.executionResult,
            output = res.content.take(500),
            blockedReason = if (res.validationResult.startsWith("BLOCKED")) res.validationResult else null,
        )
    }
}
