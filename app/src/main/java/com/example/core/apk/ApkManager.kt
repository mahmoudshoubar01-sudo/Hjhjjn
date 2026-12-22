package com.example.core.apk

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.example.core.model.ApkArtifact
import com.example.core.model.KeystoreProfile
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

class ApkManager(
    private val context: Context,
    private val workspace: WorkspaceManager,
) {
    suspend fun scanArtifacts(): List<ApkArtifact> = withContext(Dispatchers.IO) {
        val files = buildList {
            workspace.apkDir.walkTopDown().filter { it.isFile && it.extension.equals("apk", true) }.forEach { add(it) }
            workspace.aabDir.walkTopDown().filter { it.isFile && it.extension.equals("aab", true) }.forEach { add(it) }
            workspace.projectsDir.walkTopDown()
                .filter { it.isFile && (it.extension.equals("apk", true) || it.extension.equals("aab", true)) }
                .forEach { add(it) }
        }.distinctBy { it.canonicalPath }

        files.map { file -> inspectArtifact(file) }.sortedByDescending { it.lastModified }
    }

    private fun inspectArtifact(file: File): ApkArtifact {
        val isAab = file.extension.equals("aab", true)
        val sha = runCatching { WorkspacePathValidator.sha256Hex(file).take(16) }.getOrDefault("n/a")
        if (isAab) {
            return ApkArtifact(
                name = file.name,
                path = file.absolutePath,
                appName = file.nameWithoutExtension,
                packageId = "Android App Bundle",
                versionName = "—",
                versionCode = 0L,
                minSdk = 0,
                sizeBytes = file.length(),
                lastModified = file.lastModified(),
                sha256 = sha,
                isSigned = hasSignatureEntries(file),
                signingInfo = if (hasSignatureEntries(file)) "META-INF signature present" else "Unsigned bundle",
                isAab = true,
            )
        }

        val pm = context.packageManager
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull()

        val appLabel = info?.applicationInfo?.let { appInfo ->
            appInfo.sourceDir = file.absolutePath
            appInfo.publicSourceDir = file.absolutePath
            runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrNull()
        } ?: file.nameWithoutExtension

        val signed = hasSignatureEntries(file)
        return ApkArtifact(
            name = file.name,
            path = file.absolutePath,
            appName = appLabel,
            packageId = info?.packageName ?: "Invalid/Unparsed APK",
            versionName = info?.versionName ?: "—",
            versionCode = if (info != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
                else @Suppress("DEPRECATION") info.versionCode.toLong()
            } else 0L,
            minSdk = info?.applicationInfo?.minSdkVersion ?: 0,
            sizeBytes = file.length(),
            lastModified = file.lastModified(),
            sha256 = sha,
            isSigned = signed,
            signingInfo = if (signed) "Signed archive (META-INF)" else "Unsigned APK",
            isAab = false,
        )
    }

    private fun hasSignatureEntries(file: File): Boolean {
        return runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name.startsWith("META-INF/") && (name.endsWith(".RSA") || name.endsWith(".EC") || name.endsWith(".DSA"))) {
                        return true
                    }
                }
                false
            }
        }.getOrDefault(false)
    }

    fun installApk(artifact: ApkArtifact): Result<Unit> = runCatching {
        val file = File(artifact.path)
        require(file.exists() && WorkspacePathValidator.isInsideRoot(workspace.rootDir, file))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun shareArtifact(artifact: ApkArtifact): Result<Unit> = runCatching {
        val file = File(artifact.path)
        require(file.exists() && WorkspacePathValidator.isInsideRoot(workspace.rootDir, file))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (artifact.isAab) "application/octet-stream" else "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${artifact.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    suspend fun deleteArtifact(artifact: ApkArtifact): Boolean = withContext(Dispatchers.IO) {
        val file = File(artifact.path)
        if (!WorkspacePathValidator.isInsideRoot(workspace.rootDir, file)) return@withContext false
        file.delete()
    }

    suspend fun listKeystores(): List<KeystoreProfile> = withContext(Dispatchers.IO) {
        workspace.keystoresDir.listFiles()
            ?.filter { it.isFile && (it.extension == "jks" || it.extension == "keystore" || it.extension == "p12") }
            ?.map { f ->
                KeystoreProfile(
                    id = f.name,
                    alias = f.nameWithoutExtension,
                    filePath = f.absolutePath,
                    organization = "User Keystore",
                    createdAt = f.lastModified(),
                    validityYears = 25,
                )
            }
            .orEmpty()
    }
}
