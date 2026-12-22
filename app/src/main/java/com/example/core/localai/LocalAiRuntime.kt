package com.example.core.localai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

enum class LocalModelProfile(val label: String, val description: String) {
    FAST("Fast", "Quick commands, edits & summaries"),
    CODING("Coding", "Source code generation & patching"),
    REASONING("Reasoning", "Architecture & multi-step planning"),
    VISION("Vision", "Screenshot analysis (requires vision model)"),
}

enum class ModelCompatibilityStatus(val label: String) {
    COMPATIBLE("COMPATIBLE"),
    TIGHT_RAM("TIGHT RAM"),
    INSUFFICIENT_RAM("INSUFFICIENT RAM"),
    INVALID_FORMAT("INVALID FORMAT"),
}

data class GgufMetadata(
    val isValidGguf: Boolean,
    val formatVersion: Int = 0,
    val tensorCount: Long = 0L,
    val kvCount: Long = 0L,
    val architecture: String = "unknown",
    val modelName: String = "",
    val contextLength: Int = 0,
    val hasVisionSupport: Boolean = false,
    val quantizationHint: String = "unknown",
    val error: String? = null,
)

data class LocalModelEntry(
    val id: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val profile: LocalModelProfile,
    val metadata: GgufMetadata,
    val estimatedRamBytes: Long,
    val compatibility: ModelCompatibilityStatus,
    val isLoaded: Boolean = false,
)

data class DeviceMemorySnapshot(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val isLowMemory: Boolean,
    val cpuCores: Int,
    val primaryAbi: String,
    val isArm64: Boolean,
    val recommendedThreads: Int,
    val recommendedContext: Int,
)

data class LocalInferenceConfig(
    val contextLength: Int = 2048,
    val cpuThreads: Int = 4,
    val maxRamPercent: Int = 60,
    val lowMemoryMode: Boolean = false,
)

data class LocalRuntimeStatus(
    val nativeBinaryFound: Boolean,
    val nativeBinaryPath: String? = null,
    val engineLabel: String,
    val loadedModelId: String? = null,
    val loadedModelName: String? = null,
    val isGenerating: Boolean = false,
    val lastError: String? = null,
)

/**
 * Genuine binary GGUF header parser (little-endian magic "GGUF" = 0x46554747).
 * Reads real file headers without loading multi-GB tensors into memory.
 */
object GgufHeaderParser {
    private const val GGUF_MAGIC = 0x46554747 // "GGUF" in LE

