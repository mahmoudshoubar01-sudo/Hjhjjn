package com.example.core.quality

import android.util.Xml
import com.example.core.database.RepairHistoryDao
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.util.UUID

object UnifiedDiffBuilder {
    fun build(relativePath: String, before: String, after: String): String {
        val oldLines = before.lines()
        val newLines = after.lines()
        val sb = StringBuilder()
        sb.appendLine("--- a/$relativePath")
        sb.appendLine("+++ b/$relativePath")
        val max = maxOf(oldLines.size, newLines.size)
        var hunkOpen = false
        for (i in 0 until max) {
            val oldLine = oldLines.getOrNull(i)
            val newLine = newLines.getOrNull(i)
            if (oldLine != newLine) {
                if (!hunkOpen) {
                    sb.appendLine("@@ -${i + 1} +${i + 1} @@")
                    hunkOpen = true
                }
                if (oldLine != null) sb.appendLine("-$oldLine")
                if (newLine != null) sb.appendLine("+$newLine")
            } else {
                hunkOpen = false
            }
        }
        return sb.toString().trimEnd()
    }
}

class AIDiagnosticEngine {
    /**
     * Separates primary root-cause issues from secondary cascading issues so the repair
     * planner prioritizes structural fixes first.
     */
    fun prioritizeRootCauses(issues: List<QualityIssue>): List<QualityIssue> {
        return issues.sortedWith(
            compareByDescending<QualityIssue> { it.isRootCause }
                .thenByDescending { it.autoRepairable }
                .thenByDescending { it.severity.rank }
                .thenBy { it.relativePath }
                .thenBy { it.line }
        )
    }

    fun explainRootCause(issue: QualityIssue): String = when (issue.ruleId) {
        "MANIFEST_EXPORTED_MISSING" -> "Android 12+ rejects APKs when an Activity/Service/Receiver with <intent-filter> omits android:exported."
        "SYNTAX_UNBALANCED_BRACE" -> "An unclosed '{' breaks compilation and triggers cascading unresolved-reference errors downstream."
        "XML_MISSING_LAYOUT_DIM" -> "Android layout inflation fails when a View lacks android:layout_width or android:layout_height."
        "XML_RTL_START_END" -> "Using Left/Right instead of Start/End breaks Arabic and RTL mirroring."
        "A11Y_MISSING_CONTENT_DESC" -> "Screen readers (TalkBack) cannot announce ImageView/ImageButton controls without contentDescription."
        "SEC_CLEARTEXT_TRAFFIC" -> "Allowing cleartext HTTP exposes user data to interception (OWASP MASVS-NETWORK-1)."
        else -> issue.message
    }
}

class RepairPlanner(private val diagnostics: AIDiagnosticEngine) {

    suspend fun proposeRepairs(projectRoot: File, issues: List<QualityIssue>): List<PatchProposal> =
        withContext(Dispatchers.IO) {
            val proposals = mutableListOf<PatchProposal>()
            val prioritized = diagnostics.prioritizeRootCauses(issues)
            val seenFiles = mutableSetOf<String>()

            for (issue in prioritized) {
                if (!issue.autoRepairable) continue
                val file = File(issue.filePath)
                if (!file.exists() || !file.isFile) continue
                if (!WorkspacePathValidator.isInsideRoot(projectRoot, file)) continue
                if (!seenFiles.add(file.canonicalPath)) continue

                val original = runCatching { file.readText() }.getOrNull() ?: continue
                val patched = computeSafePatch(issue, original) ?: continue
                if (patched == original) continue

                val diff = UnifiedDiffBuilder.build(issue.relativePath, original, patched)
                val (valid, msg) = PatchValidator.validate(projectRoot, file, original, patched, issue)

                proposals.add(
                    PatchProposal(
                        id = UUID.randomUUID().toString(),
                        issueId = issue.id,
                        filePath = file.canonicalPath,
                        relativePath = issue.relativePath,
                        originalContent = original,
                        patchedContent = patched,
                        unifiedDiff = diff,
                        rootCause = diagnostics.explainRootCause(issue),
                        rationale = "Targeted safe fix for ${issue.ruleId} without altering unrelated code or tests.",
                        isValidated = valid,
                        validationMessage = msg,
                    )
                )
            }
            proposals
        }

