package com.example.core.sdk

import android.os.Build
import com.example.core.model.SdkComponent
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class DownloadProgress(
    val componentId: String,
    val progress: Float?,
    val message: String,
    val completed: Boolean = false,
    val error: Boolean = false,
)

class SdkManager(private val workspace: WorkspaceManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun deviceAbi(): String = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

    fun catalog(acceptedLicenses: Set<String>): List<SdkComponent> {
        val abi = deviceAbi()
        val raw = listOf(
            SdkComponent(
                id = "openjdk-17",
                name = "OpenJDK 17 Runtime (ARM64/Mobile)",
                category = "JDK",
                version = "17.0.14",
                sizeLabel = "~180 MB",
                relativeDir = "JDK/openjdk-17",
                downloadUrl = null,
                licenseName = "GPL-2.0-with-Classpath-Exception",
                statusNote = "Device ABI: $abi. Import compatible Termux/ARM64 JDK archive into CodeForge/JDK/openjdk-17.",
            ),
            SdkComponent(
                id = "android-platform-35",
                name = "Android SDK Platform 35 (android.jar)",
                category = "SDK Platform",
                version = "API 35 (r2)",
                sizeLabel = "~64 MB",
                relativeDir = "SDK/platforms/android-35",
                downloadUrl = "https://dl.google.com/android/repository/platform-35_r02.zip",
                licenseName = "Android SDK License",
                statusNote = "Provides official android.jar stubs and resource definitions.",
            ),
            SdkComponent(
                id = "build-tools-35",
                name = "Android Build Tools (aapt2, d8, apksigner)",
                category = "Build Tools",
                version = "35.0.1",
                sizeLabel = "~58 MB",
                relativeDir = "SDK/build-tools/35.0.1",
                downloadUrl = null,
                licenseName = "Android SDK License",
                statusNote = "Requires Android $abi native aapt2 binary (desktop ZIPs contain x86_64 binaries).",
            ),
            SdkComponent(
                id = "gradle-8-13",
                name = "Gradle Distribution (bin)",
                category = "Build System",
                version = "8.13",
                sizeLabel = "~136 MB",
                relativeDir = "Gradle/gradle-8.13",
                downloadUrl = "https://services.gradle.org/distributions/gradle-8.13-bin.zip",
                licenseName = "Apache-2.0",
                statusNote = "Platform-independent JVM build tool (requires compatible JDK installed).",
            ),
            SdkComponent(
                id = "kotlin-compiler-2-1",
                name = "Kotlin Command-Line Compiler",
                category = "Compiler",
                version = "2.1.20",
                sizeLabel = "~74 MB",
                relativeDir = "SDK/kotlinc-2.1.20",
                downloadUrl = "https://github.com/JetBrains/kotlin/releases/download/v2.1.20/kotlin-compiler-2.1.20.zip",
                licenseName = "Apache-2.0",
                statusNote = "Runs on installed JVM; supports Kotlin JVM compilation.",
            ),
            SdkComponent(
                id = "ndk-clang",
                name = "NDK / Clang Toolchain (Optional C/C++)",
                category = "NDK",
                version = "27.2",
                sizeLabel = "~420 MB",
                relativeDir = "SDK/ndk/27.2",
                downloadUrl = null,
                licenseName = "Apache-2.0 / NCSA",
                statusNote = "Optional for C/C++ projects. Not downloaded on first launch.",
            ),
        )
        return raw.map { comp ->
            val targetDir = File(workspace.rootDir, comp.relativeDir)
            val installed = targetDir.exists() && (targetDir.list()?.isNotEmpty() == true)
            val bytes = if (installed) targetDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
            comp.copy(
                licenseAccepted = comp.licenseName in acceptedLicenses,
                isInstalled = installed,
                installedSizeBytes = bytes,
            )
        }
    }

    fun installComponent(component: SdkComponent): Flow<DownloadProgress> = flow {
        val url = component.downloadUrl
        if (url.isNullOrBlank()) {
            emit(
                DownloadProgress(
                    componentId = component.id,
                    progress = null,
                    message = component.statusNote.ifBlank {
                        "Manual import required for ${deviceAbi()} compatible binary."
                    },
                    completed = true,
                    error = true,
                )
            )
            return@flow
        }

        val zipFile = File(workspace.downloadsDir, "${component.id}.zip")
        val targetDir = File(workspace.rootDir, component.relativeDir)
        emit(DownloadProgress(component.id, 0.02f, "Connecting to ${url.substringAfter("://").substringBefore('/')}…"))

        try {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit(
                        DownloadProgress(
                            componentId = component.id,
                            progress = null,
                            message = "Download failed: HTTP ${resp.code}",
                            completed = true,
                            error = true,
                        )
                    )
                    return@flow
                }
                val body = resp.body ?: error("Empty download response")
                val total = body.contentLength()
                var downloaded = 0L
                FileOutputStream(zipFile).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                val pct = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.85f)
                                emit(
                                    DownloadProgress(
                                        component.id,
                                        pct,
                                        "Downloading ${WorkspaceManager.formatBytes(downloaded)} / ${WorkspaceManager.formatBytes(total)}",
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (component.expectedSha256 != null) {
                val actual = WorkspacePathValidator.sha256Hex(zipFile)
                if (!actual.equals(component.expectedSha256, ignoreCase = true)) {
                    zipFile.delete()
                    error("SHA-256 checksum mismatch!")
                }
            }

            emit(DownloadProgress(component.id, 0.9f, "Extracting safely (Zip-Slip protected)…"))
            targetDir.mkdirs()
            zipFile.inputStream().use { workspace.importZipSafely(it, targetDir) }
            zipFile.delete()

            emit(
                DownloadProgress(
                    componentId = component.id,
                    progress = 1f,
                    message = "${component.name} installed successfully.",
                    completed = true,
                    error = false,
                )
            )
        } catch (e: Exception) {
            zipFile.delete()
            emit(
                DownloadProgress(
                    componentId = component.id,
                    progress = null,
                    message = "Install error: ${e.message}",
                    completed = true,
                    error = true,
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    suspend fun removeComponent(component: SdkComponent): Boolean = withContext(Dispatchers.IO) {
        val dir = File(workspace.rootDir, component.relativeDir)
        if (!WorkspacePathValidator.isInsideRoot(workspace.rootDir, dir)) return@withContext false
        if (dir.exists()) dir.deleteRecursively() else false
    }
}
