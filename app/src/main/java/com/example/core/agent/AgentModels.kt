package com.example.core.agent

enum class AgentControlMode(val label: String, val subtitle: String) {
    MANUAL("Manual", "Approve every file operation"),
    ASSISTED("Assisted", "Auto-run safe edits, confirm risky ones"),
    AUTONOMOUS("Autonomous", "Implement, test & repair with safety gates"),
}

enum class AgentFileOpType(val label: String) {
    CREATE_FILE("CREATE_FILE"),
    CREATE_DIRECTORY("CREATE_DIRECTORY"),
    READ_FILE("READ_FILE"),
    UPDATE_FILE("UPDATE_FILE"),
    APPEND_FILE("APPEND_FILE"),
    DELETE_FILE("DELETE_FILE"),
    RENAME_FILE("RENAME_FILE"),
    MOVE_FILE("MOVE_FILE"),
    COPY_FILE("COPY_FILE"),
    SEARCH_FILES("SEARCH_FILES"),
    REPLACE_TEXT("REPLACE_TEXT"),
    APPLY_PATCH("APPLY_PATCH"),
    RESTORE_VERSION("RESTORE_VERSION"),
    COMPARE_FILES("COMPARE_FILES"),
}

enum class ExpectedFileState {
    ANY,
    EXISTS,
    ABSENT,
    HASH_MATCH,
}

enum class PhaseStatus(val badge: String) {
    PENDING("PENDING"),
    WAITING("WAITING"),
    RUNNING("RUNNING"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    SKIPPED("SKIPPED"),
    NOT_RUN("NOT RUN"),
    ROLLED_BACK("ROLLED BACK"),
    CANCELLED("CANCELLED"),
}

enum class DiffLineType { CONTEXT, ADDED, REMOVED, HEADER }

data class DiffLine(
    val type: DiffLineType,
    val oldLineNum: Int?,
    val newLineNum: Int?,
    val text: String,
)

data class FileDiff(
    val relativePath: String,
    val addedCount: Int,
    val removedCount: Int,
    val lines: List<DiffLine>,
)

data class FileVersionEntry(
    val versionId: String,
    val relativePath: String,
    val backupPath: String,
    val sha256: String,
    val sizeBytes: Long,
    val timestamp: Long,
    val reason: String,
)

data class AgentFileOperation(
    val id: String,
    val type: AgentFileOpType,
    val relativePath: String,
    val targetPath: String = "",
    val expectedState: ExpectedFileState = ExpectedFileState.ANY,
    val expectedHash: String = "",
    val searchText: String = "",
    val content: String = "",
    val reason: String = "",
    val requiresConfirmation: Boolean = false,
    val confirmationReason: String = "",
    val validationResult: String = "PENDING",
    val executionResult: String = "PENDING",
    val backupPath: String? = null,
    val diffPreview: FileDiff? = null,
    val succeeded: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)

data class AgentPhase(
    val id: String,
    val title: String,
    val status: PhaseStatus = PhaseStatus.PENDING,
    val detail: String = "",
    val durationMs: Long = 0L,
)

data class AgentTaskReport(
    val taskId: String,
    val prompt: String,
    val projectName: String,
    val mode: AgentControlMode,
    val startedAt: Long,
    val finishedAt: Long,
    val finalStatus: PhaseStatus,
    val filesInspected: List<String>,
    val filesCreated: List<String>,
    val filesModified: List<String>,
    val filesDeleted: List<String>,
    val buildStatusLabel: String,
    val testStatusLabel: String,
    val remainingErrors: List<String>,
    val repairsPerformed: List<String>,
    val backupLocations: List<String>,
    val commandsExecuted: List<AgentCommandResult>,
    val summary: String,
)

data class AgentCommandResult(
    val command: String,
    val exitCode: Int?,
    val outputPreview: String,
    val durationMs: Long,
    val allowed: Boolean,
    val executed: Boolean,
)

data class PendingApprovalRequest(
    val id: String,
    val title: String,
    val reason: String,
    val isCommand: Boolean = false,
    val command: String = "",
    val operation: AgentFileOperation? = null,
    val diff: FileDiff? = null,
)

data class AgentActivityState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val taskId: String = "",
    val taskPrompt: String = "",
    val currentPhaseTitle: String = "Idle",
    val currentFile: String = "",
    val mode: AgentControlMode = AgentControlMode.ASSISTED,
    val startedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val phases: List<AgentPhase> = emptyList(),
    val filesRead: List<String> = emptyList(),
    val filesCreated: List<String> = emptyList(),
    val filesModified: List<String> = emptyList(),
    val filesDeleted: List<String> = emptyList(),
    val operations: List<AgentFileOperation> = emptyList(),
    val buildStatusLabel: String = "NOT RUN",
    val testStatusLabel: String = "NOT RUN",
    val currentErrors: List<String> = emptyList(),
    val repairAttempts: Int = 0,
    val maxRepairAttempts: Int = 5,
    val logs: List<String> = emptyList(),
    val pendingApproval: PendingApprovalRequest? = null,
    val lastReport: AgentTaskReport? = null,
)

data class ContinuousTestEvent(
    val relativePath: String,
    val timestamp: Long,
    val errorCount: Int,
    val warningCount: Int,
    val affectedFiles: List<String>,
    val topIssues: List<String>,
    val statusLabel: String,
)

data class ProjectSnapshotSummary(
    val projectName: String,
    val packageName: String,
    val totalFiles: Int,
    val sourceFiles: List<String>,
    val layoutFiles: List<String>,
    val gradleFiles: List<String>,
    val hasManifest: Boolean,
    val hasMainActivity: Boolean,
    val mainActivityPath: String?,
    val sourceRootRel: String,
    val dependencyCount: Int,
    val dependencies: List<String>,
    val dependencyMap: Map<String, List<String>>,
    val usesCompose: Boolean,
    val usesJava: Boolean,
    val hasAuthFiles: Boolean,
    val hasNavigation: Boolean,
    val hasDatabase: Boolean,
    val hasNetwork: Boolean,
)

data class FileChangeEvent(
    val absolutePath: String,
    val relativePath: String,
    val changeType: String, // CREATED, MODIFIED, DELETED, RENAMED
    val newContent: String? = null,
    val newDiskModifiedAt: Long = 0L,
    val newDiskHash: String = "",
    val backupPath: String? = null,
    val source: String = "AI_AGENT",
)