    private fun computeSafePatch(issue: QualityIssue, original: String): String? {
        return when (issue.ruleId) {
            "MANIFEST_EXPORTED_MISSING" -> {
                val regex = Regex("""<(activity|service|receiver)\b((?:(?!android:exported).)*?)>""", RegexOption.DOT_MATCHES_ALL)
                val m = regex.find(original) ?: return null
                val tag = m.groupValues[1]
                val attrs = m.groupValues[2]
                original.replaceRange(m.range, "<$tag$attrs\n            android:exported=\"true\">")
            }
            "SEC_CLEARTEXT_TRAFFIC" -> {
                original.replace("""android:usesCleartextTraffic="true"""", """android:usesCleartextTraffic="false"""")
            }
            "XML_RTL_START_END" -> {
                original
                    .replace("android:layout_marginLeft=", "android:layout_marginStart=")
                    .replace("android:layout_marginRight=", "android:layout_marginEnd=")
                    .replace("android:paddingLeft=", "android:paddingStart=")
                    .replace("android:paddingRight=", "android:paddingEnd=")
            }
            "A11Y_MISSING_CONTENT_DESC" -> {
                val regex = Regex("""<(ImageView|ImageButton)\b((?:(?!android:contentDescription)[^>])*?)(/?>)""")
                val m = regex.find(original) ?: return null
                val tag = m.groupValues[1]
                val attrs = m.groupValues[2].trimEnd()
                val end = m.groupValues[3]
                original.replaceRange(m.range, "<$tag$attrs\n        android:contentDescription=\"Icon\" $end")
            }
            "XML_MISSING_LAYOUT_DIM" -> {
                val regex = Regex("""<(TextView|Button|EditText|ImageView|ImageButton|LinearLayout|FrameLayout)\b([^>]*?)(/?>)""")
                val m = regex.find(original) ?: return null
                val tag = m.groupValues[1]
                var attrs = m.groupValues[2]
                val end = m.groupValues[3]
                if (!attrs.contains("android:layout_width")) {
                    attrs += "\n        android:layout_width=\"wrap_content\""
                }
                if (!attrs.contains("android:layout_height")) {
                    attrs += "\n        android:layout_height=\"wrap_content\""
                }
                original.replaceRange(m.range, "<$tag$attrs$end")
            }
            "SYNTAX_UNBALANCED_BRACE" -> {
                var braces = 0
                original.lines().forEach { raw ->
                    val line = raw.substringBefore("//")
                    var inStr = false
                    for (ch in line) {
                        if (ch == '"' || ch == '\'') inStr = !inStr
                        else if (!inStr) {
                            if (ch == '{') braces++
                            else if (ch == '}') braces--
                        }
                    }
                }
                if (braces in 1..3) {
                    original.trimEnd() + "\n" + "}\n".repeat(braces)
                } else null
            }
            else -> null
        }
    }
}

object PatchValidator {
    fun validate(
        projectRoot: File,
        target: File,
        original: String,
        patched: String,
        issue: QualityIssue,
    ): Pair<Boolean, String> {
        if (!WorkspacePathValidator.isInsideRoot(projectRoot, target)) {
            return false to "Blocked: path escapes project workspace."
        }
        if (patched.isBlank() && original.isNotBlank()) {
            return false to "Blocked: patch would empty a non-empty file."
        }
        // Protect test suites from silent assertion deletion
        if (target.name.contains("Test") &&
            original.count { it == '@' } > patched.count { it == '@' }
        ) {
            return false to "Blocked: patch removes @Test annotations or assertions."
        }
        if (target.extension.equals("xml", true)) {
            val xmlOk = runCatching {
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(StringReader(patched))
                var e = parser.eventType
                while (e != XmlPullParser.END_DOCUMENT) e = parser.next()
                true
            }.getOrDefault(false)
            if (!xmlOk) return false to "Rejected: patched XML is not well-formed."
        }
        if (issue.ruleId == "SYNTAX_UNBALANCED_BRACE") {
            val openCount = patched.count { it == '{' }
            val closeCount = patched.count { it == '}' }
            if (openCount != closeCount) {
                return false to "Rejected: braces remain unbalanced ($openCount '{' vs $closeCount '}')."
            }
        }
        return true to "Patch validated safely."
    }
}

class SafePatchExecutor(
    private val workspace: WorkspaceManager,
    private val repairDao: RepairHistoryDao,
) {
    suspend fun applyPatch(projectId: String, projectRoot: File, patch: PatchProposal): Result<PatchProposal> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(patch.isValidated) { "Cannot apply unvalidated patch: ${patch.validationMessage}" }
                val file = File(patch.filePath)
                require(WorkspacePathValidator.isInsideRoot(projectRoot, file)) {
                    "Blocked unsafe target path: ${patch.relativePath}"
                }
                val backup = workspace.backupFile(file)
                file.writeText(patch.patchedContent, Charsets.UTF_8)
                val applied = patch.copy(backupPath = backup.absolutePath, status = "APPLIED")
                repairDao.upsert(
                    RepairHistoryEntity(
                        id = applied.id,
                        projectId = projectId,
                        relativePath = applied.relativePath,
                        rootCause = applied.rootCause,
                        backupPath = backup.absolutePath,
                        unifiedDiff = applied.unifiedDiff,
                        status = "APPLIED",
                    )
                )
                applied
            }
        }

    suspend fun rejectPatch(projectId: String, patch: PatchProposal): PatchProposal {
        repairDao.upsert(
            RepairHistoryEntity(
                id = patch.id,
                projectId = projectId,
                relativePath = patch.relativePath,
                rootCause = patch.rootCause,
                backupPath = null,
                unifiedDiff = patch.unifiedDiff,
                status = "REJECTED",
            )
        )
        return patch.copy(status = "REJECTED")
    }

    suspend fun undoRepair(repairId: String, projectRoot: File): Boolean = withContext(Dispatchers.IO) {
        val rec = repairDao.getById(repairId) ?: return@withContext false
        val backup = rec.backupPath ?: return@withContext false
        val target = WorkspacePathValidator.resolveSafe(projectRoot, rec.relativePath)
        val ok = workspace.restoreBackup(backup, target.absolutePath)
        if (ok) repairDao.updateStatus(repairId, "UNDONE")
        ok
    }
}
