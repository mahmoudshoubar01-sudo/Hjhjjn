package com.example.core.agent

import com.example.core.security.CommandSafetyGuard
import com.example.core.security.CommandValidationResult
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Generates real line-by-line unified diffs with added/removed counts for review and confirmation.
 */
object UnifiedDiffGenerator {

    fun diff(relativePath: String, oldText: String, newText: String, contextLines: Int = 2): FileDiff {
        val oldLines = if (oldText.isEmpty()) emptyList() else oldText.replace("\r\n", "\n").split('\n')
        val newLines = if (newText.isEmpty()) emptyList() else newText.replace("\r\n", "\n").split('\n')

        if (oldLines == newLines) {
            return FileDiff(relativePath, 0, 0, emptyList())
        }

        // Fast bounded LCS diff (handles normal source files cleanly on mobile)
        val maxMatrixCells = 180_000
        val useSimplePrefixSuffix = oldLines.size.toLong() * newLines.size.toLong() > maxMatrixCells

        val rawOps = if (useSimplePrefixSuffix) {
            diffPrefixSuffix(oldLines, newLines)
        } else {
            diffLcs(oldLines, newLines)
        }

        val added = rawOps.count { it.type == DiffLineType.ADDED }
        val removed = rawOps.count { it.type == DiffLineType.REMOVED }

        // Keep changed lines plus surrounding context
        val keep = BooleanArray(rawOps.size)
        rawOps.forEachIndexed { idx, line ->
            if (line.type != DiffLineType.CONTEXT) {
                val start = (idx - contextLines).coerceAtLeast(0)
                val end = (idx + contextLines).coerceAtMost(rawOps.lastIndex)
                for (i in start..end) keep[i] = true
            }
        }

        val condensed = mutableListOf<DiffLine>()
        var lastKept = -2
        rawOps.forEachIndexed { idx, line ->
            if (keep[idx]) {
                if (lastKept >= 0 && idx > lastKept + 1) {
                    condensed.add(DiffLine(DiffLineType.HEADER, null, null, "@@ … @@"))
                }
                condensed.add(line)
                lastKept = idx
            }
        }

        return FileDiff(
            relativePath = relativePath,
            addedCount = added,
            removedCount = removed,
            lines = condensed.take(260),
        )
    }

    private fun diffPrefixSuffix(oldLines: List<String>, newLines: List<String>): List<DiffLine> {
        var prefix = 0
        while (prefix < oldLines.size && prefix < newLines.size && oldLines[prefix] == newLines[prefix]) {
            prefix++
        }
        var oldEnd = oldLines.size
        var newEnd = newLines.size
        while (oldEnd > prefix && newEnd > prefix && oldLines[oldEnd - 1] == newLines[newEnd - 1]) {
            oldEnd--
            newEnd--
        }
        val out = mutableListOf<DiffLine>()
        for (i in 0 until prefix) out.add(DiffLine(DiffLineType.CONTEXT, i + 1, i + 1, oldLines[i]))
        for (i in prefix until oldEnd) out.add(DiffLine(DiffLineType.REMOVED, i + 1, null, oldLines[i]))
        for (i in prefix until newEnd) out.add(DiffLine(DiffLineType.ADDED, null, i + 1, newLines[i]))
        val tailLen = oldLines.size - oldEnd
        for (i in 0 until tailLen) {
            out.add(DiffLine(DiffLineType.CONTEXT, oldEnd + i + 1, newEnd + i + 1, oldLines[oldEnd + i]))
        }
        return out
    }

    private fun diffLcs(oldLines: List<String>, newLines: List<String>): List<DiffLine> {
        val m = oldLines.size
        val n = newLines.size
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (oldLines[i] == newLines[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }
        val out = mutableListOf<DiffLine>()
        var i = 0
        var j = 0
        while (i < m && j < n) {
            if (oldLines[i] == newLines[j]) {
                out.add(DiffLine(DiffLineType.CONTEXT, i + 1, j + 1, oldLines[i]))
                i++
                j++
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                out.add(DiffLine(DiffLineType.REMOVED, i + 1, null, oldLines[i]))
                i++
            } else {
                out.add(DiffLine(DiffLineType.ADDED, null, j + 1, newLines[j]))
                j++
            }
        }
        while (i < m) {
            out.add(DiffLine(DiffLineType.REMOVED, i + 1, null, oldLines[i]))
            i++
        }
        while (j < n) {
            out.add(DiffLine(DiffLineType.ADDED, null, j + 1, newLines[j]))
            j++
        }
        return out
    }
}

/**
 * Evaluates whether a terminal command is safe for autonomous agent execution.
 */
object AgentCommandAllowlist {
    private val allowedPrefixes = setOf(
        "ls", "pwd", "cat", "head", "tail", "wc", "grep", "find",
        "stat", "echo", "date", "whoami", "uname", "env", "toolchain",
        "gradle", "./gradlew", "java", "javac", "git", "python3",
    )

