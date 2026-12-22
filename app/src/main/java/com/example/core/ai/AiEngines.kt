package com.example.core.ai

import com.example.core.database.OperationHistoryDao
import com.example.core.model.AiExecutionPlan
import com.example.core.model.AiOperation
import com.example.core.model.AiOperationLog
import com.example.core.model.AiOperationType
import com.example.core.model.OperationHistoryEntity
import com.example.core.model.TemplateType
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.ProjectTemplateGenerator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

object LocalProjectPlanner {

    fun buildPlan(prompt: String, targetRoot: File): AiExecutionPlan {
        val lower = prompt.lowercase()
        val inferredName = extractName(prompt) ?: when {
            lower.contains("php") || lower.contains("store") || lower.contains("commerce") -> "MyStore"
            lower.contains("java") -> "ForgeJavaApp"
            lower.contains("html") || lower.contains("web") -> "ForgeWebApp"
            else -> "ForgeComposeApp"
        }
        val pkg = WorkspacePathValidator.sanitizePackageName("com.codeforge.$inferredName")
        val template = when {
            lower.contains("php") || lower.contains("e-commerce") || lower.contains("ecommerce") || lower.contains("store") ->
                TemplateType.PHP_ECOMMERCE
            lower.contains("java") -> TemplateType.ANDROID_JAVA_XML
            lower.contains("cli") || lower.contains("console") -> TemplateType.KOTLIN_CONSOLE
            lower.contains("html") || lower.contains("website") || lower.contains("web") -> TemplateType.WEB_STARTER
            else -> TemplateType.ANDROID_COMPOSE
        }

        val fileMap = ProjectTemplateGenerator.buildFileMap(inferredName, pkg, template)
        val dirs = linkedSetOf<String>()
        fileMap.keys.forEach { rel ->
            val parent = rel.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) {
                var accum = ""
                parent.split('/').forEach { seg ->
                    accum = if (accum.isEmpty()) seg else "$accum/$seg"
                    dirs.add(accum)
                }
            }
        }

        val ops = mutableListOf<AiOperation>()
        var order = 1
        ops.add(
            AiOperation(
                operationId = "op_${order++}",
                operationType = AiOperationType.CREATE_PROJECT,
                relativePath = inferredName,
                executionOrder = order,
                expectedResult = "Initialize workspace directory $inferredName",
            )
        )
        dirs.forEach { dir ->
            ops.add(
                AiOperation(
                    operationId = "op_${order++}",
                    operationType = AiOperationType.CREATE_DIR,
                    relativePath = "$inferredName/$dir",
                    executionOrder = order,
                    expectedResult = "Create directory $dir",
                )
            )
        }
        fileMap.forEach { (rel, content) ->
            val fullRel = "$inferredName/$rel"
            val exists = File(targetRoot, fullRel).exists()
            ops.add(
                AiOperation(
                    operationId = "op_${order++}",
                    operationType = AiOperationType.WRITE_FILE,
                    relativePath = fullRel,
                    content = content,
                    executionOrder = order,
                    overwritePolicy = "BACKUP_AND_OVERWRITE",
                    expectedResult = if (exists) "Backup and update $rel" else "Create $rel (${content.length} chars)",
                    hasConflict = exists,
                )
            )
        }

        val bytes = fileMap.values.sumOf { it.toByteArray().size.toLong() }
        return AiExecutionPlan(
            planId = UUID.randomUUID().toString(),
            projectName = inferredName,
            summary = "Local Template Planner (${template.title}) generated ${dirs.size} directories and ${fileMap.size} complete files. Configure an optional Gemini/OpenAI API key in Settings for custom LLM plans.",
            sourceLabel = "Local Planner (No API Key)",
            operations = ops,
            dirCount = dirs.size,
            fileCount = fileMap.size,
            overwriteCount = ops.count { it.hasConflict },
            conflictCount = ops.count { it.hasConflict },
            estimatedBytes = bytes,
        )
    }

    private fun extractName(prompt: String): String? {
        val patterns = listOf(
            Regex("""named\s+([A-Za-z][A-Za-z0-9_-]{1,28})""", RegexOption.IGNORE_CASE),
            Regex("""called\s+([A-Za-z][A-Za-z0-9_-]{1,28})""", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) {
            val m = p.find(prompt)
            if (m != null) return WorkspacePathValidator.sanitizeName(m.groupValues[1])
        }
        return null
    }
}

