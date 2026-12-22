package com.example.core.build

import com.example.core.model.BuildDiagnostic
import com.example.core.model.BuildStatus
import com.example.core.model.DiagnosticSeverity
import com.example.core.storage.WorkspaceManager
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class ToolchainReport(
    val javaAvailable: Boolean,
    val javacAvailable: Boolean,
    val gradleAvailable: Boolean,
    val androidJarAvailable: Boolean,
    val aapt2Available: Boolean,
    val d8Available: Boolean,
    val apksignerAvailable: Boolean,
    val canCompileAndroidApk: Boolean,
    val missingComponents: List<String>,
)

data class BuildEvent(
    val line: String,
    val progress: Float? = null,
    val diagnostic: BuildDiagnostic? = null,
    val artifactPath: String? = null,
    val status: BuildStatus? = null,
)

class AndroidBuildEngine(
    private val workspace: WorkspaceManager,
    private val shell: ShellEngine,
) {
    private val activeProcess = AtomicReference<Process?>(null)
    private val cancelRequested = AtomicBoolean(false)

    fun inspectToolchain(): ToolchainReport {
        val javaOk = shell.findBinary("java") != null
        val javacOk = shell.findBinary("javac") != null
        val gradleOk = shell.findBinary("gradle") != null
        val androidJarOk = findAndroidJar() != null
        val aapt2Ok = findBuildTool("aapt2") != null
        val d8Ok = findBuildTool("d8") != null
        val apksignerOk = findBuildTool("apksigner") != null

        val missing = buildList {
            if (!javaOk) add("java (JDK runtime)")
            if (!javacOk) add("javac (JDK compiler)")
            if (!gradleOk) add("gradle (Gradle CLI)")
            if (!androidJarOk) add("android.jar (Android SDK platform)")
            if (!aapt2Ok) add("aapt2 (Android Asset Packaging Tool 2)")
            if (!d8Ok) add("d8 (DEX compiler)")
            if (!apksignerOk) add("apksigner (APK signer)")
        }

        val canCompile = javaOk && javacOk && gradleOk && androidJarOk && aapt2Ok && d8Ok && apksignerOk
        return ToolchainReport(
            javaAvailable = javaOk,
            javacAvailable = javacOk,
            gradleAvailable = gradleOk,
            androidJarAvailable = androidJarOk,
            aapt2Available = aapt2Ok,
            d8Available = d8Ok,
            apksignerAvailable = apksignerOk,
            canCompileAndroidApk = canCompile,
            missingComponents = missing,
        )
    }

    fun cancelBuild() {
        cancelRequested.set(true)
        activeProcess.getAndSet(null)?.destroyForcibly()
    }

    fun runBuildTask(projectRoot: File, task: String): Flow<BuildEvent> = flow {
        cancelRequested.set(false)
        val report = inspectToolchain()
        emit(BuildEvent(line = "[KODO BUILD] Task: $task", progress = 0.05f))
        emit(BuildEvent(line = "[KODO BUILD] Project: ${projectRoot.absolutePath}", progress = 0.08f))

        if (!projectRoot.exists() || !projectRoot.isDirectory) {
            emit(
                BuildEvent(
                    line = "[ERROR] Project directory does not exist: ${projectRoot.absolutePath}",
                    progress = 1f,
                    status = BuildStatus.FAILED,
                )
            )
            return@flow
        }

        val gradleBin = shell.findBinary("gradle")
        if (gradleBin == null || !report.javaAvailable || !report.androidJarAvailable) {
            emit(BuildEvent(line = "[TOOLCHAIN MISSING] Local Android APK compilation cannot run on this device yet.", progress = 0.5f))
            report.missingComponents.forEach { missing ->
                emit(BuildEvent(line = "  - Missing: $missing"))
            }
            emit(
                BuildEvent(
                    line = "Install compatible ARM64 JDK/Gradle/SDK binaries in SDK Manager or build with .github/workflows/android-build.yml.",
                    progress = 1f,
                    status = BuildStatus.BLOCKED_TOOLCHAIN,
                )
            )
            return@flow
        }

        val started = System.currentTimeMillis()
        var process: Process? = null
        var progress = 0.15f
        try {
            val pb = ProcessBuilder(gradleBin.absolutePath, task, "--no-daemon", "--stacktrace")
            pb.directory(projectRoot)
            pb.redirectErrorStream(true)
            pb.environment().putAll(shell.buildEnvironment())
            process = pb.start()
            activeProcess.set(process)

            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (true) {
                    if (cancelRequested.get()) {
                        process.destroyForcibly()
                        emit(BuildEvent(line = "[CANCELLED] Build cancelled by user.", progress = 1f, status = BuildStatus.CANCELLED))
                        return@flow
                    }
                    val line = reader.readLine() ?: break
                    val diag = parseDiagnostic(line, projectRoot)
                    if (line.startsWith("> Task ")) {
                        progress = (progress + 0.06f).coerceAtMost(0.92f)
                    }
                    emit(BuildEvent(line = line, progress = progress, diagnostic = diag))
                }
            }

            val exitCode = process.waitFor()
            val elapsedMs = System.currentTimeMillis() - started
            if (cancelRequested.get()) {
                emit(BuildEvent(line = "[CANCELLED] Build cancelled by user.", progress = 1f, status = BuildStatus.CANCELLED))
                return@flow
            }

            if (exitCode == 0) {
                val apk = projectRoot.walkTopDown()
                    .firstOrNull { it.isFile && (it.extension.equals("apk", true) || it.extension.equals("aab", true)) }
                val destArtifact = apk?.let { source ->
                    runCatching {
                        val copy = File(workspace.buildsDir, source.name)
                        source.copyTo(copy, overwrite = true)
                        copy.absolutePath
                    }.getOrElse { source.absolutePath }
                }
                emit(
                    BuildEvent(
                        line = "[SUCCESS] '$task' completed in ${elapsedMs}ms.${if (destArtifact != null) " Artifact: $destArtifact" else ""}",
                        progress = 1f,
                        artifactPath = destArtifact,
                        status = BuildStatus.SUCCESS,
                    )
                )
            } else {
                emit(
                    BuildEvent(
                        line = "[FAILED] '$task' exited with code $exitCode after ${elapsedMs}ms.",
                        progress = 1f,
                        status = BuildStatus.FAILED,
                    )
                )
            }
        } catch (e: Exception) {
            emit(
                BuildEvent(
                    line = "[FAILED] Build error: ${e.message ?: "unknown exception"}",
                    progress = 1f,
                    status = BuildStatus.FAILED,
                )
            )
        } finally {
            activeProcess.compareAndSet(process, null)
            process?.destroy()
        }
    }.flowOn(Dispatchers.IO)

    private fun findAndroidJar(): File? {
        val platformsDir = File(workspace.sdkDir, "platforms")
        if (!platformsDir.exists() || !platformsDir.isDirectory) return null
        return platformsDir.listFiles()
            ?.filter { it.isDirectory }
            ?.map { File(it, "android.jar") }
            ?.firstOrNull { it.exists() && it.isFile }
    }

    private fun findBuildTool(name: String): File? {
        val direct = shell.findBinary(name)
        if (direct != null) return direct
        val buildToolsDir = File(workspace.sdkDir, "build-tools")
        if (!buildToolsDir.exists() || !buildToolsDir.isDirectory) return null
        return buildToolsDir.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedByDescending { it.name }
            ?.map { File(it, name) }
            ?.firstOrNull { it.exists() && it.canExecute() }
    }

    private fun parseDiagnostic(line: String, projectRoot: File): BuildDiagnostic? {
        // Kotlin/Java compiler diagnostic pattern: e: file:///path/File.kt:12:5 message
        val match = Regex("""^(e|w):\s+(?:file://)?([^\s:]+):(\d+):(\d+)\s+(.+)$""").find(line.trim())
            ?: return null
        val sev = if (match.groupValues[1] == "e") DiagnosticSeverity.ERROR else DiagnosticSeverity.WARNING
        val rawPath = match.groupValues[2]
        val lineNum = match.groupValues[3].toIntOrNull() ?: 1
        val colNum = match.groupValues[4].toIntOrNull() ?: 1
        val msg = match.groupValues[5]
        val file = File(rawPath).let { if (it.isAbsolute) it else File(projectRoot, rawPath) }
        return BuildDiagnostic(
            filePath = file.absolutePath,
            fileName = file.name,
            line = lineNum,
            column = colNum,
            severity = sev,
            message = msg,
        )
    }
}
