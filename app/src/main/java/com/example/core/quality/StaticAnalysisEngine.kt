package com.example.core.quality

import android.util.Xml
import com.example.core.security.WorkspacePathValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.util.UUID

class StaticAnalysisEngine {

    suspend fun analyzeProject(projectRoot: File): List<QualityIssue> = withContext(Dispatchers.IO) {
        if (!projectRoot.exists()) return@withContext emptyList()
        val issues = mutableListOf<QualityIssue>()
        val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
        fun rel(f: File): String = f.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')

        val files = projectRoot.walkTopDown()
            .filter { it.isFile && !rel(it).startsWith(".git/") && !rel(it).contains("/build/") }
            .toList()

        // Duplicate binary/asset detection via SHA-256
        val hashToPath = mutableMapOf<String, String>()
        files.filter { it.length() in 1024..20_000_000L }.forEach { f ->
            val h = runCatching { WorkspacePathValidator.sha256Hex(f) }.getOrNull() ?: return@forEach
            val prev = hashToPath.putIfAbsent(h, rel(f))
            if (prev != null && f.name != ".gitkeep") {
                issues.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.PERFORMANCE,
                        severity = IssueSeverity.INFO,
                        ruleId = "PERF_DUPLICATE_FILE",
                        title = "Duplicate file content",
                        message = "${rel(f)} has identical content to $prev.",
                        filePath = f.canonicalPath,
                        relativePath = rel(f),
                    )
                )
            }
        }

        // Large asset check
        files.filter { it.length() > 500_000L }.forEach { f ->
            issues.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.PERFORMANCE,
                    severity = IssueSeverity.WARNING,
                    ruleId = "PERF_LARGE_ASSET",
                    title = "Large file (${f.length() / 1024} KB)",
                    message = "Consider compressing or lazy-loading large assets to reduce APK size and memory pressure.",
                    filePath = f.canonicalPath,
                    relativePath = rel(f),
                )
            )
        }

        val depVersions = mutableMapOf<String, MutableSet<String>>()

        files.forEach { file ->
            if (file.length() > 1_000_000L) return@forEach
            val ext = file.extension.lowercase()
            val relPath = rel(file)
            val content = runCatching { file.readText() }.getOrNull() ?: return@forEach

            when {
                ext == "kt" -> analyzeKotlin(file, relPath, content, issues)
                ext == "java" -> analyzeJava(file, relPath, content, issues)
                ext == "xml" -> analyzeXml(file, relPath, content, issues)
                file.name.endsWith(".gradle") || file.name.endsWith(".gradle.kts") ->
                    analyzeGradle(file, relPath, content, issues, depVersions)
            }
            if (ext in setOf("kt", "java", "xml", "gradle", "kts", "properties", "json", "php", "js")) {
                SecurityScanner.scanFile(file, relPath, content, issues)
            }
        }

        // Dependency version conflict detection
        depVersions.forEach { (ga, versions) ->
            if (versions.size > 1) {
                issues.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.DEPENDENCY,
                        severity = IssueSeverity.WARNING,
                        ruleId = "DEP_VERSION_CONFLICT",
                        title = "Version conflict for $ga",
                        message = "Multiple versions declared across Gradle files: ${versions.joinToString(", ")}.",
                        filePath = projectRoot.canonicalPath,
                        relativePath = "build.gradle.kts",
                    )
                )
            }
        }

        issues.sortedByDescending { it.severity.rank }
    }

    private fun analyzeKotlin(file: File, relPath: String, content: String, out: MutableList<QualityIssue>) {
        checkBalancedDelimiters(file, relPath, content, IssueCategory.KOTLIN, out)
        val lines = content.lines()
        lines.forEachIndexed { idx, raw ->
            val line = raw.substringBefore("//")
            val lineNo = idx + 1
            if (line.contains("!!")) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.KOTLIN,
                        severity = IssueSeverity.WARNING,
                        ruleId = "KT_FORCE_UNWRAP",
                        title = "Force-unwrap operator (!!) detected",
                        message = "Unsafe null assertion can throw NullPointerException at runtime. Prefer safe call (?.) or Elvis (?:).",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (line.contains("GlobalScope.")) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.KOTLIN,
                        severity = IssueSeverity.WARNING,
                        ruleId = "KT_GLOBAL_SCOPE",
                        title = "GlobalScope coroutine usage",
                        message = "GlobalScope leaks coroutines beyond component lifecycles. Use viewModelScope or lifecycleScope.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (line.contains("Thread.sleep(")) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.PERFORMANCE,
                        severity = IssueSeverity.WARNING,
                        ruleId = "PERF_THREAD_SLEEP",
                        title = "Blocking Thread.sleep() call",
                        message = "Prefer kotlinx.coroutines.delay() inside coroutines to avoid freezing threads or ANRs.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (Regex("""\b(AsyncTask|ProgressDialog|startActivityForResult)\b""").containsMatchIn(line)) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.KOTLIN,
                        severity = IssueSeverity.WARNING,
                        ruleId = "KT_DEPRECATED_API",
                        title = "Deprecated Android API usage",
                        message = "Detected legacy API (AsyncTask / ProgressDialog / startActivityForResult). Use coroutines or Activity Result API.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (line.contains("runBlocking")) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.PERFORMANCE,
                        severity = IssueSeverity.WARNING,
                        ruleId = "KT_RUN_BLOCKING",
                        title = "runBlocking blocks caller thread",
                        message = "Avoid runBlocking in app/UI code to prevent ANRs. Use suspend functions or lifecycleScope/viewModelScope.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (Regex("""(rawQuery|execSQL)\s*\([^)]*\+""").containsMatchIn(line)) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.DATABASE_API,
                        severity = IssueSeverity.CRITICAL,
                        ruleId = "DB_SQL_CONCAT",
                        title = "SQL string concatenation injection risk",
                        message = "Concatenating variables directly into rawQuery/execSQL risks SQL injection. Use bound ? parameters.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                        masvsRef = "MASVS-STORAGE-1",
                    )
                )
            }
            if (Regex("""onClick\s*=\s*\{\s*\}""").containsMatchIn(line)) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.LOGIC_QUALITY,
                        severity = IssueSeverity.INFO,
                        ruleId = "UI_EMPTY_ONCLICK",
                        title = "Empty onClick handler",
                        message = "Button or clickable surface has an empty click callback (possible dead-end UI control).",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (line.contains("OkHttpClient()") && !content.contains("Timeout")) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.DATABASE_API,
                        severity = IssueSeverity.WARNING,
                        ruleId = "NET_NO_TIMEOUT",
                        title = "OkHttpClient without explicit timeout",
                        message = "Configure connectTimeout/readTimeout on OkHttpClient.Builder for resilient networking.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
        }
    }

    private fun analyzeJava(file: File, relPath: String, content: String, out: MutableList<QualityIssue>) {
        checkBalancedDelimiters(file, relPath, content, IssueCategory.JAVA, out)
        val lines = content.lines()
        lines.forEachIndexed { idx, line ->
            val lineNo = idx + 1
            if (Regex("""catch\s*\([^)]+\)\s*\{\s*\}""").containsMatchIn(line)) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.JAVA,
                        severity = IssueSeverity.WARNING,
                        ruleId = "JAVA_EMPTY_CATCH",
                        title = "Empty catch block swallows exception",
                        message = "Log or rethrow caught exceptions to prevent silent failures.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
            if (line.contains("new Thread(")) {
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.JAVA,
                        severity = IssueSeverity.INFO,
                        ruleId = "JAVA_RAW_THREAD",
                        title = "Manual Thread creation",
                        message = "Prefer Executors or structured concurrency for bounded thread management.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
        }
    }

    private fun analyzeXml(file: File, relPath: String, content: String, out: MutableList<QualityIssue>) {
        // Real XmlPullParser validation (reports exact line/column on malformed XML)
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(content))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                event = parser.next()
            }
        }.onFailure { err ->
            val line = Regex("""line:(\d+)""").find(err.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 1
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.XML,
                    severity = IssueSeverity.ERROR,
                    ruleId = "XML_MALFORMED",
                    title = "Malformed XML syntax",
                    message = err.message?.take(180) ?: "XML parser error",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    line = line,
                    isRootCause = true,
                )
            )
            return
        }

        if (relPath.contains("/res/layout/")) {
            val widgetRegex = Regex("""<(TextView|Button|EditText|ImageView|ImageButton|LinearLayout|FrameLayout)\b([^>]*?)/?>""")
            widgetRegex.findAll(content).forEach { m ->
                val tag = m.groupValues[1]
                val attrs = m.groupValues[2]
                val lineNo = content.substring(0, m.range.first).count { it == '\n' } + 1

                if (!attrs.contains("android:layout_width") || !attrs.contains("android:layout_height")) {
                    out.add(
                        QualityIssue(
                            id = UUID.randomUUID().toString(),
                            category = IssueCategory.XML,
                            severity = IssueSeverity.ERROR,
                            ruleId = "XML_MISSING_LAYOUT_DIM",
                            title = "$tag missing layout_width/height",
                            message = "Android layouts require both android:layout_width and android:layout_height.",
                            filePath = file.canonicalPath,
                            relativePath = relPath,
                            line = lineNo,
                            autoRepairable = true,
                        )
                    )
                }
                if ((tag == "ImageView" || tag == "ImageButton") && !attrs.contains("android:contentDescription")) {
                    out.add(
                        QualityIssue(
                            id = UUID.randomUUID().toString(),
                            category = IssueCategory.VISUAL_A11Y,
                            severity = IssueSeverity.WARNING,
                            ruleId = "A11Y_MISSING_CONTENT_DESC",
                            title = "$tag missing contentDescription",
                            message = "Add android:contentDescription for screen reader (TalkBack) accessibility.",
                            filePath = file.canonicalPath,
                            relativePath = relPath,
                            line = lineNo,
                            autoRepairable = true,
                        )
                    )
                }
                if (attrs.contains("layout_marginLeft") || attrs.contains("layout_marginRight") ||
                    attrs.contains("paddingLeft") || attrs.contains("paddingRight")
                ) {
                    out.add(
                        QualityIssue(
                            id = UUID.randomUUID().toString(),
                            category = IssueCategory.VISUAL_A11Y,
                            severity = IssueSeverity.WARNING,
                            ruleId = "XML_RTL_START_END",
                            title = "Non-RTL directional attribute on $tag",
                            message = "Use Start/End attributes instead of Left/Right for Arabic/RTL layout support.",
                            filePath = file.canonicalPath,
                            relativePath = relPath,
                            line = lineNo,
                            autoRepairable = true,
                        )
                    )
                }
                if (Regex("""\b\d+px\b""").containsMatchIn(attrs)) {
                    out.add(
                        QualityIssue(
                            id = UUID.randomUUID().toString(),
                            category = IssueCategory.VISUAL_A11Y,
                            severity = IssueSeverity.WARNING,
                            ruleId = "XML_HARDCODED_PX",
                            title = "Hardcoded 'px' dimension in $tag",
                            message = "Use 'dp' for layout dimensions and 'sp' for text sizes.",
                            filePath = file.canonicalPath,
                            relativePath = relPath,
                            line = lineNo,
                        )
                    )
                }
            }
        }
    }

    private fun analyzeGradle(
        file: File,
        relPath: String,
        content: String,
        out: MutableList<QualityIssue>,
        depVersions: MutableMap<String, MutableSet<String>>,
    ) {
        checkBalancedDelimiters(file, relPath, content, IssueCategory.GRADLE, out)
        Regex("""["']([a-zA-Z0-9._-]+:[a-zA-Z0-9._-]+):([0-9][^"']*)["']""").findAll(content).forEach { m ->
            val ga = m.groupValues[1]
            val ver = m.groupValues[2]
            depVersions.getOrPut(ga) { mutableSetOf() }.add(ver)
            if (ver.contains("+")) {
                val lineNo = content.substring(0, m.range.first).count { it == '\n' } + 1
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.DEPENDENCY,
                        severity = IssueSeverity.WARNING,
                        ruleId = "GRADLE_DYNAMIC_VERSION",
                        title = "Dynamic dependency version ($ga:$ver)",
                        message = "Dynamic '+' versions break build reproducibility. Pin an explicit version.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                    )
                )
            }
        }
    }

    private fun checkBalancedDelimiters(
        file: File,
        relPath: String,
        content: String,
        category: IssueCategory,
        out: MutableList<QualityIssue>,
    ) {
        var braces = 0
        var parens = 0
        var firstBraceLine = 1
        var firstParenLine = 1
        content.lines().forEachIndexed { idx, raw ->
            val line = raw.substringBefore("//")
            var inStr = false
            var quote = ' '
            for (ch in line) {
                if (inStr) {
                    if (ch == quote) inStr = false
                    continue
                }
                if (ch == '"' || ch == '\'') {
                    inStr = true
                    quote = ch
                    continue
                }
                when (ch) {
                    '{' -> {
                        if (braces == 0) firstBraceLine = idx + 1
                        braces++
                    }
                    '}' -> braces--
                    '(' -> {
                        if (parens == 0) firstParenLine = idx + 1
                        parens++
                    }
                    ')' -> parens--
                }
            }
        }
        if (braces != 0) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = category,
                    severity = IssueSeverity.ERROR,
                    ruleId = "SYNTAX_UNBALANCED_BRACE",
                    title = if (braces > 0) "Unclosed '{' ($braces missing '}')" else "Unexpected extra '}'",
                    message = "Curly brace mismatch will cause compilation failure.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    line = firstBraceLine,
                    isRootCause = true,
                    autoRepairable = braces > 0,
                )
            )
        }
        if (parens != 0) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = category,
                    severity = IssueSeverity.ERROR,
                    ruleId = "SYNTAX_UNBALANCED_PAREN",
                    title = if (parens > 0) "Unclosed '(' ($parens missing ')')" else "Unexpected extra ')'",
                    message = "Parenthesis mismatch will cause compilation failure.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    line = firstParenLine,
                    isRootCause = true,
                )
            )
        }
    }
}

object SecurityScanner {
    private val secretPatterns = listOf(
        Triple(Regex("""AIza[0-9A-Za-z\-_]{35}"""), "SEC_HARDCODED_GCP_KEY", "MASVS-STORAGE-1"),
        Triple(Regex("""sk-[0-9A-Za-z]{20,}"""), "SEC_HARDCODED_OPENAI_KEY", "MASVS-STORAGE-1"),
        Triple(Regex("""ghp_[0-9A-Za-z]{30,}"""), "SEC_HARDCODED_GITHUB_TOKEN", "MASVS-STORAGE-1"),
        Triple(Regex("""(?i)password\s*=\s*"[^"]{4,}" """.trim()), "SEC_HARDCODED_PASSWORD", "MASVS-STORAGE-1"),
    )

    fun scanFile(file: File, relPath: String, content: String, out: MutableList<QualityIssue>) {
        secretPatterns.forEach { (regex, ruleId, masvs) ->
            regex.find(content)?.let { m ->
                val lineNo = content.substring(0, m.range.first).count { it == '\n' } + 1
                out.add(
                    QualityIssue(
                        id = UUID.randomUUID().toString(),
                        category = IssueCategory.SECURITY,
                        severity = IssueSeverity.CRITICAL,
                        ruleId = ruleId,
                        title = "Potential hardcoded secret ($masvs)",
                        message = "Move API keys and passwords into secure Android Keystore or BuildConfig / environment secrets.",
                        filePath = file.canonicalPath,
                        relativePath = relPath,
                        line = lineNo,
                        masvsRef = masvs,
                    )
                )
            }
        }
        if (content.contains("""usesCleartextTraffic="true"""")) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.SECURITY,
                    severity = IssueSeverity.CRITICAL,
                    ruleId = "SEC_CLEARTEXT_TRAFFIC",
                    title = "Cleartext HTTP traffic enabled (MASVS-NETWORK-1)",
                    message = "Remove android:usesCleartextTraffic=\"true\" and enforce HTTPS TLS.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    autoRepairable = true,
                    masvsRef = "MASVS-NETWORK-1",
                )
            )
        }
        if (Regex("""\b(MD5|SHA-1|DES|AES/ECB)\b""").containsMatchIn(content)) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.SECURITY,
                    severity = IssueSeverity.WARNING,
                    ruleId = "SEC_WEAK_CRYPTO",
                    title = "Weak cryptographic primitive (MASVS-CRYPTO-1)",
                    message = "Avoid MD5, SHA-1, DES, or AES/ECB. Use SHA-256 and AES/GCM/NoPadding.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    masvsRef = "MASVS-CRYPTO-1",
                )
            )
        }
        if (content.contains("MODE_WORLD_READABLE") || content.contains("MODE_WORLD_WRITEABLE")) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.SECURITY,
                    severity = IssueSeverity.CRITICAL,
                    ruleId = "SEC_WORLD_ACCESS",
                    title = "World-readable/writable storage mode (MASVS-STORAGE-2)",
                    message = "Use MODE_PRIVATE for app storage.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    masvsRef = "MASVS-STORAGE-2",
                )
            )
        }
        if (content.contains("addJavascriptInterface")) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.SECURITY,
                    severity = IssueSeverity.WARNING,
                    ruleId = "SEC_WEBVIEW_JS_BRIDGE",
                    title = "WebView JavaScript bridge detected (MASVS-PLATFORM-2)",
                    message = "Audit exposed JS interfaces and restrict origins to prevent untrusted code execution.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    masvsRef = "MASVS-PLATFORM-2",
                )
            )
        }
        if (content.contains("READ_EXTERNAL_STORAGE") || content.contains("READ_MEDIA_IMAGES")) {
            out.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.SECURITY,
                    severity = IssueSeverity.WARNING,
                    ruleId = "SEC_BROAD_STORAGE_PERM",
                    title = "Broad storage permission declared (MASVS-PLATFORM-1)",
                    message = "Prefer the zero-permission Android Photo Picker or Storage Access Framework.",
                    filePath = file.canonicalPath,
                    relativePath = relPath,
                    masvsRef = "MASVS-PLATFORM-1",
                )
            )
        }
    }
}
