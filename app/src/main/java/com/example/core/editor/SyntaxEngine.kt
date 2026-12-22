package com.example.core.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.core.model.BuildDiagnostic
import com.example.core.model.DiagnosticSeverity
import com.example.ui.theme.SyntaxPalette
import org.json.JSONArray
import org.json.JSONObject

object SyntaxHighlighter {

    private val kotlinKeywords = setOf(
        "package", "import", "class", "interface", "object", "fun", "val", "var", "const",
        "override", "open", "abstract", "sealed", "data", "enum", "private", "protected",
        "public", "internal", "companion", "if", "else", "when", "for", "while", "do",
        "return", "break", "continue", "try", "catch", "finally", "throw", "in", "is",
        "as", "true", "false", "null", "this", "super", "suspend", "inline", "by", "lateinit",
    )

    private val javaKeywords = setOf(
        "package", "import", "class", "interface", "extends", "implements", "public",
        "private", "protected", "static", "final", "void", "int", "long", "double", "float",
        "boolean", "char", "byte", "short", "new", "return", "if", "else", "switch", "case",
        "for", "while", "do", "try", "catch", "finally", "throw", "throws", "true", "false",
        "null", "this", "super", "abstract",
    )

    private val webPhpKeywords = setOf(
        "function", "const", "let", "var", "return", "if", "else", "elseif", "foreach",
        "for", "while", "echo", "require_once", "include", "define", "class", "public",
        "private", "true", "false", "null", "new", "async", "await", "export", "import",
        "SELECT", "CREATE", "TABLE", "INSERT", "UPDATE", "DELETE", "FROM", "WHERE", "INT",
        "VARCHAR", "DECIMAL", "PRIMARY", "KEY", "NOT", "NULL", "DEFAULT", "IF", "EXISTS",
    )

    private val cppKeywords = setOf(
        "include", "define", "int", "void", "char", "float", "double", "bool", "const",
        "auto", "class", "struct", "namespace", "using", "return", "if", "else", "for",
        "while", "switch", "case", "nullptr", "true", "false", "public", "private",
    )

    private val csharpKeywords = setOf(
        "using", "namespace", "class", "struct", "interface", "enum", "record", "public",
        "private", "protected", "internal", "static", "readonly", "const", "async", "await",
        "var", "void", "string", "int", "long", "bool", "double", "float", "return", "if",
        "else", "switch", "case", "for", "foreach", "while", "try", "catch", "finally",
        "throw", "new", "null", "true", "false", "override", "virtual", "sealed", "get", "set",
    )

    private val pythonKeywords = setOf(
        "def", "class", "import", "from", "as", "return", "if", "elif", "else", "for",
        "while", "break", "continue", "pass", "try", "except", "finally", "raise",
        "with", "yield", "lambda", "async", "await", "True", "False", "None", "and",
        "or", "not", "in", "is", "global", "nonlocal", "self",
    )

    fun highlight(code: String, language: String, palette: SyntaxPalette): AnnotatedString {
        if (code.length > 60_000) return AnnotatedString(code)
        return when (language.lowercase()) {
            "xml", "html" -> highlightMarkup(code, palette)
            else -> highlightCode(code, language.lowercase(), palette)
        }
    }

