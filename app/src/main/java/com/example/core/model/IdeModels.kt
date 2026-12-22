package com.example.core.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MainDestination(val route: String) {
    HOME("home"),
    PROJECTS("projects"),
    EDITOR("editor"),
    TERMINAL("terminal"),
    AI("ai"),
    SETTINGS("settings"),
}

enum class ToolScreen {
    NONE,
    EXPLORER,
    DESIGNER,
    SDK_MANAGER,
    APK_MANAGER,
    GIT_MANAGER,
    LOGCAT,
    BUILD_HISTORY,
    TEMPLATES,
    QUALITY,
    LOCAL_AI,
}

enum class BuildStatus(val label: String) {
    NEVER("Not Built"),
    BUILDING("Building"),
    SUCCESS("Success"),
    FAILED("Failed"),
    BLOCKED_TOOLCHAIN("Toolchain Missing"),
    CANCELLED("Cancelled"),
}

enum class ProjectLanguage(val label: String, val extension: String) {
    KOTLIN("Kotlin", "kt"),
    JAVA("Java", "java"),
    PHP("PHP", "php"),
    WEB("HTML/JS", "html"),
    CPP("C/C++", "cpp"),
    GRADLE("Gradle", "kts"),
}

enum class TemplateType(
    val id: String,
    val title: String,
    val subtitle: String,
    val language: ProjectLanguage,
    val category: String,
) {
    ANDROID_COMPOSE(
        id = "android_compose",
        title = "Android Compose",
        subtitle = "Material 3, Kotlin, Gradle KTS, MainActivity",
        language = ProjectLanguage.KOTLIN,
        category = "Android",
    ),
    ANDROID_JAVA_XML(
        id = "android_java_xml",
        title = "Android Java & XML",
        subtitle = "AppCompat Activity, XML layouts, Gradle",
        language = ProjectLanguage.JAVA,
        category = "Android",
    ),
    KOTLIN_CONSOLE(
        id = "kotlin_console",
        title = "Kotlin CLI / Library",
        subtitle = "Pure Kotlin project with Main.kt and tests",
        language = ProjectLanguage.KOTLIN,
        category = "JVM",
    ),
    PHP_ECOMMERCE(
        id = "php_ecommerce",
        title = "PHP E-Commerce Store",
        subtitle = "Full MyStore MVC layout, CSS, JS, SQL schema",
        language = ProjectLanguage.PHP,
        category = "Web",
    ),
    WEB_STARTER(
        id = "web_starter",
        title = "Modern Web App",
        subtitle = "Responsive HTML5, CSS3, vanilla JavaScript",
        language = ProjectLanguage.WEB,
        category = "Web",
    ),
    EMPTY_GRADLE(
        id = "empty_gradle",
        title = "Empty Workspace",
        subtitle = "Clean root directory ready for custom layout",
        language = ProjectLanguage.GRADLE,
        category = "General",
    ),
}

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val packageName: String,
    val language: String,
    val templateId: String,
    val path: String,
    val lastModified: Long = System.currentTimeMillis(),
    val buildStatus: String = BuildStatus.NEVER.name,
    val fileCount: Int = 0,
    val isPinned: Boolean = false,
)

@Entity(tableName = "recent_files")
data class RecentFileEntity(
    @PrimaryKey val path: String,
    val projectId: String,
    val projectName: String,
    val fileName: String,
    val language: String,
    val lastOpened: Long = System.currentTimeMillis(),
)

@Entity(tableName = "build_records")
data class BuildRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val projectName: String,
    val taskName: String,
    val status: String,
    val durationMs: Long,
    val artifactPath: String? = null,
    val logSummary: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "operation_history")
data class OperationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: String,
    val projectId: String,
    val operationType: String,
    val relativePath: String,
    val backupPath: String?,
    val status: String,
    val details: String,
    val timestamp: Long = System.currentTimeMillis(),
)

data class FileNode(
    val name: String,
    val path: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val depth: Int = 0,
    val extension: String = "",
    val childCount: Int = 0,
)

enum class FileSortOrder(val label: String) {
    NAME_ASC("Name A–Z"),
    NAME_DESC("Name Z–A"),
    MODIFIED_DESC("Newest"),
    SIZE_DESC("Largest"),
    TYPE("Type"),
}

data class EditorTab(
    val path: String,
    val name: String,
    val language: String,
    val content: String,
    val savedContent: String,
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val isModified: Boolean = false,
    val undoStack: List<String> = emptyList(),
    val redoStack: List<String> = emptyList(),
    val diskModifiedAt: Long = 0L,
    val diskHash: String = "",
    val aiModifiedBanner: Boolean = false,
    val hasExternalConflict: Boolean = false,
    val externalDiskContent: String? = null,
    val lastBackupPath: String? = null,
)

enum class DiagnosticSeverity { ERROR, WARNING, INFO }

data class BuildDiagnostic(
    val filePath: String,
    val fileName: String,
    val line: Int,
    val column: Int,
    val severity: DiagnosticSeverity,
    val message: String,
)

data class TerminalLine(
    val id: Long,
    val text: String,
    val isError: Boolean = false,
    val isCommand: Boolean = false,
    val isSuccess: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)