    fun parse(file: File): GgufMetadata {
        if (!file.exists() || !file.isFile) {
            return GgufMetadata(false, error = "File does not exist.")
        }
        if (file.length() < 24L) {
            return GgufMetadata(false, error = "File too small to be a valid GGUF model (<24 bytes).")
        }
        val quantHint = extractQuantHint(file.name)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(24)
                raf.readFully(header)
                val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val magic = buf.int
                if (magic != GGUF_MAGIC) {
                    return GgufMetadata(false, quantizationHint = quantHint, error = "Invalid magic bytes (expected GGUF header).")
                }
                val version = buf.int
                if (version !in 1..3) {
                    return GgufMetadata(false, formatVersion = version, quantizationHint = quantHint, error = "Unsupported GGUF version $version.")
                }
                val tensorCount = if (version == 1) buf.int.toLong() else buf.long
                val kvCount = if (version == 1) buf.int.toLong() else buf.long

                // Safely scan up to 64 KB of metadata header bytes for readable ASCII clues
                val previewLen = minOf(65_536L, (file.length() - raf.filePointer).coerceAtLeast(0L)).toInt()
                val previewBytes = ByteArray(previewLen)
                if (previewLen > 0) raf.read(previewBytes)
                val ascii = previewBytes.map { b ->
                    val c = b.toInt() and 0xFF
                    if (c in 32..126) c.toChar() else ' '
                }.joinToString("")
                val lower = ascii.lowercase()

                val arch = listOf("llama", "qwen2", "qwen", "gemma2", "gemma", "phi3", "phi2", "mistral", "deepseek", "starcoder", "codellama", "clip")
                    .firstOrNull { lower.contains("general.architecture") && lower.contains(it) || lower.contains("$it.") }
                    ?: "unknown"

                val hasVision = lower.contains("mmproj") || lower.contains("vision.block_count") ||
                    lower.contains("clip.vision") || file.name.lowercase().contains("vision") ||
                    file.name.lowercase().contains("llava") || file.name.lowercase().contains("qwen2-vl")

                val ctx = Regex("""context_length\D{1,12}(\d{3,6})""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val cleanName = file.nameWithoutExtension.take(48)

                GgufMetadata(
                    isValidGguf = true,
                    formatVersion = version,
                    tensorCount = tensorCount.coerceAtLeast(0L),
                    kvCount = kvCount.coerceAtLeast(0L),
                    architecture = arch,
                    modelName = cleanName,
                    contextLength = ctx,
                    hasVisionSupport = hasVision,
                    quantizationHint = quantHint,
                )
            }
        } catch (e: Exception) {
            GgufMetadata(false, quantizationHint = quantHint, error = e.message ?: "Failed reading GGUF header.")
        }
    }

    private fun extractQuantHint(fileName: String): String {
        val m = Regex("""(?i)(Q[2-8]_[A-Z0-9_]+|F16|F32|BF16|IQ[1-4]_[A-Z]+)""").find(fileName)
        return m?.value?.uppercase() ?: "unknown"
    }
}

object DeviceMemoryMonitor {
    fun snapshot(context: Context): DeviceMemorySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        val total = info.totalMem
        val avail = info.availMem
        val low = info.lowMemory || avail < 700_000_000L
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val isArm64 = abi.contains("arm64", ignoreCase = true)
        val recThreads = (cores / 2).coerceIn(1, 6)
        val recCtx = when {
            total >= 10_000_000_000L && !low -> 4096
            total >= 6_000_000_000L && !low -> 2048
            else -> 1024
        }
        return DeviceMemorySnapshot(
            totalRamBytes = total,
            availableRamBytes = avail,
            isLowMemory = low,
            cpuCores = cores,
            primaryAbi = abi,
            isArm64 = isArm64,
            recommendedThreads = recThreads,
            recommendedContext = recCtx,
        )
    }

    fun estimateModelRamBytes(fileSizeBytes: Long, contextLength: Int): Long {
        val kvOverhead = (contextLength.coerceIn(512, 16384)).toLong() * 120_000L
        val runtimeOverhead = 250_000_000L
        return (fileSizeBytes * 1.15).toLong() + kvOverhead + runtimeOverhead
    }

    fun checkCompatibility(
        metadata: GgufMetadata,
        estimatedRamBytes: Long,
        mem: DeviceMemorySnapshot,
    ): ModelCompatibilityStatus {
        if (!metadata.isValidGguf) return ModelCompatibilityStatus.INVALID_FORMAT
        if (estimatedRamBytes > mem.totalRamBytes * 0.80) return ModelCompatibilityStatus.INSUFFICIENT_RAM
        if (estimatedRamBytes > mem.availableRamBytes * 0.85 || mem.isLowMemory) return ModelCompatibilityStatus.TIGHT_RAM
        return ModelCompatibilityStatus.COMPATIBLE
    }
}

/**
 * Local on-device AI runtime manager supporting GGUF import, integrity verification,
 * RAM compatibility checks, profile management, and native llama-cli execution when installed.
 */
class LocalAiRuntime(
    private val context: Context,
    private val workspace: WorkspaceManager,
) {
    val modelsDir: File = File(workspace.rootDir, "Models").apply { mkdirs() }
    val runtimeBinDir: File = File(modelsDir, "bin").apply { mkdirs() }

    private val activeProcess = AtomicReference<Process?>(null)

    private val _models = MutableStateFlow<List<LocalModelEntry>>(emptyList())
    val models: StateFlow<List<LocalModelEntry>> = _models.asStateFlow()

    private val _memory = MutableStateFlow(DeviceMemoryMonitor.snapshot(context))
    val memory: StateFlow<DeviceMemorySnapshot> = _memory.asStateFlow()

    private val _config = MutableStateFlow(
        LocalInferenceConfig(
            contextLength = _memory.value.recommendedContext,
            cpuThreads = _memory.value.recommendedThreads,
            lowMemoryMode = _memory.value.isLowMemory,
        )
    )
    val config: StateFlow<LocalInferenceConfig> = _config.asStateFlow()

    private val _status = MutableStateFlow(inspectRuntimeStatus())
    val status: StateFlow<LocalRuntimeStatus> = _status.asStateFlow()

    fun refreshMemoryAndModels() {
        val mem = DeviceMemoryMonitor.snapshot(context)
        _memory.value = mem
        val loadedId = _status.value.loadedModelId
        val cfg = _config.value
        val files = modelsDir.listFiles()?.filter { it.isFile && it.extension.equals("gguf", ignoreCase = true) }.orEmpty()
        _models.value = files.map { file ->
            val meta = GgufHeaderParser.parse(file)
            val estRam = DeviceMemoryMonitor.estimateModelRamBytes(file.length(), cfg.contextLength)
            val compat = DeviceMemoryMonitor.checkCompatibility(meta, estRam, mem)
            val profile = inferProfile(file.name, meta)
            LocalModelEntry(
                id = file.name,
                fileName = file.name,
                filePath = file.canonicalPath,
                sizeBytes = file.length(),
                sha256 = quickHash(file),
                profile = profile,
                metadata = meta,
                estimatedRamBytes = estRam,
                compatibility = compat,
                isLoaded = file.name == loadedId,
            )
        }
        _status.value = inspectRuntimeStatus().copy(
            loadedModelId = loadedId,
            loadedModelName = _models.value.firstOrNull { it.id == loadedId }?.metadata?.modelName,
        )
    }

    fun updateConfig(newConfig: LocalInferenceConfig) {
        _config.value = newConfig.copy(
            contextLength = newConfig.contextLength.coerceIn(512, 8192),
            cpuThreads = newConfig.cpuThreads.coerceIn(1, _memory.value.cpuCores),
            maxRamPercent = newConfig.maxRamPercent.coerceIn(25, 85),
        )
        refreshMemoryAndModels()
    }

    suspend fun importModelFromUri(uri: Uri, displayName: String): Result<LocalModelEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val safe = WorkspacePathValidator.sanitizeName(displayName, "model.gguf")
            val finalName = if (safe.endsWith(".gguf", true)) safe else "$safe.gguf"
            val dest = WorkspacePathValidator.resolveSafe(modelsDir, finalName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            } ?: error("Unable to open selected model file.")
            val meta = GgufHeaderParser.parse(dest)
            if (!meta.isValidGguf) {
                dest.delete()
                error(meta.error ?: "Selected file is not a valid GGUF model.")
            }
            refreshMemoryAndModels()
            _models.value.first { it.fileName == finalName }
        }
    }

    fun deleteModel(entry: LocalModelEntry): Boolean {
        if (_status.value.loadedModelId == entry.id) unloadModel()
        val f = File(entry.filePath)
        val ok = WorkspacePathValidator.isInsideRoot(modelsDir, f) && f.delete()
        refreshMemoryAndModels()
        return ok
    }

    fun loadModel(entry: LocalModelEntry): Result<String> {
        val mem = DeviceMemoryMonitor.snapshot(context)
        _memory.value = mem
        if (!entry.metadata.isValidGguf) {
            return Result.failure(IllegalArgumentException(entry.metadata.error ?: "Invalid GGUF model."))
        }
        if (entry.compatibility == ModelCompatibilityStatus.INSUFFICIENT_RAM) {
            return Result.failure(IllegalStateException("Insufficient device RAM to safely load ${entry.fileName}."))
        }
        // Never hold two large models simultaneously on device
        unloadModel()
        _status.updateCompat(loadedId = entry.id, loadedName = entry.metadata.modelName)
        refreshMemoryAndModels()
        val runtime = _status.value
        return if (runtime.nativeBinaryFound) {
            Result.success("Model '${entry.metadata.modelName}' selected for native inference (${runtime.engineLabel}).")
        } else {
            Result.success("Model '${entry.metadata.modelName}' verified (GGUF v${entry.metadata.formatVersion}). Install compatible ARM64 llama-cli binary in Models/bin/ for token streaming.")
        }
    }

    fun unloadModel() {
        stopGeneration()
        _status.value = inspectRuntimeStatus()
        _models.value = _models.value.map { it.copy(isLoaded = false) }
    }

    fun stopGeneration() {
        activeProcess.getAndSet(null)?.destroyForcibly()
        _status.value = _status.value.copy(isGenerating = false)
    }

    fun findNativeBinary(): File? {
        val candidates = listOf(
            File(runtimeBinDir, "llama-cli"),
            File(runtimeBinDir, "main"),
            File(context.applicationInfo.nativeLibraryDir, "libllama_cli.so"),
        )
        return candidates.firstOrNull { it.exists() && it.canExecute() }
    }

    private fun inspectRuntimeStatus(): LocalRuntimeStatus {
        val bin = findNativeBinary()
        return LocalRuntimeStatus(
            nativeBinaryFound = bin != null,
            nativeBinaryPath = bin?.absolutePath,
            engineLabel = if (bin != null) "llama.cpp native (${bin.name})" else "GGUF Manager Ready (No native llama-cli binary)",
        )
    }

    fun streamLocalInference(prompt: String): Flow<String> = flow {
        val current = _status.value
        val model = _models.value.firstOrNull { it.id == current.loadedModelId }
            ?: run {
                emit("[LOCAL RUNTIME] No GGUF model loaded. Import a model or use the offline Project Planner.")
                return@flow
            }
        val bin = findNativeBinary()
        if (bin == null) {
            emit("[NATIVE RUNTIME MISSING] Model '${model.fileName}' is verified on disk, but an executable ARM64 llama-cli binary is not installed at Models/bin/llama-cli.")
            return@flow
        }
        val cfg = _config.value
        _status.value = _status.value.copy(isGenerating = true, lastError = null)
        var proc: Process? = null
        try {
            val pb = ProcessBuilder(
                bin.absolutePath,
                "-m", model.filePath,
                "-c", cfg.contextLength.toString(),
                "-t", cfg.cpuThreads.toString(),
                "-n", "512",
                "--simple-io",
                "-p", prompt,
            )
            pb.redirectErrorStream(true)
            proc = pb.start()
            activeProcess.set(proc)
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                val buf = CharArray(64)
                while (true) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    emit(String(buf, 0, read))
                }
            }
            proc.waitFor()
        } catch (e: OutOfMemoryError) {
            _status.value = _status.value.copy(lastError = "Out of memory during local inference. Unloading model.")
            unloadModel()
            emit("\n[OOM] Device ran out of memory; model unloaded safely.")
        } catch (e: Exception) {
            _status.value = _status.value.copy(lastError = e.message)
            emit("\n[ERROR] ${e.message}")
        } finally {
            activeProcess.compareAndSet(proc, null)
            proc?.destroy()
            _status.value = _status.value.copy(isGenerating = false)
        }
    }.flowOn(Dispatchers.IO)

    private fun inferProfile(name: String, meta: GgufMetadata): LocalModelProfile {
        val lower = name.lowercase()
        return when {
            meta.hasVisionSupport -> LocalModelProfile.VISION
            lower.contains("coder") || lower.contains("code") || lower.contains("star") -> LocalModelProfile.CODING
            lower.contains("r1") || lower.contains("reason") || lower.contains("think") -> LocalModelProfile.REASONING
            else -> LocalModelProfile.FAST
        }
    }

    private fun quickHash(file: File): String {
        return try {
            if (file.length() <= 16_000_000L) {
                WorkspacePathValidator.sha256Hex(file)
            } else {
                // Fast header+size fingerprint for multi-GB models to avoid blocking mobile CPU
                FileInputStream(file).use { fis ->
                    val md = java.security.MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(1024 * 1024)
                    val read = fis.read(buf)
                    if (read > 0) md.update(buf, 0, read)
                    md.update(file.length().toString().toByteArray())
                    md.digest().joinToString("") { "%02x".format(it) }
                }
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun MutableStateFlow<LocalRuntimeStatus>.updateCompat(loadedId: String?, loadedName: String?) {
        value = value.copy(loadedModelId = loadedId, loadedModelName = loadedName)
    }
}
