package com.example.core.quality

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class QualityStatus(val label: String) {
    PASSED("PASSED"),
    FAILED("FAILED"),
    WARNINGS("WARNINGS"),
    NOT_TESTED("NOT RUN"),
    BLOCKED_TOOLCHAIN("TOOLCHAIN MISSING"),
    SKIPPED("SKIPPED"),
    RUNNING("RUNNING"),
    PENDING("PENDING"),
}

enum class IssueSeverity(val label: String, val rank: Int) {
    CRITICAL("CRITICAL", 4),
    ERROR("ERROR", 3),
    WARNING("WARNING", 2),
    INFO("INFO", 1),
}

enum class PriorityTier(val label: String, val rank: Int) {
    CRITICAL("Critical", 4),
    HIGH("High", 3),
    MEDIUM("Medium", 2),
    LOW("Low", 1),
}

enum class FindingKind(val label: String) {
    CONFIRMED_ERROR("Confirmed Error"),
    WARNING("Warning"),
    SUGGESTION("Suggestion"),
    UNVERIFIED_RISK("Unverified Risk"),
}

enum class InspectionMode(val label: String) {
    ANALYZE_ONLY("Mode A: Analyze Only"),
    ANALYZE_AND_REPAIR("Mode B: Analyze & Repair"),
}

enum class IssueCategory(val label: String) {
    KOTLIN("Kotlin"),
    JAVA("Java"),
    XML("XML"),
    GRADLE("Gradle"),
    ANDROID("Android"),
    DEPENDENCY("Dependency"),
    SECURITY("Security (MASVS)"),
    PERFORMANCE("Performance"),
    VISUAL_A11Y("Visual & A11y"),
    DATABASE_API("DB & API"),
    LOGIC_QUALITY("Logic & Duplication"),
}

enum class LifecycleStage(val title: String) {
    USER_REQUEST("User Request"),
    REQUIREMENTS_ANALYSIS("Requirements Analysis"),
    PROJECT_ARCHITECTURE("Project Architecture"),
    SOURCE_GENERATION("Source Code Generation"),
    FILESYSTEM_VALIDATION("Scan & File Coverage"),
    STATIC_ANALYSIS("Analyze & Classify"),
    DEPENDENCY_VALIDATION("Prioritize & Dependencies"),
    COMPILATION("Build Validation"),
    AUTOMATED_TESTING("Automated Testing"),
    ERROR_DETECTION("Error Detection"),
    AI_ERROR_ANALYSIS("Root-Cause Analysis"),
    AUTO_REPAIR("Backup & Safe Repair"),
    REBUILD("Rebuild Verification"),
    RETEST("Regression Retest"),
    APK_VALIDATION("APK Validation"),
    QUALITY_REPORT("Final Quality Report"),
    APK_DELIVERY("Artifact Delivery"),
}

data class StageProgress(
    val stage: LifecycleStage,
    val status: QualityStatus = QualityStatus.PENDING,
    val detail: String = "",
    val durationMs: Long = 0L,
)

data class QualityIssue(
    val id: String,
    val category: IssueCategory,
    val severity: IssueSeverity,
    val ruleId: String,
    val title: String,
    val message: String,
    val filePath: String,
    val relativePath: String,
    val line: Int = 1,
    val column: Int = 1,
    val isRootCause: Boolean = true,
    val autoRepairable: Boolean = false,
    val masvsRef: String? = null,
    val findingKind: FindingKind = if (severity >= IssueSeverity.ERROR) FindingKind.CONFIRMED_ERROR else FindingKind.WARNING,
    val priorityTier: PriorityTier = PriorityTier.MEDIUM,
    val priorityScore: Int = 50,
    val affectedComponents: List<String> = emptyList(),
    val recommendedFix: String = "",
    val rootCauseExplanation: String = "",
)

data class DependencyEdge(
    val source: String,
    val target: String,
    val kind: String,
)

data class ProjectInspectionResult(
    val projectName: String,
    val projectPath: String,
    val totalFiles: Int,
    val totalDirectories: Int,
    val kotlinFiles: Int,
    val javaFiles: Int,
    val xmlFiles: Int,
    val gradleFiles: Int,
    val assetFiles: Int,
    val databaseApiFiles: Int = 0,
    val nativeLibs: List<String>,
    val inaccessibleFiles: List<String> = emptyList(),
    val unsupportedFiles: List<String> = emptyList(),
    val packageName: String,
    val minSdk: String,
    val targetSdk: String,
    val compileSdk: String,
    val permissions: List<String>,
    val exportedComponents: List<String>,
    val hasProguardRules: Boolean,
    val hasGradleWrapper: Boolean,
    val dependencies: List<String>,
    val dependencyGraph: List<DependencyEdge>,
    val missingReferences: List<String>,
    val duplicateResources: List<String>,
    val unusedResources: List<String>,
    val issues: List<QualityIssue>,
    val durationMs: Long,
)

