# Changelog

All notable changes to KODO are documented here.

## [1.0.0] — KODO Rebrand & Monochrome Edition

### Added
- Official **KODO** brand identity (`CODE. CREATE. BUILD.`), adaptive monochrome launcher icons (foreground, white background, transparent monochrome layer, square and round PNGs across `mdpi`–`xxxhdpi`), and dark/light launch themes (`values-night/themes.xml`).
- Strict monochrome Material 3 Light (`#FFFFFF`/`#000000`/`#F2F2F2`) and Dark (`#080808`/`#FFFFFF`/`#151515`/`#191919`) color schemes plus `KODO Mono Dark` and `KODO Mono Light` syntax themes.
- `KodoNotificationManager` with dedicated Android notification channels (Builds & Tests, Agent & Tasks, Downloads & Models), in-app history, and Android 13+ `POST_NOTIFICATIONS` permission handling.
- Restored `AndroidBuildEngine` with honest toolchain detection (`java`, `javac`, `gradle`, `android.jar`, `aapt2`, `d8`, `apksigner`), cancellation, and compiler diagnostic parsing.
- Dashboard project grid/list toggle and sort chips (`Recent`, `Name A–Z`, `Files`).
- C# (`cs`), TOML (`toml`), and enhanced YAML highlighting and language detection.

### Changed
- Rebranded app metadata, Gradle root project name, English/Arabic (`values-ar`) strings, UI copy, default project package prefix (`com.kodo.*`), and documentation to **KODO**.
- Enforced strict monochrome contrast handling in shared `StatusPill` and UI chrome components.

### Removed
- Legacy CodeForge raster icon and hero banner drawables.