data class TerminalSession(
    val id: String,
    val title: String,
    val workingDir: String,
    val lines: List<TerminalLine> = emptyList(),
    val history: List<String> = emptyList(),
    val isRunning: Boolean = false,
    val lastExitCode: Int? = null,
)

enum class AiOperationType {
    CREATE_PROJECT,
    CREATE_DIR,
    CREATE_FILE,
    WRITE_FILE,
    APPEND_FILE,
    READ_FILE,
    UPDATE_FILE,
    DELETE_FILE,
    RENAME_FILE,
    COPY_FILE,
    MOVE_FILE,
    REPLACE_TEXT,
    APPLY_PATCH,
    LIST_FILES,
    SEARCH_FILES,
    SEARCH_CONTENT,
    EXECUTE_BUILD,
    INSTALL_DEPENDENCY,
    EXPORT_PROJECT,
}

data class AiOperation(
    val operationId: String,
    val operationType: AiOperationType,
    val relativePath: String,
    val content: String = "",
    val targetPath: String = "",
    val searchText: String = "",
    val dependencies: List<String> = emptyList(),
    val executionOrder: Int = 0,
    val overwritePolicy: String = "BACKUP_AND_OVERWRITE",
    val expectedResult: String = "",
    val hasConflict: Boolean = false,
    val isDestructive: Boolean = false,
)

data class AiExecutionPlan(
    val planId: String,
    val projectName: String,
    val summary: String,
    val sourceLabel: String,
    val operations: List<AiOperation>,
    val dirCount: Int,
    val fileCount: Int,
    val overwriteCount: Int,
    val conflictCount: Int,
    val estimatedBytes: Long,
)

data class AiOperationLog(
    val operationId: String,
    val message: String,
    val status: String, // PENDING, RUNNING, DONE, SKIPPED, FAILED
)

data class AiMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val provider: String = "",
    val plan: AiExecutionPlan? = null,
)

data class SdkComponent(
    val id: String,
    val name: String,
    val category: String,
    val version: String,
    val sizeLabel: String,
    val relativeDir: String,
    val downloadUrl: String?,
    val expectedSha256: String? = null,
    val licenseName: String,
    val licenseAccepted: Boolean = false,
    val isInstalled: Boolean = false,
    val installedSizeBytes: Long = 0L,
    val downloadProgress: Float? = null,
    val statusNote: String = "",
)

data class ApkArtifact(
    val name: String,
    val path: String,
    val appName: String,
    val packageId: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val sizeBytes: Long,
    val lastModified: Long,
    val sha256: String,
    val isSigned: Boolean,
    val signingInfo: String,
    val isAab: Boolean = false,
)

data class KeystoreProfile(
    val id: String,
    val alias: String,
    val filePath: String,
    val organization: String,
    val createdAt: Long,
    val validityYears: Int,
)

data class GitRepoStatus(
    val isRepo: Boolean,
    val currentBranch: String = "",
    val branches: List<String> = emptyList(),
    val remoteUrl: String = "",
    val commits: List<GitCommit> = emptyList(),
    val gitBinaryAvailable: Boolean = false,
    val rawStatus: String = "",
)

data class GitCommit(
    val hash: String,
    val author: String,
    val message: String,
    val timestamp: String,
)

data class LogcatEntry(
    val id: Long,
    val timestamp: String,
    val pid: String,
    val level: String,
    val tag: String,
    val message: String,
    val isCrash: Boolean = false,
)

data class StorageBreakdown(
    val totalDeviceBytes: Long,
    val freeDeviceBytes: Long,
    val projectsBytes: Long,
    val sdkBytes: Long,
    val jdkBytes: Long,
    val buildsBytes: Long,
    val apkBytes: Long,
    val backupsBytes: Long,
    val cacheBytes: Long,
    val workspacePath: String,
)

data class XmlWidgetNode(
    val id: String,
    val tag: String,
    val text: String = "",
    val width: String = "match_parent",
    val height: String = "wrap_content",
    val paddingDp: Int = 12,
    val marginDp: Int = 6,
    val textSizeSp: Int = 15,
    val textColorHex: String = "#E6EDF3",
    val bgColorHex: String = "",
    val orientation: String = "vertical",
    val children: List<XmlWidgetNode> = emptyList(),
)

data class AppSettings(
    val themeMode: String = "dark",
    val editorThemeId: String = "obsidian_forge",
    val editorFontSizeSp: Int = 13,
    val autoSave: Boolean = true,
    val wordWrap: Boolean = false,
    val languageCode: String = "en",
    val aiProvider: String = "local_planner", // local_planner, gemini_rest, openai_compatible
    val aiModel: String = "gemini-2.5-flash",
    val aiBaseUrl: String = "https://api.openai.com/v1",
    val aiConsentExternalSend: Boolean = false,
    val hasGeminiKey: Boolean = false,
    val hasOpenAiKey: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val continuousTestingEnabled: Boolean = false,
    val agentControlMode: String = "ASSISTED",
    val offlineModeEnabled: Boolean = true,
)
