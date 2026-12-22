# KODO

**CODE. CREATE. BUILD.**

KODO is an open-source, local-first, native Android IDE built with **Kotlin**, **Jetpack Compose**, and **Material 3** under a strict minimalist monochrome black-and-white design system (Light `#FFFFFF`/`#000000`, Dark `#080808`/`#FFFFFF`, and Follow Android System).

## License

GNU General Public License v3.0 or later (`GPL-3.0-or-later`). See [LICENSE](LICENSE).

## Core Capabilities

- **Monochrome Design System**: Instant Light / Dark / System switching, matching status & navigation bars, and zero-flash launch themes (`values/themes.xml` and `values-night/themes.xml`).
- **Official KODO Adaptive Icon**: Generated from the official monochrome `K < >` orbital logo with square, round, and Android 13+ monochrome layers.
- **Real Workspace & File Explorer**: Canonical path validation, SAF ZIP import/export (no broad storage permissions), Zip-Slip protection, sorting, clipboard, and backups.
- **Multi-Language Code Editor**: Multi-tab editing, undo/redo, auto-save, soft wrap, adjustable font size, syntax highlighting (Kotlin, Java, C#, Gradle, Groovy, Python, XML, HTML, CSS, JS, TS, PHP, SQL, C/C++, Shell, YAML, TOML, JSON, Properties, Markdown), unified diff review, and external edit conflict protection.
- **Local-First AI & Indexing**: Strict Offline Mode (enabled by default), binary GGUF v1–v3 header parser, device RAM/CPU monitor, project symbol indexer, 23 validated local workspace tools, and an honest native `llama-cli` execution bridge.
- **Live Coding Agent & Quality QA**: Manual/Assisted/Autonomous modes, atomic writes with SHA-256 version history, recursive static inspection, prioritized findings, JSON/HTML/PDF reporting, and bounded rollback-protected self-repair.
- **Developer Tools**: Non-root `/system/bin/sh` terminal (allowlisted), XML UI Designer, ABI-aware SDK Manager, `PackageManager`-based APK Inspector, Git inspector, Logcat viewer, Build History, and Android notification channels (`POST_NOTIFICATIONS` on Android 13+).
- **Bilingual Localization**: Full English and Arabic (`values-ar/strings.xml`) with automatic RTL/LTR layout switching.

## Honest Environment & Toolchain Limitations

- **On-device APK Compilation**: Requires compatible ARM64 `java`, `javac`, `gradle`, `android.jar`, `aapt2`, `d8`, and `apksigner` binaries inside the workspace SDK/JDK directories. When absent, KODO honestly reports `TOOLCHAIN MISSING` / `BLOCKED_TOOLCHAIN` instead of simulating builds or generating fake APKs.
- **Local LLM Inference**: GGUF metadata parsing and RAM checks run natively, while token streaming requires an ARM64 `llama.cpp` `llama-cli` binary placed in the workspace `Models/bin/` directory.
- **UI Instrumentation**: Android emulator/Espresso UI tests are not executed inside headless JVM test environments and are marked `NOT TESTED` until run on a real device or emulator.

## Building & Testing

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

See [ARCHITECTURE.md](ARCHITECTURE.md), [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and [CHANGELOG.md](CHANGELOG.md).
