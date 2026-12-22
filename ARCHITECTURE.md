# KODO Architecture

KODO follows a single-module MVVM + Clean Architecture package layout under `app/src/main/java/com/example/`:

- `ui/theme/` — Strict monochrome Light/Dark Material 3 palettes (`Color.kt`, `Theme.kt`, `Type.kt`) with bundled Space Grotesk, Inter, and JetBrains Mono fonts.
- `core/build/` — `AndroidBuildEngine` and `ToolchainReport` (honest JDK/Gradle/SDK detection, real `ProcessBuilder` execution, cancellation, and compiler diagnostic parsing).
- `core/storage/` — `WorkspaceManager` (canonicalized filesystem ops, SAF ZIP import/export, language detection) and `SettingsStore` (DataStore preferences, Strict Offline Mode default ON).
- `core/editor/` — `SyntaxEngine` (syntax highlighting and basic structural diagnostics across Kotlin, Java, C#, XML, JSON, YAML, TOML, C/C++, PHP, JS/TS, Python, SQL, Shell).
- `core/localai/` — `LocalAiRuntime`, `GgufHeaderParser`, `DeviceMemoryMonitor`, and native `llama-cli` bridge.
- `core/agent/` — `LiveCodingAgent`, `SmartFilePatchEngine`, `UnifiedDiffGenerator`, `ProjectAwareFeaturePlanner`, and `LocalToolRegistry` (23 validated workspace tools).
- `core/quality/` — `ProjectInspector`, `StaticAnalysisEngine`, `BuildValidationEngine`, `RepairEngines`, `ApkValidatorAndReports`, and `QualityEngine`.
- `core/notifications/` — `KodoNotificationManager` with Android notification channels (Builds, Agent, Downloads) and Android 13+ permission checks.
- `core/privacy/` — `NetworkPrivacyMonitor` enforcing Strict Offline Mode audit logging.
- `core/database/` — Room v2 (`projects`, `recent_files`, `build_records`, `operation_history`, `quality_reports`, `repair_history`).
- `feature/` — Compose UI screens: Dashboard, Projects, Explorer, Editor, Terminal, AI Assistant / Live Agent, Local AI Hub, Quality QA, XML Designer, Tools (SDK/APK/Git/Logcat/History/Templates), and Settings.
- `viewmodel/` — `CodeForgeViewModel` orchestrating state via `StateFlow` and coroutines.

## Legacy Internal Identifiers

To preserve Android R-class stability, signing configs, and existing user workspaces on upgrade, the Gradle `namespace` (`com.example`), Room database schema, and existing workspace storage directory remain backward compatible while all user-facing branding, icons, themes, notifications, and docs use **KODO**.