    private fun highlightMarkup(code: String, palette: SyntaxPalette): AnnotatedString {
        return buildAnnotatedString {
            append(code)
            Regex("""<!--[\s\S]*?-->""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
            }
            Regex("""</?[A-Za-z][A-Za-z0-9_.:-]*|/?>""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.tag, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
            }
            Regex("""[a-zA-Z_:][a-zA-Z0-9_.:-]*(?=\s*=)""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.attribute), it.range.first, it.range.last + 1)
            }
            Regex(""""[^"]*"""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
            }
        }
    }

    private fun highlightCode(code: String, language: String, palette: SyntaxPalette): AnnotatedString {
        val keywords = when (language) {
            "java" -> javaKeywords
            "csharp" -> csharpKeywords
            "python" -> pythonKeywords
            "php", "javascript", "typescript", "sql", "css" -> webPhpKeywords
            "cpp" -> cppKeywords
            "yaml", "toml", "properties" -> setOf("true", "false", "null", "yes", "no")
            else -> kotlinKeywords
        }
        return buildAnnotatedString {
            append(code)
            // Numbers
            Regex("""\b\d+(\.\d+)?[fFLl]?\b""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.number), it.range.first, it.range.last + 1)
            }
            // Identifiers / Keywords / Types / Functions
            Regex("""\b[A-Za-z_][A-Za-z0-9_]*\b""").findAll(code).forEach { m ->
                val word = m.value
                when {
                    word in keywords -> addStyle(
                        SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold),
                        m.range.first, m.range.last + 1,
                    )
                    word.first().isUpperCase() && word.length > 1 -> addStyle(
                        SpanStyle(color = palette.type),
                        m.range.first, m.range.last + 1,
                    )
                    m.range.last + 1 < code.length && code[m.range.last + 1] == '(' -> addStyle(
                        SpanStyle(color = palette.function),
                        m.range.first, m.range.last + 1,
                    )
                }
            }
            // Annotations
            Regex("""@[A-Za-z_][A-Za-z0-9_]*""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.annotation), it.range.first, it.range.last + 1)
            }
            // Strings (double and single quoted)
            Regex(""""(?:\\.|[^"\\])*"""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
            }
            Regex("""'(?:\\.|[^'\\])*'""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
            }
            // Comments last so they override inner tokens
            Regex("""//.*""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
            }
            Regex("""/\*[\s\S]*?\*/""").findAll(code).forEach {
                addStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
            }
            if (language == "php" || language == "python" || language == "shell" || language == "yaml" || language == "toml" || language == "properties") {
                Regex("""#.*""").findAll(code).forEach {
                    addStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
                }
            }
        }
    }
}