data class TestCategoryResult(
    val category: String,
    val status: QualityStatus,
    val passed: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
    val notRun: Int = 0,
    val durationMs: Long = 0L,
    val environmentNote: String = "",
)

data class BuildValidationResult(
    val task: String,
    val status: QualityStatus,
    val exitCode: Int?,
    val durationMs: Long,
    val warningsCount: Int,
    val errorsCount: Int,
    val logLines: List<String>,
    val artifactPath: String? = null,
    val lintRan: Boolean = false,
    val lintIssues: List<QualityIssue> = emptyList(),
)

data class PatchProposal(
    val id: String,
    val issueId: String,
    val filePath: String,
    val relativePath: String,
    val originalContent: String,
    val patchedContent: String,
    val unifiedDiff: String,
    val rootCause: String,
    val rationale: String,
    val isValidated: Boolean,
    val validationMessage: String,
    val conflictDetected: Boolean = false,
    val backupPath: String? = null,
    val status: String = "PROPOSED", // PROPOSED, APPLIED, REJECTED, UNDONE, ROLLED_BACK
)

data class RepairIterationLog(
    val iteration: Int,
    val issuesBefore: Int,
    val issuesAfter: Int,
    val patchesProposed: Int,
    val patchesApplied: Int,
    val rolledBackCount: Int = 0,
    val status: String,
    val summary: String,
)

data class ApkValidationResult(
    val apkPath: String?,
    val status: QualityStatus,
    val isGenuineApk: Boolean = false,
    val zipValid: Boolean = false,
    val hasManifest: Boolean = false,
    val hasDexOrResources: Boolean = false,
    val packageName: String = "—",
    val versionName: String = "—",
    val versionCode: Long = 0L,
    val minSdk: Int = 0,
    val targetSdk: Int = 0,
    val permissions: List<String> = emptyList(),
    val componentsCount: Int = 0,
    val nativeAbis: List<String> = emptyList(),
    val fileSizeBytes: Long = 0L,
    val sha256: String = "—",
    val isSigned: Boolean = false,
    val signingInfo: String = "—",
    val notes: String = "",
)

data class ReleaseGatePolicy(
    val profileName: String,
    val requireCompilation: Boolean = true,
    val requireTests: Boolean = profileName == "RELEASE",
    val requireApkIntegrity: Boolean = true,
    val requireValidSignature: Boolean = profileName == "RELEASE",
    val blockOnCriticalSecurity: Boolean = profileName == "RELEASE",
    val maxAllowedWarnings: Int = if (profileName == "RELEASE") 25 else 200,
)

data class GateCheckItem(
    val rule: String,
    val passed: Boolean,
    val status: QualityStatus,
    val detail: String,
)

data class ReleaseGateEvaluation(
    val policy: ReleaseGatePolicy,
    val overallPassed: Boolean,
    val checks: List<GateCheckItem>,
    val overrideReason: String? = null,
)

data class QualityReport(
    val reportId: String,
    val projectId: String,
    val projectName: String,
    val projectVersion: String,
    val buildId: String,
    val createdAt: Long,
    val mode: InspectionMode = InspectionMode.ANALYZE_ONLY,
    val toolchainSummary: String,
    val overallStatus: QualityStatus,
    val compilationStatus: QualityStatus,
    val lintStatus: QualityStatus,
    val securityStatus: QualityStatus,
    val performanceStatus: QualityStatus,
    val visualStatus: QualityStatus,
    val deviceInstallStatus: QualityStatus,
    val inspection: ProjectInspectionResult?,
    val testResults: List<TestCategoryResult>,
    val issues: List<QualityIssue>,
    val repairLogs: List<RepairIterationLog>,
    val modifiedFiles: List<String>,
    val rolledBackFiles: List<String> = emptyList(),
    val executionLogs: List<String> = emptyList(),
    val unverifiedAreas: List<String> = emptyList(),
    val apkValidation: ApkValidationResult,
    val gateEvaluation: ReleaseGateEvaluation?,
    val stages: List<StageProgress>,
)

