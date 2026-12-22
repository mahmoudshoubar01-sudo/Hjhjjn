package com.example.core.storage

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.core.model.FileNode
import com.example.core.model.FileSortOrder
import com.example.core.model.StorageBreakdown
import com.example.core.security.WorkspacePathValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.DecimalFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class WorkspaceManager(private val context: Context) {

    val rootDir: File = File(context.filesDir, "CodeForge")
    val projectsDir: File = File(rootDir, "Projects")
    val sdkDir: File = File(rootDir, "SDK")
    val jdkDir: File = File(rootDir, "JDK")
    val gradleDir: File = File(rootDir, "Gradle")
    val librariesDir: File = File(rootDir, "Libraries")
    val templatesDir: File = File(rootDir, "Templates")
    val downloadsDir: File = File(rootDir, "Downloads")
    val buildsDir: File = File(rootDir, "Builds")
    val apkDir: File = File(rootDir, "APK")
    val aabDir: File = File(rootDir, "AAB")
    val backupsDir: File = File(rootDir, "Backups")
    val cacheDir: File = File(rootDir, "Cache")
    val logsDir: File = File(rootDir, "Logs")
    val keystoresDir: File = File(rootDir, "Keystores")

    init {
        ensureDirectoryStructure()
    }

    fun ensureDirectoryStructure() {
        listOf(
            rootDir, projectsDir, sdkDir, jdkDir, gradleDir, librariesDir,
            templatesDir, downloadsDir, buildsDir, apkDir, aabDir,
            backupsDir, cacheDir, logsDir, keystoresDir,
        ).forEach { it.mkdirs() }
    }

    fun projectDir(folderName: String): File =
        WorkspacePathValidator.resolveSafe(projectsDir, folderName)

    suspend fun listChildren(
        projectRoot: File,
        currentDir: File,
        sortOrder: FileSortOrder = FileSortOrder.NAME_ASC,
    ): List<FileNode> = withContext(Dispatchers.IO) {
        if (!WorkspacePathValidator.isInsideRoot(projectRoot, currentDir)) return@withContext emptyList()
        val files = currentDir.listFiles()?.toList().orEmpty()
        val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
        val nodes = files.map { file ->
            val rel = file.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')
            FileNode(
                name = file.name,
                path = file.canonicalPath,
                relativePath = rel,
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isDirectory) 0L else file.length(),
                lastModified = file.lastModified(),
                extension = file.extension.lowercase(),
                childCount = if (file.isDirectory) (file.list()?.size ?: 0) else 0,
            )
        }
        sortNodes(nodes, sortOrder)
    }

    private fun sortNodes(nodes: List<FileNode>, order: FileSortOrder): List<FileNode> {
        val dirComparator = compareByDescending<FileNode> { it.isDirectory }
        val secondary = when (order) {
            FileSortOrder.NAME_ASC -> compareBy<FileNode> { it.name.lowercase() }
            FileSortOrder.NAME_DESC -> compareByDescending<FileNode> { it.name.lowercase() }
            FileSortOrder.MODIFIED_DESC -> compareByDescending<FileNode> { it.lastModified }
            FileSortOrder.SIZE_DESC -> compareByDescending<FileNode> { it.sizeBytes }
            FileSortOrder.TYPE -> compareBy<FileNode>({ it.extension }, { it.name.lowercase() })
        }
        return nodes.sortedWith(dirComparator.then(secondary))
    }

    suspend fun searchFiles(projectRoot: File, query: String): List<FileNode> =
        withContext(Dispatchers.IO) {
            if (query.isBlank() || !projectRoot.exists()) return@withContext emptyList()
            val lower = query.lowercase()
            val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
            projectRoot.walkTopDown()
                .maxDepth(10)
                .filter { it != projectRoot && it.name.lowercase().contains(lower) }
                .take(150)
                .map { file ->
                    FileNode(
                        name = file.name,
                        path = file.canonicalPath,
                        relativePath = file.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/'),
                        isDirectory = file.isDirectory,
                        sizeBytes = if (file.isDirectory) 0L else file.length(),
                        lastModified = file.lastModified(),
                        extension = file.extension.lowercase(),
                        childCount = if (file.isDirectory) (file.list()?.size ?: 0) else 0,
                    )
                }.toList()
        }

    suspend fun searchContent(projectRoot: File, query: String): List<Triple<String, Int, String>> =
        withContext(Dispatchers.IO) {
            if (query.isBlank() || !projectRoot.exists()) return@withContext emptyList()
            val results = mutableListOf<Triple<String, Int, String>>()
            val lower = query.lowercase()
            val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
            projectRoot.walkTopDown()
                .filter { it.isFile && it.length() < 512_000L && isProbablyText(it) }
                .forEach { file ->
                    if (results.size >= 100) return@forEach
                    runCatching {
                        file.useLines { seq ->
                            seq.forEachIndexed { idx, line ->
                                if (results.size < 100 && line.lowercase().contains(lower)) {
                                    val rel = file.canonicalPath.removePrefix(rootPrefix)
                                    results.add(Triple(rel, idx + 1, line.trim().take(120)))
                                }
                            }
                        }
                    }
                }
            results
        }

    suspend fun readText(file: File): String = withContext(Dispatchers.IO) {
        require(WorkspacePathValidator.isInsideRoot(rootDir, file)) {
            "File access outside CodeForge workspace blocked."
        }
        if (!file.exists()) return@withContext ""
        if (file.length() > 2_000_000L) {
            return@withContext file.inputStream().bufferedReader().use { reader ->
                val buf = CharArray(256_000)
                val read = reader.read(buf)
                String(buf, 0, maxOf(0, read)) + "\n\n/* Truncated: file exceeds 2 MB */"
            }
        }
        file.readText(Charsets.UTF_8)
    }

    suspend fun writeText(file: File, content: String, createBackup: Boolean = false): File? =
        withContext(Dispatchers.IO) {
            require(WorkspacePathValidator.isInsideRoot(rootDir, file)) {
                "Write outside CodeForge workspace blocked."
            }
            var backupFile: File? = null
            if (createBackup && file.exists()) {
                backupFile = backupFile(file)
            }
            file.parentFile?.mkdirs()
            file.writeText(content, Charsets.UTF_8)
            backupFile
        }

    suspend fun createDirectory(projectRoot: File, relativePath: String): File =
        withContext(Dispatchers.IO) {
            val target = WorkspacePathValidator.resolveSafe(projectRoot, relativePath)
            target.mkdirs()
            target
        }

    suspend fun createFile(projectRoot: File, relativePath: String, content: String = ""): File =
        withContext(Dispatchers.IO) {
            val target = WorkspacePathValidator.resolveSafe(projectRoot, relativePath)
            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)
            target
        }

    suspend fun renameFile(projectRoot: File, file: File, newName: String): File =
        withContext(Dispatchers.IO) {
            require(WorkspacePathValidator.isInsideRoot(projectRoot, file))
            val sanitized = newName.trim().replace('/', '_').replace('\\', '_')
            require(sanitized.isNotEmpty() && sanitized != "." && sanitized != "..")
            val dest = File(file.parentFile, sanitized)
            require(WorkspacePathValidator.isInsideRoot(projectRoot, dest))
            if (!file.renameTo(dest)) {
                error("Could not rename ${file.name} to $sanitized")
            }
            dest
        }

    suspend fun copyEntry(projectRoot: File, source: File, destDir: File, newName: String? = null): File =
        withContext(Dispatchers.IO) {
            require(WorkspacePathValidator.isInsideRoot(projectRoot, source))
            require(WorkspacePathValidator.isInsideRoot(projectRoot, destDir))
            val name = newName ?: source.name
            val dest = File(destDir, name)
            require(WorkspacePathValidator.isInsideRoot(projectRoot, dest))
            if (source.isDirectory) source.copyRecursively(dest, overwrite = true)
            else source.copyTo(dest, overwrite = true)
            dest
        }

    suspend fun duplicateEntry(projectRoot: File, source: File): File =
        withContext(Dispatchers.IO) {
            val base = source.nameWithoutExtension
            val ext = if (source.extension.isNotEmpty()) ".${source.extension}" else ""
            var idx = 1
            var candidate = File(source.parentFile, "${base}_copy$ext")
            while (candidate.exists()) {
                idx++
                candidate = File(source.parentFile, "${base}_copy$idx$ext")
            }
            copyEntry(projectRoot, source, source.parentFile ?: projectRoot, candidate.name)
        }

    suspend fun moveEntry(projectRoot: File, source: File, destDir: File): File =
        withContext(Dispatchers.IO) {
            val copied = copyEntry(projectRoot, source, destDir)
            deleteRecursively(projectRoot, source)
            copied
        }

    suspend fun deleteRecursively(projectRoot: File, target: File): Boolean =
        withContext(Dispatchers.IO) {
            require(WorkspacePathValidator.isInsideRoot(projectRoot, target)) {
                "Delete outside workspace blocked."
            }
            if (target.isDirectory) target.deleteRecursively() else target.delete()
        }

    fun backupFile(file: File): File {
        val stamp = System.currentTimeMillis()
        val safeName = file.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val backup = File(backupsDir, "${stamp}_$safeName")
        backup.parentFile?.mkdirs()
        file.copyTo(backup, overwrite = true)
        return backup
    }

    suspend fun restoreBackup(backupPath: String, destinationPath: String): Boolean =
        withContext(Dispatchers.IO) {
            val backup = File(backupPath)
            val dest = File(destinationPath)
            if (!backup.exists()) return@withContext false
            if (!WorkspacePathValidator.isInsideRoot(rootDir, dest)) return@withContext false
            dest.parentFile?.mkdirs()
            backup.copyTo(dest, overwrite = true)
            true
        }

    suspend fun backupProjectToZip(projectRoot: File, zipName: String): File =
        withContext(Dispatchers.IO) {
            val safe = WorkspacePathValidator.sanitizeName(zipName, "backup")
            val outZip = File(backupsDir, "${safe}_${System.currentTimeMillis()}.zip")
            FileOutputStream(outZip).use { exportProjectZip(projectRoot, it) }
            outZip
        }

    suspend fun exportProjectZip(projectRoot: File, outputStream: OutputStream) =
        withContext(Dispatchers.IO) {
            val rootPath = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
            ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
                projectRoot.walkTopDown().forEach { file ->
                    if (file == projectRoot) return@forEach
                    val rel = file.canonicalPath.removePrefix(rootPath).replace(File.separatorChar, '/')
                    if (file.isDirectory) {
                        zos.putNextEntry(ZipEntry("$rel/"))
                        zos.closeEntry()
                    } else {
                        zos.putNextEntry(ZipEntry(rel))
                        file.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }

    /**
     * Extracts a ZIP safely with Zip-Slip path traversal blocking and entry count limit.
     */
    suspend fun importZipSafely(inputStream: InputStream, targetDir: File): Int =
        withContext(Dispatchers.IO) {
            targetDir.mkdirs()
            val canonicalTarget = targetDir.canonicalPath.trimEnd(File.separatorChar) + File.separator
            var extractedCount = 0
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    extractedCount++
                    if (extractedCount > 10_000) {
                        error("ZIP exceeds safety limit of 10,000 entries.")
                    }
                    val entryName = entry.name.replace('\\', '/')
                    val outFile = File(targetDir, entryName).canonicalFile
                    if (!outFile.path.startsWith(canonicalTarget) && outFile.path != targetDir.canonicalPath) {
                        error("Blocked Zip-Slip path traversal entry: $entryName")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            val buf = ByteArray(8192)
                            var total = 0L
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > 200_000_000L) {
                                    error("ZIP entry exceeds 200 MB safety limit: $entryName")
                                }
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
            extractedCount
        }

    suspend fun importFileFromUri(uri: Uri, destDir: File, fileName: String): File =
        withContext(Dispatchers.IO) {
            val safe = WorkspacePathValidator.sanitizeName(fileName, "imported_file")
            val dest = WorkspacePathValidator.resolveSafe(destDir, safe)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            } ?: error("Unable to open selected file URI.")
            dest
        }

    suspend fun countFiles(dir: File): Int = withContext(Dispatchers.IO) {
        if (!dir.exists()) return@withContext 0
        dir.walkTopDown().count { it.isFile }
    }

    suspend fun folderSize(dir: File): Long = withContext(Dispatchers.IO) {
        if (!dir.exists()) return@withContext 0L
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    suspend fun storageBreakdown(): StorageBreakdown = withContext(Dispatchers.IO) {
        val stat = StatFs(rootDir.absolutePath)
        StorageBreakdown(
            totalDeviceBytes = stat.totalBytes,
            freeDeviceBytes = stat.availableBytes,
            projectsBytes = folderSize(projectsDir),
            sdkBytes = folderSize(sdkDir),
            jdkBytes = folderSize(jdkDir),
            buildsBytes = folderSize(buildsDir),
            apkBytes = folderSize(apkDir) + folderSize(aabDir),
            backupsBytes = folderSize(backupsDir),
            cacheBytes = folderSize(cacheDir) + folderSize(downloadsDir),
            workspacePath = rootDir.absolutePath,
        )
    }

    suspend fun cleanCache(): Long = withContext(Dispatchers.IO) {
        val freed = folderSize(cacheDir) + folderSize(downloadsDir)
        cacheDir.deleteRecursively()
        downloadsDir.deleteRecursively()
        cacheDir.mkdirs()
        downloadsDir.mkdirs()
        freed
    }

    private fun isProbablyText(file: File): Boolean {
        val textExts = setOf(
            "kt", "kts", "java", "xml", "json", "gradle", "properties", "pro",
            "html", "htm", "css", "js", "ts", "php", "sql", "md", "txt",
            "yml", "yaml", "toml", "sh", "c", "cpp", "h", "hpp", "csv", "gitignore",
        )
        return file.extension.lowercase() in textExts
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB", "TB")
            val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
                .coerceIn(0, units.lastIndex)
            val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
            return DecimalFormat("#,##0.#").format(value) + " " + units[digitGroups]
        }

        fun detectLanguage(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
            "kt" -> "kotlin"
            "kts" -> "gradle"
            "groovy" -> "groovy"
            "java" -> "java"
            "cs" -> "csharp"
            "py" -> "python"
            "xml" -> "xml"
            "json" -> "json"
            "gradle" -> "gradle"
            "html", "htm" -> "html"
            "css" -> "css"
            "js", "mjs" -> "javascript"
            "ts" -> "typescript"
            "php" -> "php"
            "sql" -> "sql"
            "md" -> "markdown"
            "c", "h", "cpp", "hpp" -> "cpp"
            "sh" -> "shell"
            "yml", "yaml" -> "yaml"
            "toml" -> "toml"
            "properties" -> "properties"
            else -> "text"
        }
    }
}