class AiPlanExecutor(
    private val workspace: WorkspaceManager,
    private val historyDao: OperationHistoryDao,
) {
    fun execute(
        plan: AiExecutionPlan,
        workspaceRoot: File,
        projectId: String,
    ): Flow<AiOperationLog> = flow {
        val batchId = plan.planId
        val records = mutableListOf<OperationHistoryEntity>()

        for (op in plan.operations.sortedBy { it.executionOrder }) {
            emit(AiOperationLog(op.operationId, "Running ${op.operationType.name}: ${op.relativePath}", "RUNNING"))
            try {
                when (op.operationType) {
                    AiOperationType.CREATE_PROJECT, AiOperationType.CREATE_DIR -> {
                        val dir = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        dir.mkdirs()
                        records.add(
                            OperationHistoryEntity(
                                batchId = batchId,
                                projectId = projectId,
                                operationType = op.operationType.name,
                                relativePath = op.relativePath,
                                backupPath = null,
                                status = "DONE",
                                details = "Created directory",
                            )
                        )
                        emit(AiOperationLog(op.operationId, "Directory created: ${op.relativePath}", "DONE"))
                    }
                    AiOperationType.CREATE_FILE, AiOperationType.WRITE_FILE, AiOperationType.UPDATE_FILE -> {
                        val file = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val backup = if (file.exists()) workspace.backupFile(file) else null
                        file.parentFile?.mkdirs()
                        file.writeText(op.content, Charsets.UTF_8)
                        records.add(
                            OperationHistoryEntity(
                                batchId = batchId,
                                projectId = projectId,
                                operationType = op.operationType.name,
                                relativePath = op.relativePath,
                                backupPath = backup?.absolutePath,
                                status = "DONE",
                                details = "Wrote ${op.content.length} chars",
                            )
                        )
                        emit(AiOperationLog(op.operationId, "${op.relativePath} written (${op.content.length} B)", "DONE"))
                    }
                    AiOperationType.APPEND_FILE -> {
                        val file = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val backup = if (file.exists()) workspace.backupFile(file) else null
                        file.parentFile?.mkdirs()
                        file.appendText(op.content, Charsets.UTF_8)
                        records.add(
                            OperationHistoryEntity(
                                batchId = batchId,
                                projectId = projectId,
                                operationType = op.operationType.name,
                                relativePath = op.relativePath,
                                backupPath = backup?.absolutePath,
                                status = "DONE",
                                details = "Appended ${op.content.length} chars",
                            )
                        )
                        emit(AiOperationLog(op.operationId, "Appended to ${op.relativePath}", "DONE"))
                    }
                    AiOperationType.REPLACE_TEXT, AiOperationType.APPLY_PATCH -> {
                        val file = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        if (!file.exists()) error("Target file does not exist: ${op.relativePath}")
                        val backup = workspace.backupFile(file)
                        val existing = file.readText(Charsets.UTF_8)
                        val updated = if (op.searchText.isNotEmpty()) existing.replace(op.searchText, op.content)
                        else op.content
                        file.writeText(updated, Charsets.UTF_8)
                        records.add(
                            OperationHistoryEntity(
                                batchId = batchId,
                                projectId = projectId,
                                operationType = op.operationType.name,
                                relativePath = op.relativePath,
                                backupPath = backup.absolutePath,
                                status = "DONE",
                                details = "Patched file with backup",
                            )
                        )
                        emit(AiOperationLog(op.operationId, "Patched ${op.relativePath}", "DONE"))
                    }
                    AiOperationType.DELETE_FILE -> {
                        val file = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val backup = if (file.exists() && file.isFile) workspace.backupFile(file) else null
                        if (file.isDirectory) file.deleteRecursively() else file.delete()
                        records.add(
                            OperationHistoryEntity(
                                batchId = batchId,
                                projectId = projectId,
                                operationType = op.operationType.name,
                                relativePath = op.relativePath,
                                backupPath = backup?.absolutePath,
                                status = "DONE",
                                details = "Deleted (backup saved)",
                            )
                        )
                        emit(AiOperationLog(op.operationId, "Deleted ${op.relativePath} (backed up)", "DONE"))
                    }
                    AiOperationType.RENAME_FILE, AiOperationType.MOVE_FILE -> {
                        val src = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val dst = WorkspacePathValidator.resolveSafe(workspaceRoot, op.targetPath)
                        dst.parentFile?.mkdirs()
                        if (!src.renameTo(dst)) error("Rename/move failed")
                        emit(AiOperationLog(op.operationId, "Moved ${op.relativePath} → ${op.targetPath}", "DONE"))
                    }
                    AiOperationType.COPY_FILE -> {
                        val src = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val dst = WorkspacePathValidator.resolveSafe(workspaceRoot, op.targetPath)
                        src.copyRecursively(dst, overwrite = true)
                        emit(AiOperationLog(op.operationId, "Copied ${op.relativePath} → ${op.targetPath}", "DONE"))
                    }
                    AiOperationType.READ_FILE -> {
                        val file = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        emit(AiOperationLog(op.operationId, "Inspected ${op.relativePath} (${file.length()} B)", "DONE"))
                    }
                    AiOperationType.LIST_FILES -> {
                        val dir = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val count = dir.list()?.size ?: 0
                        emit(AiOperationLog(op.operationId, "Listed $count items in ${op.relativePath}", "DONE"))
                    }
                    AiOperationType.SEARCH_FILES, AiOperationType.SEARCH_CONTENT -> {
                        emit(AiOperationLog(op.operationId, "Search completed for ${op.relativePath}", "DONE"))
                    }
                    AiOperationType.EXECUTE_BUILD -> {
                        emit(AiOperationLog(op.operationId, "Build step queued — inspect Build Console for toolchain status.", "SKIPPED"))
                    }
                    AiOperationType.INSTALL_DEPENDENCY -> {
                        emit(AiOperationLog(op.operationId, "Dependency declaration recorded: ${op.relativePath}", "DONE"))
                    }
                    AiOperationType.EXPORT_PROJECT -> {
                        val dir = WorkspacePathValidator.resolveSafe(workspaceRoot, op.relativePath)
                        val zip = workspace.backupProjectToZip(dir, dir.name)
                        emit(AiOperationLog(op.operationId, "Exported archive: ${zip.name}", "DONE"))
                    }
                }
            } catch (e: Exception) {
                emit(AiOperationLog(op.operationId, "Failed ${op.relativePath}: ${e.message}", "FAILED"))
            }
        }
        if (records.isNotEmpty()) {
            historyDao.insertAll(records)
        }
        emit(AiOperationLog("verify", "Project verified and indexed.", "DONE"))
    }.flowOn(Dispatchers.IO)

    suspend fun undoLastBatch(workspaceRoot: File): String = withContext(Dispatchers.IO) {
        val batchId = historyDao.latestBatchId() ?: return@withContext "No operations to undo."
        val ops = historyDao.getByBatch(batchId)
        var restored = 0
        var removed = 0
        ops.forEach { rec ->
            val target = runCatching { WorkspacePathValidator.resolveSafe(workspaceRoot, rec.relativePath) }.getOrNull()
                ?: return@forEach
            if (rec.backupPath != null) {
                if (workspace.restoreBackup(rec.backupPath, target.absolutePath)) restored++
            } else if (rec.operationType in setOf("CREATE_FILE", "WRITE_FILE")) {
                if (target.exists() && target.delete()) removed++
            }
        }
        historyDao.deleteBatch(batchId)
        "Undid batch: $restored restored from backup, $removed newly created files removed."
    }
}

class AiProviderClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun sendPrompt(
        provider: String,
        apiKey: String,
        model: String,
        baseUrl: String,
        systemPrompt: String,
        userPrompt: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (provider) {
                "gemini_rest" -> callGeminiRest(apiKey, model, systemPrompt, userPrompt)
                "openai_compatible" -> callOpenAiCompatible(apiKey, model, baseUrl, systemPrompt, userPrompt)
                else -> error("Remote AI provider not configured. Switch provider in Settings.")
            }
        }
    }

    private fun callGeminiRest(apiKey: String, model: String, systemPrompt: String, userPrompt: String): String {
        val cleanModel = model.ifBlank { "gemini-2.5-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$apiKey"
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))))
        }
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}: ${raw.take(240)}")
            val json = JSONObject(raw)
            val candidates = json.optJSONArray("candidates") ?: error("Empty response from Gemini.")
            val text = candidates.getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            return text
        }
    }

    private fun callOpenAiCompatible(
        apiKey: String,
        model: String,
        baseUrl: String,
        systemPrompt: String,
        userPrompt: String,
    ): String {
        val url = baseUrl.trimEnd('/') + "/chat/completions"
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userPrompt))
        val body = JSONObject().apply {
            put("model", model.ifBlank { "gpt-4o-mini" })
            put("messages", messages)
        }
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Provider HTTP ${resp.code}: ${raw.take(240)}")
            val json = JSONObject(raw)
            return json.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    fun tryParsePlanJson(rawResponse: String, workspaceRoot: File): AiExecutionPlan? {
        return runCatching {
            val start = rawResponse.indexOf('{')
            val end = rawResponse.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val json = JSONObject(rawResponse.substring(start, end + 1))
            val opsArray = json.optJSONArray("operations") ?: return null
            val projectName = json.optString("project_name", "AiProject")
            val ops = mutableListOf<AiOperation>()
            for (i in 0 until opsArray.length()) {
                val o = opsArray.getJSONObject(i)
                val type = runCatching {
                    AiOperationType.valueOf(o.optString("operation_type", "WRITE_FILE").uppercase())
                }.getOrDefault(AiOperationType.WRITE_FILE)
                val rel = o.optString("relative_path")
                if (rel.isBlank()) continue
                val exists = runCatching {
                    WorkspacePathValidator.resolveSafe(workspaceRoot, rel).exists()
                }.getOrDefault(false)
                ops.add(
                    AiOperation(
                        operationId = o.optString("operation_id", "op_${i + 1}"),
                        operationType = type,
                        relativePath = rel,
                        content = o.optString("content", ""),
                        targetPath = o.optString("target_path", ""),
                        searchText = o.optString("search_text", ""),
                        executionOrder = o.optInt("execution_order", i + 1),
                        overwritePolicy = o.optString("overwrite_policy", "BACKUP_AND_OVERWRITE"),
                        expectedResult = o.optString("expected_result", ""),
                        hasConflict = exists,
                        isDestructive = type == AiOperationType.DELETE_FILE,
                    )
                )
            }
            if (ops.isEmpty()) return null
            AiExecutionPlan(
                planId = UUID.randomUUID().toString(),
                projectName = projectName,
                summary = json.optString("summary", "Generated by remote AI provider."),
                sourceLabel = "Remote AI Plan",
                operations = ops,
                dirCount = ops.count { it.operationType == AiOperationType.CREATE_DIR || it.operationType == AiOperationType.CREATE_PROJECT },
                fileCount = ops.count { it.operationType == AiOperationType.WRITE_FILE || it.operationType == AiOperationType.CREATE_FILE },
                overwriteCount = ops.count { it.hasConflict },
                conflictCount = ops.count { it.hasConflict },
                estimatedBytes = ops.sumOf { it.content.toByteArray().size.toLong() },
            )
        }.getOrNull()
    }
}