object DiagnosticsAnalyzer {
    fun analyze(filePath: String, fileName: String, language: String, content: String): List<BuildDiagnostic> {
        val issues = mutableListOf<BuildDiagnostic>()
        when (language.lowercase()) {
            "json" -> {
                runCatching {
                    val trimmed = content.trim()
                    if (trimmed.startsWith("[")) JSONArray(trimmed)
                    else if (trimmed.isNotEmpty()) JSONObject(trimmed)
                }.onFailure { err ->
                    issues.add(
                        BuildDiagnostic(
                            filePath = filePath,
                            fileName = fileName,
                            line = 1,
                            column = 1,
                            severity = DiagnosticSeverity.ERROR,
                            message = err.message ?: "Invalid JSON syntax",
                        )
                    )
                }
            }
            "xml", "html" -> {
                val opens = Regex("""<([A-Za-z][A-Za-z0-9_.:-]*)\b[^>]*?(?<!/)>""").findAll(content).count()
                val closes = Regex("""</([A-Za-z][A-Za-z0-9_.:-]*)\s*>""").findAll(content).count()
                if (opens > closes && language == "xml") {
                    issues.add(
                        BuildDiagnostic(
                            filePath = filePath,
                            fileName = fileName,
                            line = content.lines().size,
                            column = 1,
                            severity = DiagnosticSeverity.WARNING,
                            message = "Possible unclosed XML tag ($opens opening vs $closes closing).",
                        )
                    )
                }
            }
            "kotlin", "java", "csharp", "gradle", "javascript", "typescript", "php", "cpp" -> {
                var braceBalance = 0
                var parenBalance = 0
                var firstUnclosedLine = 1
                content.lines().forEachIndexed { idx, line ->
                    val stripped = line.substringBefore("//")
                    var inStr = false
                    var quote = ' '
                    for (ch in stripped) {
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
                                if (braceBalance == 0) firstUnclosedLine = idx + 1
                                braceBalance++
                            }
                            '}' -> braceBalance--
                            '(' -> parenBalance++
                            ')' -> parenBalance--
                        }
                    }
                    if (line.contains("TODO")) {
                        issues.add(
                            BuildDiagnostic(
                                filePath = filePath,
                                fileName = fileName,
                                line = idx + 1,
                                column = line.indexOf("TODO") + 1,
                                severity = DiagnosticSeverity.INFO,
                                message = "TODO marker found.",
                            )
                        )
                    }
                }
                if (braceBalance != 0) {
                    issues.add(
                        BuildDiagnostic(
                            filePath = filePath,
                            fileName = fileName,
                            line = firstUnclosedLine,
                            column = 1,
                            severity = DiagnosticSeverity.ERROR,
                            message = if (braceBalance > 0) "Unclosed '{' ($braceBalance missing '}')."
                            else "Extra '}' brace detected.",
                        )
                    )
                }
                if (parenBalance != 0) {
                    issues.add(
                        BuildDiagnostic(
                            filePath = filePath,
                            fileName = fileName,
                            line = firstUnclosedLine,
                            column = 1,
                            severity = DiagnosticSeverity.ERROR,
                            message = if (parenBalance > 0) "Unclosed '(' ($parenBalance missing ')')."
                            else "Extra ')' parenthesis detected.",
                        )
                    )
                }
            }
        }
        return issues.take(40)
    }

    fun extractSymbols(language: String, content: String): List<Pair<String, Int>> {
        val patterns = when (language.lowercase()) {
            "kotlin", "gradle" -> listOf(
                Regex("""^\s*(?:data\s+|sealed\s+|open\s+)?(?:class|interface|object)\s+([A-Za-z_][A-Za-z0-9_]*)"""),
                Regex("""^\s*(?:private\s+|override\s+|suspend\s+)?fun\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            )
            "java" -> listOf(
                Regex("""^\s*(?:public\s+|private\s+)?(?:class|interface)\s+([A-Za-z_][A-Za-z0-9_]*)"""),
                Regex("""^\s*(?:public|private|protected)\s+[\w<>\[\]]+\s+([A-Za-z_][A-Za-z0-9_]*)\s*\("""),
            )
            "xml", "html" -> listOf(
                Regex("""android:id="@\+id/([A-Za-z0-9_]+)"""")
            )
            "python" -> listOf(
                Regex("""^\s*class\s+([A-Za-z_][A-Za-z0-9_]*)"""),
                Regex("""^\s*(?:async\s+)?def\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            )
            "php", "javascript", "typescript" -> listOf(
                Regex("""^\s*(?:async\s+)?function\s+([A-Za-z_][A-Za-z0-9_]*)"""),
                Regex("""^\s*class\s+([A-Za-z_][A-Za-z0-9_]*)"""),
            )
            else -> emptyList()
        }
        val results = mutableListOf<Pair<String, Int>>()
        content.lines().forEachIndexed { idx, line ->
            for (regex in patterns) {
                val m = regex.find(line)
                if (m != null) {
                    results.add(m.groupValues[1] to (idx + 1))
                    break
                }
            }
        }
        return results
    }

    fun suggestCompletions(language: String, prefix: String): List<String> {
        val pool = when (language.lowercase()) {
            "kotlin", "gradle" -> listOf(
                "fun", "val", "var", "class", "data class", "sealed class", "object",
                "interface", "override", "remember", "mutableStateOf", "Composable",
                "Modifier", "Scaffold", "Column", "Row", "Box", "LazyColumn", "Text",
                "Button", "Surface", "Card", "LaunchedEffect", "StateFlow", "viewModelScope",
                "implementation", "plugins", "dependencies", "android",
            )
            "java" -> listOf(
                "public", "private", "protected", "class", "extends", "implements",
                "void", "String", "int", "boolean", "Override", "onCreate", "findViewById",
                "setContentView", "Intent", "Bundle", "ArrayList",
            )
            "xml" -> listOf(
                "LinearLayout", "ConstraintLayout", "FrameLayout", "TextView", "Button",
                "EditText", "ImageView", "RecyclerView", "android:layout_width",
                "android:layout_height", "android:orientation", "android:padding",
                "android:text", "android:id", "match_parent", "wrap_content",
            )
            "php" -> listOf(
                "<?php", "require_once", "echo", "function", "foreach", "htmlspecialchars",
                "array", "define", "json_encode", "PDO", "SELECT", "INSERT", "UPDATE",
            )
            else -> listOf("function", "const", "let", "return", "console.log", "document")
        }
        if (prefix.isBlank()) return pool.take(10)
        return pool.filter { it.startsWith(prefix, ignoreCase = true) && it != prefix }.take(10)
    }
}
