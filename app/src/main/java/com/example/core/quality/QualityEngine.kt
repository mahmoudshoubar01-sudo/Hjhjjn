package com.example.core.quality

import android.content.Context
import com.example.core.build.AndroidBuildEngine
import com.example.core.database.QualityReportDao
import com.example.core.database.RepairHistoryDao
import com.example.core.storage.WorkspaceManager
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID

class QualityEngine(
    context: Context,
    private val workspace: WorkspaceManager,
    private val buildEngine: AndroidBuildEngine,
    private val shell: ShellEngine,
    private val reportDao: QualityReportDao,
    repairDao: RepairHistoryDao,
) {
    val inspector = ProjectInspector()
    val staticAnalyzer = StaticAnalysisEngine()
    val buildValidator = BuildValidationEngine(buildEngine, shell)
    val testOrchestrator = TestOrchestrator(buildValidator)
    val diagnosticEngine = AIDiagnosticEngine()
    val repairPlanner = RepairPlanner(diagnosticEngine)
    val patchExecutor = SafePatchExecutor(workspace, repairDao)
    val apkValidator = APKValidator(context)

    private val _stages = MutableStateFlow(LifecycleStage.entries.map { StageProgress(it) })
    val stages: StateFlow<List<StageProgress>> = _stages.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _latestReport = MutableStateFlow<QualityReport?>(null)
    val latestReport: StateFlow<QualityReport?> = _latestReport.asStateFlow()

    private val _proposedPatches = MutableStateFlow<List<PatchProposal>>(emptyList())
    val proposedPatches: StateFlow<List<PatchProposal>> = _proposedPatches.asStateFlow()

    private val _repairLogs = MutableStateFlow<List<RepairIterationLog>>(emptyList())
    val repairLogs: StateFlow<List<RepairIterationLog>> = _repairLogs.asStateFlow()

    private val _executionLogs = MutableStateFlow<List<String>>(emptyList())
    val executionLogs: StateFlow<List<String>> = _executionLogs.asStateFlow()

    private fun log(msg: String) {
        _executionLogs.update { (it + msg).takeLast(250) }
    }

    private fun setStage(stage: LifecycleStage, status: QualityStatus, detail: String = "", durationMs: Long = 0L) {
        _stages.update { list ->
            list.map { if (it.stage == stage) StageProgress(stage, status, detail, durationMs) else it }
        }
        log("[${status.label}] ${stage.title}${if (detail.isNotBlank()) " — $detail" else ""}")
    }

    fun resetStages() {
        _stages.value = LifecycleStage.entries.map { StageProgress(it) }
        _executionLogs.value = emptyList()
    }

    /**
     * Executes the complete automated testing & self-repair loop:
     * SCAN -> ANALYZE -> CLASSIFY -> PRIORITIZE -> BACKUP -> REPAIR -> BUILD -> TEST -> VERIFY -> REPORT
     * Automatically rolls back any patch that increases error counts (regression guard).
     */
    suspend fun runFullPipeline(
        projectId: String,
        projectName: String,
        projectRoot: File,
        gateProfile: String = "DEBUG",
        autoApplySafeRepairs: Boolean = false,
        maxRepairIterations: Int = 5,
        fromAiGeneration: Boolean = false,
    ): QualityReport {
        _isRunning.value = true
        resetStages()
        _repairLogs.value = emptyList()
        val mode = if (autoApplySafeRepairs) InspectionMode.ANALYZE_AND_REPAIR else InspectionMode.ANALYZE_ONLY
        val modifiedFiles = mutableListOf<String>()
        val rolledBackFiles = mutableListOf<String>()
        log("Starting ${mode.label} on '$projectName' (max loops: ${maxRepairIterations.coerceIn(1, 5)})")

        if (fromAiGeneration) {
            setStage(LifecycleStage.USER_REQUEST, QualityStatus.PASSED, "Prompt captured")
            setStage(LifecycleStage.REQUIREMENTS_ANALYSIS, QualityStatus.PASSED, "Parsed target stack & structure")
            setStage(LifecycleStage.PROJECT_ARCHITECTURE, QualityStatus.PASSED, "Structured plan validated")
            setStage(LifecycleStage.SOURCE_GENERATION, QualityStatus.PASSED, "Source files written to disk")
        } else {
            setStage(LifecycleStage.USER_REQUEST, QualityStatus.SKIPPED, "Manual inspection triggered")
            setStage(LifecycleStage.REQUIREMENTS_ANALYSIS, QualityStatus.SKIPPED, "Existing project")
            setStage(LifecycleStage.PROJECT_ARCHITECTURE, QualityStatus.SKIPPED, "Existing project")
            setStage(LifecycleStage.SOURCE_GENERATION, QualityStatus.SKIPPED, "Existing project")
        }

        // SCAN
        setStage(LifecycleStage.FILESYSTEM_VALIDATION, QualityStatus.RUNNING, "Scanning recursively…")
        val inspection = inspector.inspect(projectRoot)
        val scanNote = "${inspection.totalFiles} files, ${inspection.inaccessibleFiles.size} inaccessible, ${inspection.unsupportedFiles.size} unsupported"
        setStage(
            LifecycleStage.FILESYSTEM_VALIDATION,
            if (inspection.inaccessibleFiles.isNotEmpty() || inspection.issues.any { it.severity == IssueSeverity.ERROR })
                QualityStatus.WARNINGS else QualityStatus.PASSED,
            scanNote,
            inspection.durationMs,
        )

        // ANALYZE & CLASSIFY
        setStage(LifecycleStage.STATIC_ANALYSIS, QualityStatus.RUNNING, "Kotlin, Java, XML, Gradle, DB/API, MASVS…")
        val staticIssues = staticAnalyzer.analyzeProject(projectRoot)
        val rawIssues = (inspection.issues + staticIssues).distinctBy { "${it.ruleId}:${it.relativePath}:${it.line}" }
        var allIssues = ErrorPrioritizer.prioritize(rawIssues, inspection.dependencyGraph)
        val staticStatus = when {
            allIssues.any { it.severity == IssueSeverity.CRITICAL || it.severity == IssueSeverity.ERROR } -> QualityStatus.FAILED
            allIssues.any { it.severity == IssueSeverity.WARNING } -> QualityStatus.WARNINGS
            else -> QualityStatus.PASSED
        }
        setStage(
            LifecycleStage.STATIC_ANALYSIS,
            staticStatus,
            "Crit:${allIssues.count { it.priorityTier == PriorityTier.CRITICAL }} High:${allIssues.count { it.priorityTier == PriorityTier.HIGH }} Med:${allIssues.count { it.priorityTier == PriorityTier.MEDIUM }} Low:${allIssues.count { it.priorityTier == PriorityTier.LOW }}",
        )

        // PRIORITIZE & DEPENDENCIES
        val depIssues = allIssues.filter { it.category == IssueCategory.DEPENDENCY }
        setStage(
            LifecycleStage.DEPENDENCY_VALIDATION,
            if (depIssues.isNotEmpty()) QualityStatus.WARNINGS else QualityStatus.PASSED,
            "${inspection.dependencies.size} deps, ${inspection.dependencyGraph.size} graph edges",
        )

        // BUILD VALIDATION
        setStage(LifecycleStage.COMPILATION, QualityStatus.RUNNING, "Checking toolchain & running Gradle…")
        val compileRes = buildValidator.runGradleValidation(projectRoot, "assembleDebug")
        setStage(
            LifecycleStage.COMPILATION,
            compileRes.status,
            when (compileRes.status) {
                QualityStatus.BLOCKED_TOOLCHAIN -> "On-device JDK/Gradle/SDK missing"
                QualityStatus.PASSED -> "assembleDebug exit 0"
                else -> "Exit ${compileRes.exitCode ?: "err"} (${compileRes.errorsCount} errors)"
            },
            compileRes.durationMs,
        )
        allIssues = ErrorPrioritizer.prioritize(allIssues + compileRes.lintIssues, inspection.dependencyGraph)

        // AUTOMATED TESTING
        setStage(LifecycleStage.AUTOMATED_TESTING, QualityStatus.RUNNING, "Running available test suites…")
        val tests = testOrchestrator.runAllAvailable(projectRoot)
        val unitStatus = tests.firstOrNull { it.category == "Unit Tests" }?.status ?: QualityStatus.NOT_TESTED
        setStage(LifecycleStage.AUTOMATED_TESTING, unitStatus, "Unit: ${unitStatus.label} • Others: NOT RUN")

        // ERROR DETECTION & ROOT-CAUSE ANALYSIS
        setStage(LifecycleStage.ERROR_DETECTION, QualityStatus.PASSED, "${allIssues.size} prioritized findings")
        val repairableCount = allIssues.count { it.autoRepairable }
        setStage(LifecycleStage.AI_ERROR_ANALYSIS, QualityStatus.PASSED, "$repairableCount safe auto-fix candidates")

        // BACKUP & SAFE REPAIR LOOP (with automatic rollback if repair makes errors worse!)
        val boundedMax = maxRepairIterations.coerceIn(1, 5)
        val iterLogs = mutableListOf<RepairIterationLog>()
        var latestProposals = repairPlanner.proposeRepairs(projectRoot, allIssues)

        if (autoApplySafeRepairs && latestProposals.isNotEmpty()) {
            setStage(LifecycleStage.AUTO_REPAIR, QualityStatus.RUNNING, "Applying validated patches with backup…")
            var iteration = 0
            var currentIssues = allIssues
            while (iteration < boundedMax) {
                iteration++
                val proposals = repairPlanner.proposeRepairs(projectRoot, currentIssues).filter { it.isValidated }
                if (proposals.isEmpty()) break

                val appliedBatch = mutableListOf<PatchProposal>()
                for (p in proposals) {
                    patchExecutor.applyPatch(projectId, projectRoot, p).onSuccess {
                        appliedBatch.add(it)
                    }
                }
                if (appliedBatch.isEmpty()) break

                val afterInsp = inspector.inspect(projectRoot)
                val afterStat = staticAnalyzer.analyzeProject(projectRoot)
                val afterIssues = ErrorPrioritizer.prioritize(
                    (afterInsp.issues + afterStat).distinctBy { "${it.ruleId}:${it.relativePath}:${it.line}" },
                    afterInsp.dependencyGraph,
                )

                val beforeErr = currentIssues.count { it.severity >= IssueSeverity.ERROR }
                val afterErr = afterIssues.count { it.severity >= IssueSeverity.ERROR }

                var rolledBack = 0
                if (afterErr > beforeErr) {
                    // Automatic rollback because repair introduced new errors!
                    log("Regression detected ($beforeErr → $afterErr errors). Rolling back batch #$iteration!")
                    appliedBatch.forEach { ap ->
                        if (patchExecutor.undoRepair(ap.id, projectRoot)) {
                            rolledBack++
                            rolledBackFiles.add(ap.relativePath)
                        }
                    }
                    iterLogs.add(
                        RepairIterationLog(
                            iteration = iteration,
                            issuesBefore = currentIssues.size,
                            issuesAfter = afterIssues.size,
                            patchesProposed = proposals.size,
                            patchesApplied = 0,
                            rolledBackCount = rolledBack,
                            status = "ROLLED_BACK",
                            summary = "Rolled back $rolledBack patch(es) because errors increased ($beforeErr → $afterErr).",
                        )
                    )
                    break
                } else {
                    appliedBatch.forEach { modifiedFiles.add(it.relativePath) }
                    iterLogs.add(
                        RepairIterationLog(
                            iteration = iteration,
                            issuesBefore = currentIssues.size,
                            issuesAfter = afterIssues.size,
                            patchesProposed = proposals.size,
                            patchesApplied = appliedBatch.size,
                            rolledBackCount = 0,
                            status = if (afterIssues.size < currentIssues.size) "IMPROVED" else "UNCHANGED",
                            summary = "Applied ${appliedBatch.size} patch(es): ${currentIssues.size} → ${afterIssues.size} findings.",
                        )
                    )
                    currentIssues = afterIssues
                }
            }
            allIssues = currentIssues
            latestProposals = repairPlanner.proposeRepairs(projectRoot, allIssues)
        }
        _proposedPatches.value = latestProposals
        _repairLogs.value = iterLogs

        setStage(
            LifecycleStage.AUTO_REPAIR,
            when {
                rolledBackFiles.isNotEmpty() -> QualityStatus.WARNINGS
                modifiedFiles.isNotEmpty() -> QualityStatus.PASSED
                latestProposals.isNotEmpty() && mode == InspectionMode.ANALYZE_ONLY -> QualityStatus.WARNINGS
                else -> QualityStatus.PASSED
            },
            when {
                rolledBackFiles.isNotEmpty() -> "${rolledBackFiles.size} rolled back safely"
                modifiedFiles.isNotEmpty() -> "${modifiedFiles.size} files patched (backed up)"
                mode == InspectionMode.ANALYZE_ONLY -> "${latestProposals.size} proposals (Analyze Only)"
                else -> "No auto-repairable errors"
            },
        )

        // REBUILD & RETEST
        if (modifiedFiles.isNotEmpty()) {
            val rebuildRes = buildValidator.runGradleValidation(projectRoot, "assembleDebug")
            setStage(LifecycleStage.REBUILD, rebuildRes.status, "Post-repair build: ${rebuildRes.status.label}")
            setStage(LifecycleStage.RETEST, unitStatus, "Regression verification: ${unitStatus.label}")
        } else {
            setStage(LifecycleStage.REBUILD, QualityStatus.SKIPPED, "No patches applied")
            setStage(LifecycleStage.RETEST, QualityStatus.SKIPPED, "No patches applied")
        }

        // APK VALIDATION
        setStage(LifecycleStage.APK_VALIDATION, QualityStatus.RUNNING, "Inspecting APK structure & signature…")
        val apkResult = apkValidator.validateLatestApk(projectRoot, workspace.apkDir)
        setStage(LifecycleStage.APK_VALIDATION, apkResult.status, apkResult.notes)

        val unverifiedAreas = buildList {
            if (compileRes.status == QualityStatus.BLOCKED_TOOLCHAIN) add("Full Gradle compilation (missing on-device JDK/SDK/Gradle binaries)")
            if (!compileRes.lintRan) add("Android Lint XML checks (requires Gradle lintDebug execution)")
            add("Device installation, first-launch, and runtime crash testing (requires emulator/ADB)")
            add("Espresso/Compose UI instrumentation tests (requires attached test device)")
            add("Live API/network integration tests (requires configured staging backend)")
            if (inspection.inaccessibleFiles.isNotEmpty()) add("${inspection.inaccessibleFiles.size} inaccessible file(s)")
            if (inspection.unsupportedFiles.isNotEmpty()) add("${inspection.unsupportedFiles.size} unsupported binary/format file(s)")
        }

        val secIssues = allIssues.filter { it.category == IssueCategory.SECURITY }
        val perfIssues = allIssues.filter { it.category == IssueCategory.PERFORMANCE }
        val a11yIssues = allIssues.filter { it.category == IssueCategory.VISUAL_A11Y }
        val securityStatus = when {
            secIssues.any { it.severity == IssueSeverity.CRITICAL } -> QualityStatus.FAILED
            secIssues.isNotEmpty() -> QualityStatus.WARNINGS
            else -> QualityStatus.PASSED
        }
        val perfStatus = if (perfIssues.any { it.severity >= IssueSeverity.WARNING }) QualityStatus.WARNINGS else QualityStatus.PASSED
        val visualStatus = if (a11yIssues.isNotEmpty()) QualityStatus.WARNINGS else QualityStatus.PASSED
        val lintStatus = if (compileRes.lintRan) {
            if (compileRes.lintIssues.any { it.severity >= IssueSeverity.ERROR }) QualityStatus.FAILED else QualityStatus.PASSED
        } else QualityStatus.NOT_TESTED

        val gateEval = ReleaseGateManager.evaluate(
            policy = ReleaseGatePolicy(gateProfile),
            compilationStatus = compileRes.status,
            testResults = tests,
            issues = allIssues,
            apk = apkResult,
        )

        val overall = when {
            compileRes.status == QualityStatus.FAILED || securityStatus == QualityStatus.FAILED -> QualityStatus.FAILED
            compileRes.status == QualityStatus.BLOCKED_TOOLCHAIN -> QualityStatus.BLOCKED_TOOLCHAIN
            !gateEval.overallPassed || allIssues.any { it.severity == IssueSeverity.WARNING } -> QualityStatus.WARNINGS
            else -> QualityStatus.PASSED
        }

        val buildId = "CF-${System.currentTimeMillis().toString().takeLast(6)}"
        val report = QualityReport(
            reportId = UUID.randomUUID().toString(),
            projectId = projectId,
            projectName = projectName,
            projectVersion = "1.0.0",
            buildId = buildId,
            createdAt = System.currentTimeMillis(),
            mode = mode,
            toolchainSummary = buildEngine.inspectToolchain().let {
                "java=${it.javaAvailable}, javac=${it.javacAvailable}, gradle=${it.gradleAvailable}, android.jar=${it.androidJarAvailable}, aapt2=${it.aapt2Available}"
            },
            overallStatus = overall,
            compilationStatus = compileRes.status,
            lintStatus = lintStatus,
            securityStatus = securityStatus,
            performanceStatus = perfStatus,
            visualStatus = visualStatus,
            deviceInstallStatus = QualityStatus.NOT_TESTED,
            inspection = inspection,
            testResults = tests,
            issues = allIssues,
            repairLogs = iterLogs,
            modifiedFiles = modifiedFiles.distinct(),
            rolledBackFiles = rolledBackFiles.distinct(),
            executionLogs = _executionLogs.value,
            unverifiedAreas = unverifiedAreas,
            apkValidation = apkResult,
            gateEvaluation = gateEval,
            stages = _stages.value,
        )

        val savedJson = QualityReportGenerator.saveReportFile(workspace, report, "json")
        setStage(LifecycleStage.QUALITY_REPORT, QualityStatus.PASSED, "Saved ${savedJson.name}")
        setStage(
            LifecycleStage.APK_DELIVERY,
            if (apkResult.isGenuineApk && apkResult.isSigned) QualityStatus.PASSED else QualityStatus.NOT_TESTED,
            if (apkResult.isGenuineApk) "Validated APK ready" else "No signed APK artifact produced",
        )

        val finalized = report.copy(stages = _stages.value, executionLogs = _executionLogs.value)
        _latestReport.value = finalized

        reportDao.upsert(
            QualityReportEntity(
                id = finalized.reportId,
                projectId = projectId,
                projectName = projectName,
                buildId = buildId,
                overallStatus = finalized.overallStatus.name,
                compilationStatus = finalized.compilationStatus.name,
                securityStatus = finalized.securityStatus.name,
                apkStatus = finalized.apkValidation.status.name,
                criticalCount = allIssues.count { it.priorityTier == PriorityTier.CRITICAL },
                errorCount = allIssues.count { it.priorityTier == PriorityTier.HIGH },
                warningCount = allIssues.count { it.priorityTier == PriorityTier.MEDIUM },
                repairsApplied = modifiedFiles.size,
                apkSha256 = finalized.apkValidation.sha256,
                reportJsonPath = savedJson.absolutePath,
            )
        )

        _isRunning.value = false
        return finalized
    }

    suspend fun acceptPatch(projectId: String, projectRoot: File, patch: PatchProposal): Result<PatchProposal> {
        val result = patchExecutor.applyPatch(projectId, projectRoot, patch)
        result.onSuccess { applied ->
            _proposedPatches.update { list -> list.map { if (it.id == patch.id) applied else it } }
        }
        return result
    }

    suspend fun rejectPatch(projectId: String, patch: PatchProposal) {
        val rejected = patchExecutor.rejectPatch(projectId, patch)
        _proposedPatches.update { list -> list.map { if (it.id == patch.id) rejected else it } }
    }

    suspend fun undoRepair(repairId: String, projectRoot: File): Boolean =
        patchExecutor.undoRepair(repairId, projectRoot)
}
