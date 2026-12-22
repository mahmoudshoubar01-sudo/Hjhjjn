package com.example.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object WorkspacePathValidator {
    private val forbiddenSegments = setOf("..", "\u0000")

    fun resolveSafe(workspaceRoot: File, relativePath: String): File {
        val cleaned = relativePath.trim().replace('\\', '/').trimStart('/')
        require(cleaned.isNotEmpty()) { "Path must not be empty." }
        require(cleaned.none { it == '\u0000' }) { "Null byte in path is forbidden." }
        val segments = cleaned.split('/').filter { it.isNotEmpty() }
        require(segments.none { it in forbiddenSegments }) {
            "Path traversal segment rejected: $relativePath"
        }
        val canonicalRoot = workspaceRoot.canonicalFile
        val candidate = File(canonicalRoot, segments.joinToString(File.separator)).canonicalFile
        val rootPath = canonicalRoot.path.trimEnd(File.separatorChar) + File.separator
        require(candidate.path == canonicalRoot.path || candidate.path.startsWith(rootPath)) {
            "Access outside workspace root is blocked: $relativePath"
        }
        return candidate
    }

    fun isInsideRoot(workspaceRoot: File, target: File): Boolean {
        return try {
            val rootPath = workspaceRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
            val targetPath = target.canonicalPath
            targetPath == workspaceRoot.canonicalPath || targetPath.startsWith(rootPath)
        } catch (_: Exception) {
            false
        }
    }

    fun sanitizeName(raw: String, fallback: String = "Project"): String {
        val sanitized = raw.trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_', '-')
            .take(60)
        return sanitized.ifEmpty { fallback }
    }

    fun sanitizePackageName(raw: String): String {
        val parts = raw.lowercase()
            .replace(Regex("[^a-z0-9.]"), "")
            .split('.')
            .filter { it.isNotEmpty() }
            .map { part -> if (part.first().isDigit()) "p$part" else part }
        return if (parts.size >= 2) parts.joinToString(".") else "com.example.forgeapp"
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

sealed class CommandValidationResult {
    data object Allowed : CommandValidationResult()
    data class Blocked(val reason: String) : CommandValidationResult()
}

object CommandSafetyGuard {
    private val blockedPatterns = listOf(
        Regex("""(^|\s)su(\s|$)"""),
        Regex("""(^|\s)sudo(\s|$)"""),
        Regex("""rm\s+-[a-zA-Z]*r[a-zA-Z]*f?\s+(/|/\*|${'$'}HOME|~)(\s|$)"""),
        Regex("""mkfs\."""),
        Regex("""dd\s+if=/dev/"""),
        Regex(""":\(\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;"""),
        Regex("""chmod\s+-R\s+777\s+/(\s|$)"""),
        Regex("""/system/bin/reboot|(^|\s)reboot(\s|$)"""),
    )

    fun validate(command: String): CommandValidationResult {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return CommandValidationResult.Blocked("Empty command.")
        if (trimmed.length > 4096) return CommandValidationResult.Blocked("Command exceeds 4096 chars.")
        for (pattern in blockedPatterns) {
            if (pattern.containsMatchIn(trimmed)) {
                return CommandValidationResult.Blocked(
                    "Blocked unsafe command pattern by CodeForge Security Policy."
                )
            }
        }
        return CommandValidationResult.Allowed
    }
}

/**
 * Hardware-backed Android Keystore AES-GCM secret storage for optional user API keys
 * and keystore credentials. Passwords/keys are never written to logs or plaintext files.
 */
class SecureCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun putSecret(name: String, value: String) {
        if (value.isBlank()) {
            prefs.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(name, encoded).apply()
    }

    fun getSecret(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return try {
            val parts = stored.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun hasSecret(name: String): Boolean = !getSecret(name).isNullOrBlank()

    fun removeSecret(name: String) {
        prefs.edit().remove(name).apply()
    }

    companion object {
        private const val PREFS_NAME = "codeforge_secure_creds"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "codeforge_master_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        const val KEY_GEMINI_API = "gemini_api_key"
        const val KEY_OPENAI_API = "openai_api_key"
        const val KEY_GITHUB_TOKEN = "github_token"
    }
}
