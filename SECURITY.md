# Security Policy

- **Workspace Isolation**: All file operations must pass `WorkspacePathValidator.resolveSafe(...)` to prevent path traversal (`..`) and symlink escapes.
- **ZIP Extraction**: Archives imported via SAF or SDK Manager enforce Zip-Slip canonical containment checks, entry count limits, and max uncompressed size checks.
- **Secret Storage**: Optional AI API keys are encrypted locally using Android Keystore AES-256-GCM (`SecureCredentialStore`) and are never logged or written to plaintext files.
- **Command Safety**: `CommandSafetyGuard` blocks privilege escalation (`su`, `sudo`) and destructive root commands.
- **AI Execution Safety**: AI-generated file plans must be previewed and explicitly approved by the user; overwritten files are automatically backed up to `Backups/` inside the KODO workspace and can be undone.
