package com.example.core.terminal

import com.example.core.security.CommandSafetyGuard
import com.example.core.security.CommandValidationResult
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class ShellOutputEvent(
    val text: String,
    val isError: Boolean = false,
    val isSuccess: Boolean = false,
    val newWorkingDir: String? = null,
    val exitCode: Int? = null,
)

class ShellEngine(private val workspace: WorkspaceManager) {
    private val activeProcess = AtomicReference<Process?>(null)

    fun cancelActiveProcess() {
        activeProcess.getAndSet(null)?.destroyForcibly()
    }

    fun availableToolchains(): Map<String, Boolean> {
        val bins = listOf("sh", "ls", "cat", "grep", "find", "git", "java", "javac", "gradle", "python3")
        return bins.associateWith { findBinary(it) != null }
    }

    fun findBinary(name: String): File? {
        val searchDirs = listOf(
            File(workspace.jdkDir, "bin"),
            File(workspace.gradleDir, "bin"),
            File(workspace.sdkDir, "platform-tools"),
            File(workspace.sdkDir, "cmdline-tools/latest/bin"),
            File("/system/bin"),
            File("/system/xbin"),
            File("/vendor/bin"),
        )
        for (dir in searchDirs) {
            val f = File(dir, name)
            if (f.exists() && f.canExecute()) return f
        }
        return null
    }

    fun buildEnvironment(): Map<String, String> {
        val base = System.getenv().toMutableMap()
        base["CODEFORGE_HOME"] = workspace.rootDir.absolutePath
        base["PROJECTS_DIR"] = workspace.projectsDir.absolutePath
        base["ANDROID_HOME"] = workspace.sdkDir.absolutePath
        base["ANDROID_SDK_ROOT"] = workspace.sdkDir.absolutePath
        base["JAVA_HOME"] = workspace.jdkDir.absolutePath
        val extraPath = listOf(
            File(workspace.jdkDir, "bin").absolutePath,
            File(workspace.gradleDir, "bin").absolutePath,
            File(workspace.sdkDir, "platform-tools").absolutePath,
        ).joinToString(":")
        base["PATH"] = "$extraPath:${base["PATH"] ?: "/system/bin:/system/xbin"}"
        return base
    }

    fun executeCommand(command: String, workingDir: File): Flow<ShellOutputEvent> = flow {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return@flow

        // Built-in help & toolchain report
        if (trimmed == "help" || trimmed == "kodo-info" || trimmed == "codeforge-info") {
            emit(ShellOutputEvent("KODO Shell (non-root Android /system/bin/sh)"))
            emit(ShellOutputEvent("Built-ins: cd <dir>, pwd, env, toolchain, help, clear"))
            emit(ShellOutputEvent("Detected binaries:"))
            availableToolchains().forEach { (bin, ok) ->
                emit(ShellOutputEvent("  ${if (ok) "[✓]" else "[✗]"} $bin", isSuccess = ok, isError = !ok))
            }
            emit(ShellOutputEvent("Note: Gradle/JDK/Git require installing compatible ARM64 binaries in SDK Manager.", exitCode = 0))
            return@flow
        }

        if (trimmed == "toolchain") {
            availableToolchains().forEach { (bin, ok) ->
                val loc = findBinary(bin)?.absolutePath ?: "not installed"
                emit(ShellOutputEvent("${if (ok) "[OK]" else "[MISSING]"} $bin -> $loc", isSuccess = ok, isError = !ok))
            }
            emit(ShellOutputEvent("Done.", exitCode = 0))
            return@flow
        }

        if (trimmed == "env") {
            buildEnvironment().toSortedMap().forEach { (k, v) ->
                if (!k.contains("KEY", true) && !k.contains("TOKEN", true) && !k.contains("PASS", true)) {
                    emit(ShellOutputEvent("$k=$v"))
                }
            }
            emit(ShellOutputEvent("Done.", exitCode = 0))
            return@flow
        }

        if (trimmed == "pwd") {
            emit(ShellOutputEvent(workingDir.canonicalPath, isSuccess = true, exitCode = 0))
            return@flow
        }

        if (trimmed == "cd" || trimmed.startsWith("cd ")) {
            val targetArg = trimmed.removePrefix("cd").trim()
            val target = when {
                targetArg.isEmpty() || targetArg == "~" -> workspace.projectsDir
                targetArg.startsWith("/") -> File(targetArg)
                else -> File(workingDir, targetArg)
            }.canonicalFile
            if (!target.exists() || !target.isDirectory) {
                emit(ShellOutputEvent("cd: no such directory: $targetArg", isError = true, exitCode = 1))
            } else if (!target.canonicalPath.startsWith(workspace.rootDir.canonicalPath)) {
                emit(ShellOutputEvent("cd: restricted to KODO workspace (${workspace.rootDir.name}).", isError = true, exitCode = 1))
            } else {
                emit(ShellOutputEvent(target.canonicalPath, newWorkingDir = target.canonicalPath, exitCode = 0))
            }
            return@flow
        }

        when (val check = CommandSafetyGuard.validate(trimmed)) {
            is CommandValidationResult.Blocked -> {
                emit(ShellOutputEvent(check.reason, isError = true, exitCode = 126))
                return@flow
            }
            CommandValidationResult.Allowed -> Unit
        }

        val shellBin = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "sh"
        var process: Process? = null
        try {
            val pb = ProcessBuilder(shellBin, "-c", trimmed)
            pb.directory(if (workingDir.exists()) workingDir else workspace.rootDir)
            pb.redirectErrorStream(true)
            pb.environment().putAll(buildEnvironment())
            process = pb.start()
            activeProcess.set(process)

            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var lineCount = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    lineCount++
                    if (lineCount > 2000) {
                        emit(ShellOutputEvent("... output truncated at 2000 lines ...", isError = true))
                        process.destroyForcibly()
                        break
                    }
                    emit(ShellOutputEvent(line))
                }
            }

            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                emit(ShellOutputEvent("Command timed out after 30s.", isError = true, exitCode = 124))
            } else {
                val code = process.exitValue()
                emit(
                    ShellOutputEvent(
                        text = if (code == 0) "[exit 0]" else "[exit $code]",
                        isSuccess = code == 0,
                        isError = code != 0,
                        exitCode = code,
                    )
                )
            }
        } catch (e: Exception) {
            emit(ShellOutputEvent("Execution error: ${e.message}", isError = true, exitCode = 1))
        } finally {
            activeProcess.compareAndSet(process, null)
            process?.destroy()
        }
    }.flowOn(Dispatchers.IO)
}