    private val riskyTokens = listOf(
        "rm ", "mv ", "chmod ", "chown ", "curl ", "wget ", "nc ", "scp ",
        "ssh ", "pip install", "npm publish", "git push", "git reset --hard",
        "keytool ", "jarsigner ", "apksigner ", ">", ">>", "| sh", "| bash",
    )

    sealed class CheckResult {
        data object AllowAuto : CheckResult()
        data class RequireApproval(val reason: String) : CheckResult()
        data class Block(val reason: String) : CheckResult()
    }

    fun evaluate(command: String): CheckResult {
        val trimmed = command.trim()
        when (val guard = CommandSafetyGuard.validate(trimmed)) {
            is CommandValidationResult.Blocked -> return CheckResult.Block(guard.reason)
            CommandValidationResult.Allowed -> Unit
        }
        val lower = trimmed.lowercase()
        for (tok in riskyTokens) {
            if (lower.contains(tok)) {
                return CheckResult.RequireApproval("Command contains potentially risky operation '${tok.trim()}'.")
            }
        }
        val firstToken = trimmed.split(Regex("\\s+")).firstOrNull().orEmpty()
        val baseCmd = firstToken.substringAfterLast('/')
        return if (baseCmd in allowedPrefixes || firstToken == "./gradlew") {
            CheckResult.AllowAuto
        } else {
            CheckResult.RequireApproval("Command '$baseCmd' is not in the autonomous agent allowlist.")
        }
    }
}

/**
 * Real atomic file editing, versioning, backup, validation, and risk assessment engine.
 * All operations strictly enforce workspace boundaries via WorkspacePathValidator.
 */
class SmartFilePatchEngine(
    private val workspace: WorkspaceManager,
) {
    private val versionsDir: File get() = File(workspace.backupsDir, "versions").apply { mkdirs() }
    private val versionIndex = mutableListOf<FileVersionEntry>()

    private val criticalFileNames = setOf(
        "androidmanifest.xml", "build.gradle.kts", "build.gradle",
        "settings.gradle.kts", "settings.gradle", "proguard-rules.pro",
        "debug.keystore", "release.keystore", "google-services.json",
    )

    fun sha256OfText(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun sha256OfFile(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        return runCatching { WorkspacePathValidator.sha256Hex(file) }.getOrDefault("")
    }

    fun atomicWrite(target: File, content: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, ".${target.name}.${UUID.randomUUID().toString().take(8)}.tmp")
        try {
            FileOutputStream(temp).use { fos ->
                fos.write(content.toByteArray(Charsets.UTF_8))
                fos.fd.sync()
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    fun recordVersion(projectRoot: File, target: File, reason: String): FileVersionEntry? {
        if (!target.exists() || !target.isFile) return null
        val rel = relativePath(projectRoot, target)
        val versionId = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val safeName = target.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val backupFile = File(versionsDir, "${versionId}_$safeName")
        target.copyTo(backupFile, overwrite = true)
        val entry = FileVersionEntry(
            versionId = versionId,
            relativePath = rel,
            backupPath = backupFile.absolutePath,
            sha256 = sha256OfFile(target),
            sizeBytes = target.length(),
            timestamp = System.currentTimeMillis(),
            reason = reason,
        )
        synchronized(versionIndex) {
            versionIndex.add(0, entry)
            if (versionIndex.size > 150) versionIndex.removeAt(versionIndex.lastIndex)
        }
        return entry
    }

    fun listVersions(relativePath: String? = null): List<FileVersionEntry> = synchronized(versionIndex) {
        if (relativePath.isNullOrBlank()) versionIndex.toList()
        else versionIndex.filter { it.relativePath == relativePath }
    }

    fun assessRisk(projectRoot: File, op: AgentFileOperation): AgentFileOperation {
        val lowerName = op.relativePath.substringAfterLast('/').lowercase()
        val isCriticalFile = lowerName in criticalFileNames || lowerName.endsWith(".jks") || lowerName.endsWith(".keystore")
        val target = runCatching { WorkspacePathValidator.resolveSafe(projectRoot, op.relativePath) }.getOrNull()
        val existingText = if (target != null && target.exists() && target.isFile) {
            runCatching { target.readText(Charsets.UTF_8) }.getOrDefault("")
        } else ""

        val proposedText = when (op.type) {
            AgentFileOpType.CREATE_FILE, AgentFileOpType.UPDATE_FILE -> op.content
            AgentFileOpType.APPEND_FILE -> existingText + op.content
            AgentFileOpType.REPLACE_TEXT, AgentFileOpType.APPLY_PATCH -> {
                if (op.searchText.isNotEmpty()) existingText.replace(op.searchText, op.content) else op.content
            }
            else -> existingText
        }

        val diff = if (op.type in setOf(
                AgentFileOpType.CREATE_FILE, AgentFileOpType.UPDATE_FILE,
                AgentFileOpType.APPEND_FILE, AgentFileOpType.REPLACE_TEXT, AgentFileOpType.APPLY_PATCH,
            )
        ) {
            UnifiedDiffGenerator.diff(op.relativePath, existingText, proposedText)
        } else null

        val largeOverwrite = existingText.length > 400 &&
            op.type == AgentFileOpType.UPDATE_FILE &&
            diff != null && (diff.removedCount > 30 || diff.removedCount > existingText.lines().size * 0.5)

        val (needConfirm, confirmReason) = when {
            op.type == AgentFileOpType.DELETE_FILE ->
                true to "Deleting ${if (isCriticalFile) "critical project file " else ""}'${op.relativePath}'."
            isCriticalFile && op.type in setOf(AgentFileOpType.UPDATE_FILE, AgentFileOpType.REPLACE_TEXT, AgentFileOpType.APPLY_PATCH, AgentFileOpType.RENAME_FILE, AgentFileOpType.MOVE_FILE) ->
                true to "Modifying critical configuration/signing file '${op.relativePath}'."
            largeOverwrite ->
                true to "Large replacement (${diff?.removedCount ?: 0} lines removed) in '${op.relativePath}'."
            op.type == AgentFileOpType.RESTORE_VERSION ->
                true to "Restoring previous version of '${op.relativePath}'."
            else -> false to ""
        }

        return op.copy(
            requiresConfirmation = op.requiresConfirmation || needConfirm,
            confirmationReason = op.confirmationReason.ifBlank { confirmReason },
            diffPreview = diff,
        )
    }

    suspend fun execute(
        projectRoot: File,
        rawOp: AgentFileOperation,
        onFileEvent: (FileChangeEvent) -> Unit = {},
    ): AgentFileOperation = withContext(Dispatchers.IO) {
        val op = assessRisk(projectRoot, rawOp)

        // 1. Path traversal & workspace boundary validation
        val target = try {
            WorkspacePathValidator.resolveSafe(projectRoot, op.relativePath)
        } catch (e: Exception) {
            return@withContext op.copy(
                validationResult = "BLOCKED: ${e.message}",
                executionResult = "REJECTED",
                succeeded = false,
            )
        }

        // 2. Expected state validation
        val stateError = when (op.expectedState) {
            ExpectedFileState.EXISTS -> if (!target.exists()) "Expected file to exist" else null
            ExpectedFileState.ABSENT -> if (target.exists() && op.type == AgentFileOpType.CREATE_FILE) "File already exists" else null
            ExpectedFileState.HASH_MATCH -> {
                val actual = sha256OfFile(target)
                if (op.expectedHash.isNotBlank() && actual != op.expectedHash) "File changed on disk since inspection" else null
            }
            ExpectedFileState.ANY -> null
        }
        if (stateError != null) {
            return@withContext op.copy(
                validationResult = "FAILED: $stateError",
                executionResult = "SKIPPED",
                succeeded = false,
            )
        }

        try {
            when (op.type) {
                AgentFileOpType.READ_FILE -> {
                    if (!target.exists() || !target.isFile) {
                        op.copy(validationResult = "OK", executionResult = "NOT FOUND: ${op.relativePath}", succeeded = false)
                    } else {
                        val size = target.length()
                        op.copy(
                            validationResult = "OK",
                            executionResult = "Read ${op.relativePath} ($size B, sha=${sha256OfFile(target).take(8)})",
                            succeeded = true,
                        )
                    }
                }
                AgentFileOpType.SEARCH_FILES -> {
                    val q = op.searchText.lowercase()
                    val matches = projectRoot.walkTopDown()
                        .maxDepth(10)
                        .filter { it.isFile && (q.isEmpty() || it.name.lowercase().contains(q) || it.readTextSafe().lowercase().contains(q)) }
                        .take(50)
                        .map { relativePath(projectRoot, it) }
                        .toList()
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Found ${matches.size} matching file(s)",
                        content = matches.joinToString("\n"),
                        succeeded = true,
                    )
                }
                AgentFileOpType.CREATE_DIRECTORY -> {
                    target.mkdirs()
                    op.copy(validationResult = "OK", executionResult = "Created dir ${op.relativePath}", succeeded = target.exists())
                }
                AgentFileOpType.CREATE_FILE -> {
                    val backup = if (target.exists()) recordVersion(projectRoot, target, "Before CREATE_FILE overwrite") else null
                    atomicWrite(target, op.content)
                    val hash = sha256OfFile(target)
                    onFileEvent(FileChangeEvent(target.canonicalPath, op.relativePath, "CREATED", op.content, target.lastModified(), hash, backup?.backupPath))
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Created ${op.relativePath} (${op.content.length} chars)",
                        backupPath = backup?.backupPath,
                        succeeded = true,
                    )
                }
                AgentFileOpType.UPDATE_FILE -> {
                    val backup = if (target.exists()) recordVersion(projectRoot, target, op.reason.ifBlank { "Before AI UPDATE_FILE" }) else null
                    atomicWrite(target, op.content)
                    val hash = sha256OfFile(target)
                    onFileEvent(FileChangeEvent(target.canonicalPath, op.relativePath, "MODIFIED", op.content, target.lastModified(), hash, backup?.backupPath))
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Updated ${op.relativePath} (+${op.diffPreview?.addedCount ?: 0}/-${op.diffPreview?.removedCount ?: 0})",
                        backupPath = backup?.backupPath,
                        succeeded = true,
                    )
                }
                AgentFileOpType.APPEND_FILE -> {
                    val backup = if (target.exists()) recordVersion(projectRoot, target, op.reason.ifBlank { "Before AI APPEND_FILE" }) else null
                    val existing = if (target.exists()) target.readText(Charsets.UTF_8) else ""
                    val updated = existing + op.content
                    atomicWrite(target, updated)
                    val hash = sha256OfFile(target)
                    onFileEvent(FileChangeEvent(target.canonicalPath, op.relativePath, "MODIFIED", updated, target.lastModified(), hash, backup?.backupPath))
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Appended ${op.content.length} chars to ${op.relativePath}",
                        backupPath = backup?.backupPath,
                        succeeded = true,
                    )
                }
                AgentFileOpType.REPLACE_TEXT, AgentFileOpType.APPLY_PATCH -> {
                    if (!target.exists()) {
                        return@withContext op.copy(validationResult = "MISSING_TARGET", executionResult = "Target not found", succeeded = false)
                    }
                    val existing = target.readText(Charsets.UTF_8)
                    val updated = if (op.searchText.isNotEmpty()) {
                        if (!existing.contains(op.searchText)) {
                            return@withContext op.copy(validationResult = "NO_MATCH", executionResult = "Search text not found in ${op.relativePath}", succeeded = false)
                        }
                        existing.replaceFirst(op.searchText, op.content)
                    } else {
                        op.content
                    }
                    val backup = recordVersion(projectRoot, target, op.reason.ifBlank { "Before AI ${op.type.label}" })
                    atomicWrite(target, updated)
                    val hash = sha256OfFile(target)
                    onFileEvent(FileChangeEvent(target.canonicalPath, op.relativePath, "MODIFIED", updated, target.lastModified(), hash, backup?.backupPath))
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Patched ${op.relativePath} (+${op.diffPreview?.addedCount ?: 0}/-${op.diffPreview?.removedCount ?: 0})",
                        backupPath = backup?.backupPath,
                        succeeded = true,
                    )
                }
                AgentFileOpType.DELETE_FILE -> {
                    if (!target.exists()) {
                        return@withContext op.copy(validationResult = "OK", executionResult = "Already absent", succeeded = true)
                    }
                    val backup = if (target.isFile) recordVersion(projectRoot, target, "Before AI DELETE_FILE") else null
                    val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
                    if (deleted) {
                        onFileEvent(FileChangeEvent(target.canonicalPath, op.relativePath, "DELETED", null, 0L, "", backup?.backupPath))
                    }
                    op.copy(
                        validationResult = "OK",
                        executionResult = if (deleted) "Deleted ${op.relativePath} (backup saved)" else "Delete failed",
                        backupPath = backup?.backupPath,
                        succeeded = deleted,
                    )
                }
                AgentFileOpType.RENAME_FILE, AgentFileOpType.MOVE_FILE -> {
                    val dest = WorkspacePathValidator.resolveSafe(projectRoot, op.targetPath)
                    if (!target.exists()) error("Source not found: ${op.relativePath}")
                    val backup = if (target.isFile) recordVersion(projectRoot, target, "Before ${op.type.label}") else null
                    dest.parentFile?.mkdirs()
                    val ok = target.renameTo(dest)
                    if (!ok) {
                        target.copyRecursively(dest, overwrite = true)
                        if (target.isDirectory) target.deleteRecursively() else target.delete()
                    }
                    onFileEvent(FileChangeEvent(dest.canonicalPath, op.targetPath, "RENAMED", null, dest.lastModified(), sha256OfFile(dest), backup?.backupPath))
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Moved ${op.relativePath} → ${op.targetPath}",
                        backupPath = backup?.backupPath,
                        succeeded = true,
                    )
                }
                AgentFileOpType.COPY_FILE -> {
                    val dest = WorkspacePathValidator.resolveSafe(projectRoot, op.targetPath)
                    if (!target.exists()) error("Source not found: ${op.relativePath}")
                    dest.parentFile?.mkdirs()
                    target.copyRecursively(dest, overwrite = true)
                    onFileEvent(FileChangeEvent(dest.canonicalPath, op.targetPath, "CREATED", null, dest.lastModified(), sha256OfFile(dest), null))
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Copied ${op.relativePath} → ${op.targetPath}",
                        succeeded = true,
                    )
                }
                AgentFileOpType.RESTORE_VERSION -> {
                    val backupPath = op.targetPath.ifBlank { op.backupPath.orEmpty() }
                    val restored = workspace.restoreBackup(backupPath, target.absolutePath)
                    val text = if (restored && target.exists()) target.readText(Charsets.UTF_8) else null
                    if (restored) {
                        onFileEvent(FileChangeEvent(target.canonicalPath, op.relativePath, "MODIFIED", text, target.lastModified(), sha256OfFile(target), backupPath))
                    }
                    op.copy(
                        validationResult = if (restored) "OK" else "BACKUP_MISSING",
                        executionResult = if (restored) "Restored ${op.relativePath} from backup" else "Backup not found",
                        succeeded = restored,
                    )
                }
                AgentFileOpType.COMPARE_FILES -> {
                    val other = if (op.targetPath.isNotBlank()) WorkspacePathValidator.resolveSafe(projectRoot, op.targetPath) else null
                    val textA = if (target.exists() && target.isFile) target.readText(Charsets.UTF_8) else ""
                    val textB = if (other != null && other.exists() && other.isFile) other.readText(Charsets.UTF_8) else op.content
                    val d = UnifiedDiffGenerator.diff(op.relativePath, textA, textB)
                    op.copy(
                        validationResult = "OK",
                        executionResult = "Diff: +${d.addedCount} / -${d.removedCount} lines",
                        diffPreview = d,
                        succeeded = true,
                    )
                }
            }
        } catch (e: Exception) {
            op.copy(
                validationResult = "ERROR",
                executionResult = "Failed: ${e.message}",
                succeeded = false,
            )
        }
    }

    fun relativePath(projectRoot: File, file: File): String {
        val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
        return file.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')
    }

    private fun File.readTextSafe(): String {
        if (length() > 512_000L) return ""
        return runCatching { readText(Charsets.UTF_8) }.getOrDefault("")
    }
}
