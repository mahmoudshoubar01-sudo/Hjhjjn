package com.example.core.agent

import com.example.core.ai.AiProviderClient
import com.example.core.database.OperationHistoryDao
import com.example.core.model.OperationHistoryEntity
import com.example.core.quality.BuildValidationEngine
import com.example.core.quality.IssueSeverity
import com.example.core.quality.ProjectInspector
import com.example.core.quality.QualityStatus
import com.example.core.quality.RepairPlanner
import com.example.core.quality.SafePatchExecutor
import com.example.core.quality.StaticAnalysisEngine
import com.example.core.quality.TestOrchestrator
import com.example.core.quality.AIDiagnosticEngine
import com.example.core.storage.WorkspaceManager
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Autonomous Live AI Coding Agent for CodeForge IDE.
 * Executes real filesystem edits, project inspection, static/build/test verification,
 * allowlisted terminal commands, and bounded self-repair (up to 5 attempts) with rollback.
 */
class LiveCodingAgent(
    private val workspace: WorkspaceManager,
    private val shell: ShellEngine,
    private val buildValidator: BuildValidationEngine,
    private val historyDao: OperationHistoryDao,
    private val aiClient: AiProviderClient,
    val patchEngine: SmartFilePatchEngine,
    private val repairExecutor: SafePatchExecutor,
) {
    private val inspector = ProjectInspector()
    private val staticAnalyzer = StaticAnalysisEngine()
    private val testOrchestrator = TestOrchestrator(buildValidator)
    private val repairPlanner = RepairPlanner(AIDiagnosticEngine())

    private val _state = MutableStateFlow(AgentActivityState())
    val state: StateFlow<AgentActivityState> = _state.asStateFlow()

    private val _continuousTestEvents = MutableStateFlow<List<ContinuousTestEvent>>(emptyList())
    val continuousTestEvents: StateFlow<List<ContinuousTestEvent>> = _continuousTestEvents.asStateFlow()

    @Volatile private var pauseGate: CompletableDeferred<Unit>? = null
    @Volatile private var approvalDeferred: CompletableDeferred<Boolean>? = null
    private var currentJob: Job? = null

    fun setMode(mode: AgentControlMode) {
        _state.update { it.copy(mode = mode) }
    }

    fun pause() {
        if (!_state.value.isRunning || _state.value.isPaused) return
        pauseGate = CompletableDeferred()
        _state.update { it.copy(isPaused = true, logs = it.logs + "Agent paused by user.") }
    }

    fun resume() {
        val gate = pauseGate
        pauseGate = null
        _state.update { it.copy(isPaused = false, logs = it.logs + "Agent resumed.") }
        gate?.complete(Unit)
    }

    fun cancel() {
        shell.cancelActiveProcess()
        approvalDeferred?.complete(false)
        approvalDeferred = null
        pauseGate?.complete(Unit)
        pauseGate = null
        currentJob?.cancel()
        _state.update {
            it.copy(
                isRunning = false,
                isPaused = false,
                pendingApproval = null,
                currentPhaseTitle = "Cancelled",
                logs = it.logs + "Agent task cancelled by user.",
            )
        }
    }

    fun respondToApproval(approved: Boolean) {
        val def = approvalDeferred
        approvalDeferred = null
        _state.update { it.copy(pendingApproval = null) }
        def?.complete(approved)
    }

    private suspend fun awaitIfPaused() {
        pauseGate?.await()
    }

    private suspend fun requestApproval(req: PendingApprovalRequest): Boolean {
        val def = CompletableDeferred<Boolean>()
        approvalDeferred = def
        _state.update {
            it.copy(
                pendingApproval = req,
                logs = (it.logs + "Waiting for approval: ${req.title}").takeLast(300),
            )
        }
        return def.await()
    }

    private fun log(message: String) {
        val elapsed = if (_state.value.startedAtMs > 0L) {
            (System.currentTimeMillis() - _state.value.startedAtMs)
        } else 0L
        _state.update {
            it.copy(
                elapsedMs = elapsed,
                logs = (it.logs + message).takeLast(300),
            )
        }
    }

    private fun setPhase(id: String, status: PhaseStatus, detail: String = "", durationMs: Long = 0L) {
        _state.update { st ->
            val updatedPhases = st.phases.map {
                if (it.id == id) it.copy(status = status, detail = detail, durationMs = durationMs) else it
            }
            val title = if (status == PhaseStatus.RUNNING) {
                updatedPhases.firstOrNull { it.id == id }?.title ?: st.currentPhaseTitle
            } else st.currentPhaseTitle
            st.copy(
                phases = updatedPhases,
                currentPhaseTitle = title,
                elapsedMs = if (st.startedAtMs > 0L) System.currentTimeMillis() - st.startedAtMs else 0L,
            )
        }
    }

    suspend fun runTask(
        projectId: String,
        projectName: String,
        projectRoot: File,
        prompt: String,
        mode: AgentControlMode,
        maxRepairAttempts: Int = 5,
        remoteProvider: String = "local_planner",
        remoteApiKey: String? = null,
        remoteModel: String = "gemini-2.5-flash",
        remoteBaseUrl: String = "https://api.openai.com/v1",
        allowExternalSend: Boolean = false,
        onFileEvent: (FileChangeEvent) -> Unit = {},
    ): AgentTaskReport = withContext(Dispatchers.IO) {
        val taskId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val boundedMaxRepairs = maxRepairAttempts.coerceIn(1, 5)

        val initialPhases = listOf(
            AgentPhase("inspect", "Project inspection"),
            AgentPhase("arch", "Architecture & dependency analysis"),
            AgentPhase("plan", "Implementation planning"),
            AgentPhase("apply", "Applying direct file edits"),
            AgentPhase("analyze", "Static error & security analysis"),
            AgentPhase("build", "Real build validation"),
            AgentPhase("test", "Automated test execution"),
            AgentPhase("repair", "Self-repair verification loop"),
            AgentPhase("report", "Final task verification"),
        )

        _state.value = AgentActivityState(
            isRunning = true,
            taskId = taskId,
            taskPrompt = prompt,
            currentPhaseTitle = "Project inspection",
            mode = mode,
            startedAtMs = startedAt,
            phases = initialPhases,
            maxRepairAttempts = boundedMaxRepairs,
            logs = listOf("TASK: $prompt", "Mode: ${mode.label} • Project: $projectName"),
        )

        val filesRead = mutableListOf<String>()
        val filesCreated = mutableListOf<String>()
        val filesModified = mutableListOf<String>()
        val filesDeleted = mutableListOf<String>()
        val backupLocations = mutableListOf<String>()
        val repairsPerformed = mutableListOf<String>()
        val executedOps = mutableListOf<AgentFileOperation>()
        val commandsRun = mutableListOf<AgentCommandResult>()
        val historyRecords = mutableListOf<OperationHistoryEntity>()

        try {
            // Phase 1: Project inspection
            setPhase("inspect", PhaseStatus.RUNNING)
            val t0 = System.currentTimeMillis()
            val snapshot = ProjectAwareFeaturePlanner.snapshotProject(projectRoot, projectName)
            setPhase(
                "inspect",
                PhaseStatus.COMPLETED,
                "${snapshot.totalFiles} files, ${snapshot.sourceFiles.size} sources",
                System.currentTimeMillis() - t0,
            )
            log("[COMPLETED] Inspected ${snapshot.totalFiles} files in '$projectName'")
            awaitIfPaused()

            // Phase 2: Architecture & dependency analysis
            setPhase("arch", PhaseStatus.RUNNING)
            val archDetail = "pkg=${snapshot.packageName}, compose=${snapshot.usesCompose}, deps=${snapshot.dependencyCount}"
            setPhase("arch", PhaseStatus.COMPLETED, archDetail)
            log("[COMPLETED] Architecture: $archDetail")
            awaitIfPaused()

            // Phase 3: Implementation planning
            setPhase("plan", PhaseStatus.RUNNING)
            val planPair: Pair<String, List<AgentFileOperation>> = if (
                remoteProvider != "local_planner" &&
                !remoteApiKey.isNullOrBlank() &&
                allowExternalSend
            ) {
                log("Requesting structured file plan from $remoteProvider…")
                val sys = """
                    You are CodeForge IDE's autonomous Android coding agent.
                    Return ONLY a JSON object:
                    {"summary":"...","operations":[{"type":"READ_FILE|CREATE_DIRECTORY|CREATE_FILE|UPDATE_FILE|APPEND_FILE|REPLACE_TEXT|DELETE_FILE","relative_path":"...","search_text":"","content":"full code","reason":"..."}]}
                    Use targeted edits matching the existing package ${snapshot.packageName} and source root ${snapshot.sourceRootRel}.
                """.trimIndent()
                val ctx = "Project: $projectName\nPackage: ${snapshot.packageName}\nFiles:\n${snapshot.sourceFiles.take(40).joinToString("\n")}\n\nRequest: $prompt"
                val remoteRes = aiClient.sendPrompt(remoteProvider, remoteApiKey, remoteModel, remoteBaseUrl, sys, ctx)
                val parsed = remoteRes.getOrNull()?.let { ProjectAwareFeaturePlanner.tryParseRemotePlan(it) }
                if (parsed != null) {
                    log("Remote AI returned ${parsed.second.size} structured file operations.")
                    parsed
                } else {
                    log("Remote AI response unavailable or invalid JSON (${remoteRes.exceptionOrNull()?.message ?: "parse error"}); using local project-aware planner.")
                    ProjectAwareFeaturePlanner.buildLocalPlan(prompt, projectRoot, snapshot)
                }
            } else {
                ProjectAwareFeaturePlanner.buildLocalPlan(prompt, projectRoot, snapshot)
            }
            val (planSummary, rawOps) = planPair
            setPhase("plan", PhaseStatus.COMPLETED, "${rawOps.size} targeted operation(s)")
            log("[COMPLETED] Plan: $planSummary")
            awaitIfPaused()

            // Phase 4: Apply direct file edits with risk & mode gates
            setPhase("apply", PhaseStatus.RUNNING, "0/${rawOps.size}")
            var appliedCount = 0
            for (rawOp in rawOps) {
                awaitIfPaused()
                val assessed = patchEngine.assessRisk(projectRoot, rawOp)
                _state.update { it.copy(currentFile = assessed.relativePath) }

                val needsPrompt = when (mode) {
                    AgentControlMode.MANUAL -> assessed.type != AgentFileOpType.READ_FILE
                    AgentControlMode.ASSISTED -> assessed.requiresConfirmation || assessed.type == AgentFileOpType.DELETE_FILE
                    AgentControlMode.AUTONOMOUS -> assessed.requiresConfirmation || assessed.type == AgentFileOpType.DELETE_FILE
                }

                if (needsPrompt) {
                    val approved = requestApproval(
                        PendingApprovalRequest(
                            id = assessed.id,
                            title = "${assessed.type.label}: ${assessed.relativePath}",
                            reason = assessed.confirmationReason.ifBlank { assessed.reason.ifBlank { "Approval required in ${mode.label} mode." } },
                            operation = assessed,
                            diff = assessed.diffPreview,
                        )
                    )
                    if (!approved) {
                        val skipped = assessed.copy(executionResult = "SKIPPED by user", succeeded = false)
                        executedOps.add(skipped)
                        _state.update { it.copy(operations = executedOps.toList()) }
                        log("[SKIPPED] User declined ${assessed.type.label} ${assessed.relativePath}")
                        continue
                    }
                }

                log("[RUNNING] ${assessed.type.label} ${assessed.relativePath}")
                val res = patchEngine.execute(projectRoot, assessed, onFileEvent)
                executedOps.add(res)
                if (res.succeeded) {
                    appliedCount++
                    res.backupPath?.let { backupLocations.add(it) }
                    when (res.type) {
                        AgentFileOpType.READ_FILE, AgentFileOpType.SEARCH_FILES, AgentFileOpType.COMPARE_FILES -> filesRead.add(res.relativePath)
                        AgentFileOpType.CREATE_FILE, AgentFileOpType.COPY_FILE -> filesCreated.add(res.relativePath)
                        AgentFileOpType.UPDATE_FILE, AgentFileOpType.APPEND_FILE, AgentFileOpType.REPLACE_TEXT, AgentFileOpType.APPLY_PATCH, AgentFileOpType.RESTORE_VERSION -> filesModified.add(res.relativePath)
                        AgentFileOpType.DELETE_FILE -> filesDeleted.add(res.relativePath)
                        else -> Unit
                    }
                    if (res.type != AgentFileOpType.READ_FILE && res.type != AgentFileOpType.SEARCH_FILES) {
                        historyRecords.add(
                            OperationHistoryEntity(
                                batchId = taskId,
                                projectId = projectId,
                                operationType = res.type.label,
                                relativePath = res.relativePath,
                                backupPath = res.backupPath,
                                status = "DONE",
                                details = res.executionResult,
                            )
                        )
                    }
                    log("[COMPLETED] ${res.executionResult}")
                } else {
                    log("[FAILED] ${res.relativePath}: ${res.validationResult} / ${res.executionResult}")
                }
                _state.update {
                    it.copy(
                        operations = executedOps.toList(),
                        filesRead = filesRead.distinct(),
                        filesCreated = filesCreated.distinct(),
                        filesModified = filesModified.distinct(),
                        filesDeleted = filesDeleted.distinct(),
                    )
                }
                setPhase("apply", PhaseStatus.RUNNING, "$appliedCount/${rawOps.size}")
            }
            setPhase("apply", PhaseStatus.COMPLETED, "$appliedCount/${rawOps.size} succeeded")

            // Phase 5: Static error & security analysis
            setPhase("analyze", PhaseStatus.RUNNING)
            var currentInsp = inspector.inspect(projectRoot)
            var currentIssues = (currentInsp.issues + staticAnalyzer.analyzeProject(projectRoot))
                .distinctBy { "${it.ruleId}:${it.relativePath}:${it.line}" }
            val initialErrCount = currentIssues.count { it.severity >= IssueSeverity.ERROR }
            _state.update {
                it.copy(currentErrors = currentIssues.filter { i -> i.severity >= IssueSeverity.ERROR }.map { i -> "${i.relativePath}:${i.line} ${i.message}" })
            }
            setPhase(
                "analyze",
                if (initialErrCount == 0) PhaseStatus.COMPLETED else PhaseStatus.WAITING,
                "${currentIssues.size} finding(s), $initialErrCount error(s)",
            )
            log("[${if (initialErrCount == 0) "COMPLETED" else "WARNINGS"}] Analysis: ${currentIssues.size} findings ($initialErrCount errors)")
            awaitIfPaused()

            // Phase 6: Real build validation via BuildValidationEngine (honest toolchain check)
            setPhase("build", PhaseStatus.RUNNING, "Checking Gradle / JDK / Android SDK…")
            val compileRes = buildValidator.runGradleValidation(projectRoot, "assembleDebug")
            val buildPhaseStatus = when (compileRes.status) {
                QualityStatus.PASSED -> PhaseStatus.COMPLETED
                QualityStatus.BLOCKED_TOOLCHAIN -> PhaseStatus.NOT_RUN
                QualityStatus.FAILED -> PhaseStatus.FAILED
                else -> PhaseStatus.NOT_RUN
            }
            val buildLabel = when (compileRes.status) {
                QualityStatus.PASSED -> "PASSED"
                QualityStatus.BLOCKED_TOOLCHAIN -> "NOT RUN (TOOLCHAIN MISSING)"
                QualityStatus.FAILED -> "FAILED (exit ${compileRes.exitCode ?: "?"})"
                else -> compileRes.status.label
            }
            commandsRun.add(
                AgentCommandResult(
                    command = "./gradlew assembleDebug",
                    exitCode = compileRes.exitCode,
                    outputPreview = compileRes.logLines.joinToString("\n").take(300),
                    durationMs = compileRes.durationMs,
                    allowed = true,
                    executed = compileRes.status != QualityStatus.BLOCKED_TOOLCHAIN,
                )
            )
            _state.update { it.copy(buildStatusLabel = buildLabel) }
            setPhase("build", buildPhaseStatus, buildLabel, compileRes.durationMs)
            log("[${buildPhaseStatus.badge}] Build: $buildLabel")
            awaitIfPaused()

            // Phase 7: Automated tests
            setPhase("test", PhaseStatus.RUNNING)
            val testResults = testOrchestrator.runAllAvailable(projectRoot)
            val unitRes = testResults.firstOrNull { it.category == "Unit Tests" }
            val testLabel = unitRes?.let { "${it.status.label} (P:${it.passed} F:${it.failed})" } ?: "NOT RUN"
            val testPhaseStatus = when (unitRes?.status) {
                QualityStatus.PASSED -> PhaseStatus.COMPLETED
                QualityStatus.FAILED -> PhaseStatus.FAILED
                else -> PhaseStatus.NOT_RUN
            }
            _state.update { it.copy(testStatusLabel = testLabel) }
            setPhase("test", testPhaseStatus, testLabel)
            log("[${testPhaseStatus.badge}] Tests: $testLabel")
            awaitIfPaused()

            // Phase 8: Self-repair loop (up to 5 attempts, with regression rollback!)
            val canAutoRepair = mode == AgentControlMode.AUTONOMOUS
            val initialProposals = repairPlanner.proposeRepairs(projectRoot, currentIssues).filter { it.isValidated }
            if (canAutoRepair && initialProposals.isNotEmpty()) {
                setPhase("repair", PhaseStatus.RUNNING, "Attempt 1/$boundedMaxRepairs")
                var attempt = 0
                while (attempt < boundedMaxRepairs) {
                    awaitIfPaused()
                    attempt++
                    val proposals = repairPlanner.proposeRepairs(projectRoot, currentIssues).filter { it.isValidated }
                    if (proposals.isEmpty()) break
                    _state.update { it.copy(repairAttempts = attempt) }
                    log("[RUNNING] Self-repair attempt $attempt/$boundedMaxRepairs (${proposals.size} patch(es))")

                    val appliedBatch = mutableListOf<String>()
                    val appliedIds = mutableListOf<String>()
                    for (p in proposals) {
                        repairExecutor.applyPatch(projectId, projectRoot, p).onSuccess { ap ->
                            appliedBatch.add(ap.relativePath)
                            appliedIds.add(ap.id)
                            ap.backupPath?.let { backupLocations.add(it) }
                        }
                    }
                    if (appliedBatch.isEmpty()) break

                    val afterInsp = inspector.inspect(projectRoot)
                    val afterIssues = (afterInsp.issues + staticAnalyzer.analyzeProject(projectRoot))
                        .distinctBy { "${it.ruleId}:${it.relativePath}:${it.line}" }
                    val beforeErr = currentIssues.count { it.severity >= IssueSeverity.ERROR }
                    val afterErr = afterIssues.count { it.severity >= IssueSeverity.ERROR }

                    if (afterErr > beforeErr) {
                        log("[ROLLED BACK] Attempt $attempt increased errors ($beforeErr → $afterErr). Restoring backups!")
                        appliedIds.forEach { repairExecutor.undoRepair(it, projectRoot) }
                        repairsPerformed.add("Attempt $attempt rolled back (regression $beforeErr → $afterErr)")
                        break
                    } else {
                        filesModified.addAll(appliedBatch)
                        repairsPerformed.add("Attempt $attempt applied ${appliedBatch.size} fix(es): ${currentIssues.size} → ${afterIssues.size} findings")
                        currentIssues = afterIssues
                        currentInsp = afterInsp
                        log("[COMPLETED] Repair attempt $attempt: ${afterIssues.size} remaining findings")
                    }
                }
                setPhase("repair", PhaseStatus.COMPLETED, "${repairsPerformed.size} repair iteration(s)")
            } else {
                val skipReason = if (!canAutoRepair && initialProposals.isNotEmpty()) {
                    "${initialProposals.size} repair(s) ready — switch to Autonomous or review in Quality QA"
                } else {
                    "No auto-repairable errors detected"
                }
                setPhase("repair", PhaseStatus.SKIPPED, skipReason)
            }

            if (historyRecords.isNotEmpty()) {
                historyDao.insertAll(historyRecords)
            }

            // Phase 9: Final verification & report
            val remainingErrors = currentIssues
                .filter { it.severity >= IssueSeverity.ERROR }
                .map { "${it.relativePath}:${it.line} — ${it.message}" }
            val finalStatus = when {
                compileRes.status == QualityStatus.FAILED -> PhaseStatus.FAILED
                remainingErrors.isNotEmpty() -> PhaseStatus.FAILED
                compileRes.status == QualityStatus.BLOCKED_TOOLCHAIN -> PhaseStatus.COMPLETED
                else -> PhaseStatus.COMPLETED
            }
            setPhase("report", finalStatus, "${filesCreated.size} created, ${filesModified.size} modified, ${remainingErrors.size} err")
            _state.update { it.copy(currentErrors = remainingErrors) }

            val finishedAt = System.currentTimeMillis()
            val report = AgentTaskReport(
                taskId = taskId,
                prompt = prompt,
                projectName = projectName,
                mode = mode,
                startedAt = startedAt,
                finishedAt = finishedAt,
                finalStatus = finalStatus,
                filesInspected = filesRead.distinct(),
                filesCreated = filesCreated.distinct(),
                filesModified = filesModified.distinct(),
                filesDeleted = filesDeleted.distinct(),
                buildStatusLabel = buildLabel,
                testStatusLabel = testLabel,
                remainingErrors = remainingErrors,
                repairsPerformed = repairsPerformed,
                backupLocations = backupLocations.distinct(),
                commandsExecuted = commandsRun,
                summary = planSummary,
            )
            _state.update {
                it.copy(
                    isRunning = false,
                    isPaused = false,
                    currentFile = "",
                    currentPhaseTitle = "Finished",
                    elapsedMs = finishedAt - startedAt,
                    lastReport = report,
                    logs = (it.logs + "[${finalStatus.badge}] Task finished: ${filesCreated.size} created, ${filesModified.size} modified, Build=$buildLabel, Tests=$testLabel").takeLast(300),
                )
            }
            report
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (historyRecords.isNotEmpty()) historyDao.insertAll(historyRecords)
            val cancelledReport = AgentTaskReport(
                taskId = taskId,
                prompt = prompt,
                projectName = projectName,
                mode = mode,
                startedAt = startedAt,
                finishedAt = System.currentTimeMillis(),
                finalStatus = PhaseStatus.CANCELLED,
                filesInspected = filesRead.distinct(),
                filesCreated = filesCreated.distinct(),
                filesModified = filesModified.distinct(),
                filesDeleted = filesDeleted.distinct(),
                buildStatusLabel = "CANCELLED",
                testStatusLabel = "NOT RUN",
                remainingErrors = listOf("Cancelled by user"),
                repairsPerformed = repairsPerformed,
                backupLocations = backupLocations.distinct(),
                commandsExecuted = commandsRun,
                summary = "Task cancelled before completion.",
            )
            _state.update {
                it.copy(isRunning = false, isPaused = false, pendingApproval = null, lastReport = cancelledReport)
            }
            cancelledReport
        } catch (e: Exception) {
            log("[FAILED] Agent error: ${e.message}")
            val failReport = AgentTaskReport(
                taskId = taskId,
                prompt = prompt,
                projectName = projectName,
                mode = mode,
                startedAt = startedAt,
                finishedAt = System.currentTimeMillis(),
                finalStatus = PhaseStatus.FAILED,
                filesInspected = filesRead.distinct(),
                filesCreated = filesCreated.distinct(),
                filesModified = filesModified.distinct(),
                filesDeleted = filesDeleted.distinct(),
                buildStatusLabel = "FAILED",
                testStatusLabel = "NOT RUN",
                remainingErrors = listOf(e.message ?: "Unexpected agent failure"),
                repairsPerformed = repairsPerformed,
                backupLocations = backupLocations.distinct(),
                commandsExecuted = commandsRun,
                summary = "Task failed: ${e.message}",
            )
            _state.update {
                it.copy(isRunning = false, isPaused = false, pendingApproval = null, lastReport = failReport)
            }
            failReport
        }
    }

    /**
     * Executes a single allowlisted command inside the authorized project directory.
     */
    suspend fun runAllowlistedCommand(projectRoot: File, command: String): AgentCommandResult {
        val started = System.currentTimeMillis()
        when (val check = AgentCommandAllowlist.evaluate(command)) {
            is AgentCommandAllowlist.CheckResult.Block -> {
                return AgentCommandResult(command, 126, check.reason, 0L, allowed = false, executed = false)
            }
            is AgentCommandAllowlist.CheckResult.RequireApproval -> {
                val approved = requestApproval(
                    PendingApprovalRequest(
                        id = "cmd_${UUID.randomUUID().toString().take(6)}",
                        title = "Approve Terminal Command",
                        reason = check.reason,
                        isCommand = true,
                        command = command,
                    )
                )
                if (!approved) {
                    return AgentCommandResult(command, null, "Command rejected by user.", 0L, allowed = false, executed = false)
                }
            }
            AgentCommandAllowlist.CheckResult.AllowAuto -> Unit
        }

        val lines = mutableListOf<String>()
        var exitCode: Int? = null
        shell.executeCommand(command, projectRoot).collect { ev ->
            lines.add(ev.text)
            if (ev.exitCode != null) exitCode = ev.exitCode
        }
        return AgentCommandResult(
            command = command,
            exitCode = exitCode,
            outputPreview = lines.takeLast(12).joinToString("\n"),
            durationMs = System.currentTimeMillis() - started,
            allowed = true,
            executed = true,
        )
    }

    /**
     * Fast debounced check for Continuous Testing Mode. Never triggers a full rebuild per keystroke.
     */
    suspend fun runContinuousCheckForFile(projectRoot: File, file: File): ContinuousTestEvent =
        withContext(Dispatchers.IO) {
            val rel = patchEngine.relativePath(projectRoot, file)
            val allIssues = staticAnalyzer.analyzeProject(projectRoot)
            val fileIssues = allIssues.filter { it.relativePath == rel }
            val errCount = fileIssues.count { it.severity >= IssueSeverity.ERROR }
            val warnCount = fileIssues.count { it.severity == IssueSeverity.WARNING }
            val event = ContinuousTestEvent(
                relativePath = rel,
                timestamp = System.currentTimeMillis(),
                errorCount = errCount,
                warningCount = warnCount,
                affectedFiles = listOf(rel),
                topIssues = fileIssues.take(3).map { "L${it.line}: ${it.message}" },
                statusLabel = when {
                    errCount > 0 -> "$errCount error(s)"
                    warnCount > 0 -> "$warnCount warning(s)"
                    else -> "Clean"
                },
            )
            _continuousTestEvents.update { (listOf(event) + it).take(20) }
            event
        }

    suspend fun undoLastTask(projectRoot: File): String = withContext(Dispatchers.IO) {
        val batchId = historyDao.latestBatchId() ?: return@withContext "No agent operations to undo."
        val records = historyDao.getByBatch(batchId)
        var restored = 0
        var removed = 0
        records.forEach { rec ->
            val target = runCatching {
                com.example.core.security.WorkspacePathValidator.resolveSafe(projectRoot, rec.relativePath)
            }.getOrNull() ?: return@forEach
            if (rec.backupPath != null) {
                if (workspace.restoreBackup(rec.backupPath, target.absolutePath)) restored++
            } else if (rec.operationType in setOf("CREATE_FILE", "WRITE_FILE")) {
                if (target.exists() && target.delete()) removed++
            }
        }
        historyDao.deleteBatch(batchId)
        "Undid agent task: $restored restored from backup, $removed created file(s) removed."
    }

    fun attachJob(job: Job) {
        currentJob = job
    }
}