object ErrorPrioritizer {
    /**
     * Scores and orders issues transparently by severity, failure likelihood, security risk,
     * root-cause impact, and count of dependent files from the project dependency graph.
     */
    fun prioritize(
        issues: List<QualityIssue>,
        dependencyGraph: List<DependencyEdge>,
    ): List<QualityIssue> {
        val dependentsByFile = dependencyGraph
            .groupBy { it.target }
            .mapValues { it.value.map { e -> e.source }.distinct() }

        return issues.map { issue ->
            val affected = dependentsByFile.entries
                .filter { (target, _) ->
                    target.contains(issue.relativePath.substringAfterLast('/').substringBeforeLast('.'))
                }
                .flatMap { it.value }
                .distinct()
                .take(8)

            var score = when (issue.severity) {
                IssueSeverity.CRITICAL -> 85
                IssueSeverity.ERROR -> 65
                IssueSeverity.WARNING -> 35
                IssueSeverity.INFO -> 15
            }
            if (issue.category == IssueCategory.SECURITY) score += 15
            if (issue.category == IssueCategory.GRADLE || issue.category == IssueCategory.ANDROID) score += 8
            if (issue.category == IssueCategory.DATABASE_API) score += 6
            if (issue.isRootCause) score += 8
            score += (affected.size * 3).coerceAtMost(12)
            score = score.coerceIn(1, 100)

            val tier = when {
                score >= 85 || issue.severity == IssueSeverity.CRITICAL -> PriorityTier.CRITICAL
                score >= 65 || issue.severity == IssueSeverity.ERROR -> PriorityTier.HIGH
                score >= 35 -> PriorityTier.MEDIUM
                else -> PriorityTier.LOW
            }

            val kind = when {
                issue.ruleId.startsWith("XML_MALFORMED") ||
                    issue.ruleId.startsWith("SYNTAX_") ||
                    issue.ruleId == "MANIFEST_EXPORTED_MISSING" ||
                    issue.ruleId == "DUPLICATE_STRING_RES" -> FindingKind.CONFIRMED_ERROR
                issue.ruleId.startsWith("MISSING_RESOURCE_REF") ||
                    issue.ruleId.startsWith("DEP_") ||
                    issue.ruleId.startsWith("SEC_WEBVIEW") -> FindingKind.UNVERIFIED_RISK
                issue.severity == IssueSeverity.INFO -> FindingKind.SUGGESTION
                else -> FindingKind.WARNING
            }

            issue.copy(
                priorityScore = score,
                priorityTier = tier,
                findingKind = kind,
                affectedComponents = affected.ifEmpty { listOf(issue.relativePath) },
                recommendedFix = issue.recommendedFix.ifBlank { defaultFixAdvice(issue) },
                rootCauseExplanation = issue.rootCauseExplanation.ifBlank { issue.message },
            )
        }.sortedWith(
            compareByDescending<QualityIssue> { it.priorityScore }
                .thenByDescending { it.isRootCause }
                .thenBy { it.relativePath }
                .thenBy { it.line }
        )
    }

    private fun defaultFixAdvice(issue: QualityIssue): String = when (issue.ruleId) {
        "MANIFEST_EXPORTED_MISSING" -> "Add explicit android:exported=\"true\" or \"false\" to the component declaration."
        "SYNTAX_UNBALANCED_BRACE" -> "Balance curly braces '{' and '}' before compiling."
        "SYNTAX_UNBALANCED_PAREN" -> "Close unmatched '(' parenthesis."
        "XML_MALFORMED" -> "Fix unclosed tags, attribute quotes, or entity escaping in XML."
        "XML_MISSING_LAYOUT_DIM" -> "Declare android:layout_width and android:layout_height on every view."
        "XML_RTL_START_END" -> "Replace Left/Right attributes with Start/End for RTL languages."
        "A11Y_MISSING_CONTENT_DESC" -> "Provide a descriptive android:contentDescription or @null for decorative icons."
        "SEC_CLEARTEXT_TRAFFIC" -> "Set android:usesCleartextTraffic=\"false\" and use HTTPS."
        "DB_SQL_CONCAT" -> "Replace string concatenation with parameterized SQL queries (? placeholders)."
        "KT_RUN_BLOCKING" -> "Avoid runBlocking on UI threads; use suspend functions or viewModelScope.launch."
        "NET_NO_TIMEOUT" -> "Configure explicit connectTimeout and readTimeout on OkHttpClient.Builder."
        else -> "Inspect ${issue.relativePath}:${issue.line} and apply the minimal safe fix preserving behavior."
    }
}

@Entity(tableName = "quality_reports")
data class QualityReportEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val projectName: String,
    val buildId: String,
    val overallStatus: String,
    val compilationStatus: String,
    val securityStatus: String,
    val apkStatus: String,
    val criticalCount: Int,
    val errorCount: Int,
    val warningCount: Int,
    val repairsApplied: Int,
    val apkSha256: String,
    val reportJsonPath: String?,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "repair_history")
data class RepairHistoryEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val relativePath: String,
    val rootCause: String,
    val backupPath: String?,
    val unifiedDiff: String,
    val status: String, // APPLIED, REJECTED, UNDONE, ROLLED_BACK
    val timestamp: Long = System.currentTimeMillis(),
)
