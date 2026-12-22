package com.example.core.git

import com.example.core.model.GitCommit
import com.example.core.model.GitRepoStatus
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withContext
import java.io.File

class GitManager(private val shell: ShellEngine) {

    suspend fun inspectRepository(projectRoot: File): GitRepoStatus = withContext(Dispatchers.IO) {
        val gitDir = File(projectRoot, ".git")
        val hasGitBin = shell.findBinary("git") != null
        if (!gitDir.exists() || !gitDir.isDirectory) {
            return@withContext GitRepoStatus(
                isRepo = false,
                gitBinaryAvailable = hasGitBin,
            )
        }

        val headText = runCatching { File(gitDir, "HEAD").readText().trim() }.getOrDefault("")
        val currentBranch = if (headText.startsWith("ref: refs/heads/")) {
            headText.removePrefix("ref: refs/heads/")
        } else {
            headText.take(8).ifEmpty { "detached" }
        }

        val branches = File(gitDir, "refs/heads").listFiles()
            ?.filter { it.isFile }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()
            .ifEmpty { listOf(currentBranch) }

        val configText = runCatching { File(gitDir, "config").readText() }.getOrDefault("")
        val remoteUrl = Regex("""url\s*=\s*(.+)""").find(configText)?.groupValues?.get(1)?.trim().orEmpty()

        val commits = parseHeadLog(File(gitDir, "logs/HEAD"))

        val rawStatus = if (hasGitBin) {
            shell.executeCommand("git status --short", projectRoot).toList().joinToString("\n") { it.text }
        } else {
            "Pure-Kotlin .git inspector active. Install git binary for clone/commit/push/pull."
        }

        GitRepoStatus(
            isRepo = true,
            currentBranch = currentBranch,
            branches = branches,
            remoteUrl = remoteUrl,
            commits = commits,
            gitBinaryAvailable = hasGitBin,
            rawStatus = rawStatus,
        )
    }

    suspend fun initRepository(projectRoot: File): String = withContext(Dispatchers.IO) {
        val gitDir = File(projectRoot, ".git")
        if (gitDir.exists()) return@withContext "Repository already initialized."
        File(gitDir, "objects").mkdirs()
        File(gitDir, "refs/heads").mkdirs()
        File(gitDir, "refs/tags").mkdirs()
        File(gitDir, "HEAD").writeText("ref: refs/heads/main\n")
        File(gitDir, "config").writeText(
            """
            [core]
            	repositoryformatversion = 0
            	filemode = true
            	bare = false
            """.trimIndent() + "\n"
        )
        "Initialized empty Git repository on branch 'main'."
    }

    suspend fun runGitCommand(projectRoot: File, command: String): String = withContext(Dispatchers.IO) {
        if (shell.findBinary("git") == null) {
            return@withContext "git binary not installed on this device. Pure-Kotlin inspection & 'git init' are supported."
        }
        shell.executeCommand(command, projectRoot).toList().joinToString("\n") { it.text }
    }

    private fun parseHeadLog(logFile: File): List<GitCommit> {
        if (!logFile.exists()) return emptyList()
        return runCatching {
            logFile.readLines()
                .reversed()
                .take(30)
                .mapNotNull { line ->
                    val parts = line.split('\t', limit = 2)
                    val meta = parts.getOrNull(0)?.split(' ') ?: return@mapNotNull null
                    if (meta.size < 4) return@mapNotNull null
                    GitCommit(
                        hash = meta[1].take(8),
                        author = meta[2],
                        timestamp = meta.getOrNull(4).orEmpty(),
                        message = parts.getOrNull(1)?.trim().orEmpty(),
                    )
                }
        }.getOrDefault(emptyList())
    }
}
