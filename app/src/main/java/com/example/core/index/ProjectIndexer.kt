package com.example.core.index

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

enum class SymbolKind(val label: String) {
    CLASS("class"),
    INTERFACE("interface"),
    OBJECT("object"),
    FUNCTION("fun"),
    PROPERTY("val/var"),
    ENTITY("entity"),
    DAO("dao"),
    ROUTE("route"),
    XML_ID("xml_id"),
}

data class IndexedSymbol(
    val name: String,
    val kind: SymbolKind,
    val relativePath: String,
    val absolutePath: String,
    val line: Int,
)

data class DuplicateBlock(
    val signature: String,
    val occurrences: List<Pair<String, Int>>,
    val lineCount: Int,
)

data class ProjectIndexSnapshot(
    val projectName: String,
    val indexedAtMs: Long,
    val fileCount: Int,
    val symbols: List<IndexedSymbol>,
    val importsByFile: Map<String, List<String>>,
    val dependencies: List<String>,
    val manifestComponents: List<String>,
    val entities: List<String>,
    val apiInterfaces: List<String>,
    val duplicates: List<DuplicateBlock>,
    val architectureMap: Map<String, List<String>>,
) {
    fun searchSymbols(query: String): List<IndexedSymbol> {
        if (query.isBlank()) return symbols.take(60)
        val q = query.trim().lowercase()
        return symbols
            .filter { it.name.lowercase().contains(q) || it.relativePath.lowercase().contains(q) }
            .sortedBy { if (it.name.lowercase().startsWith(q)) 0 else 1 }
            .take(80)
    }

    fun findReferences(symbolName: String): List<IndexedSymbol> {
        val target = symbolName.trim()
        if (target.isEmpty()) return emptyList()
        return symbols.filter { it.name == target }
    }
}

/**
 * Memory-aware local project indexer. Updates incrementally when individual files change
 * without requiring cloud services or external language servers.
 */
class ProjectIndexer {
    private val indexableExts = setOf("kt", "java", "xml", "gradle", "kts", "groovy", "py", "js", "ts", "php", "sql", "json")
    private val cachedSymbols = mutableMapOf<String, List<IndexedSymbol>>()
    private val cachedImports = mutableMapOf<String, List<String>>()

    suspend fun indexProject(projectRoot: File, projectName: String): ProjectIndexSnapshot =
        withContext(Dispatchers.IO) {
            cachedSymbols.clear()
            cachedImports.clear()
            val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
            val files = projectRoot.walkTopDown()
                .maxDepth(14)
                .filter {
                    it.isFile &&
                        !it.path.contains("/.git/") &&
                        !it.path.contains("/build/") &&
                        !it.path.contains("/.gradle/") &&
                        it.length() < 512_000L &&
                        it.extension.lowercase() in indexableExts
                }
                .take(600)
                .toList()

            val dependencies = linkedSetOf<String>()
            val manifestComponents = linkedSetOf<String>()
            val entities = linkedSetOf<String>()
            val apis = linkedSetOf<String>()
            val archMap = linkedMapOf<String, MutableList<String>>()
            val blockHashes = linkedMapOf<String, MutableList<Pair<String, Int>>>()

            for (file in files) {
                val rel = file.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                if (text.isEmpty()) continue

                val (syms, imps) = extractFileIndex(file, rel, text)
                cachedSymbols[rel] = syms
                if (imps.isNotEmpty()) cachedImports[rel] = imps

                val layer = classifyLayer(rel)
                archMap.getOrPut(layer) { mutableListOf() }.add(rel)

                if (file.name.endsWith(".gradle") || file.name.endsWith(".gradle.kts")) {
                    Regex("""(?:implementation|api|ksp|testImplementation)\s*\(?\s*["']([^"']+)["']""")
                        .findAll(text).forEach { dependencies.add(it.groupValues[1]) }
                }
                if (file.name == "AndroidManifest.xml") {
                    Regex("""android:name="([^"]+)"""").findAll(text)
                        .forEach { manifestComponents.add(it.groupValues[1]) }
                }
                if (text.contains("@Entity")) {
                    syms.filter { it.kind == SymbolKind.CLASS }.forEach { entities.add(it.name) }
                }
                if (text.contains("@GET(") || text.contains("@POST(") || text.contains("ApiClient")) {
                    syms.filter { it.kind == SymbolKind.INTERFACE || it.kind == SymbolKind.CLASS }
                        .forEach { apis.add(it.name) }
                }
                if (file.extension.lowercase() in setOf("kt", "java", "py", "js", "ts")) {
                    collectDuplicateBlocks(rel, text, blockHashes)
                }
            }

            val duplicates = blockHashes.entries
                .filter { it.value.size >= 2 && it.value.map { p -> p.first }.distinct().size >= 1 }
                .take(15)
                .map { DuplicateBlock(it.key.take(12), it.value.take(4), 6) }

            ProjectIndexSnapshot(
                projectName = projectName,
                indexedAtMs = System.currentTimeMillis(),
                fileCount = files.size,
                symbols = cachedSymbols.values.flatten(),
                importsByFile = cachedImports.toMap(),
                dependencies = dependencies.toList(),
                manifestComponents = manifestComponents.toList(),
                entities = entities.toList(),
                apiInterfaces = apis.toList(),
                duplicates = duplicates,
                architectureMap = archMap,
            )
        }

    suspend fun updateFileIncremental(projectRoot: File, file: File): List<IndexedSymbol> =
        withContext(Dispatchers.IO) {
            if (!file.exists() || !file.isFile) return@withContext emptyList()
            val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
            val rel = file.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
            val (syms, imps) = extractFileIndex(file, rel, text)
            cachedSymbols[rel] = syms
            cachedImports[rel] = imps
            syms
        }

    private fun extractFileIndex(file: File, rel: String, text: String): Pair<List<IndexedSymbol>, List<String>> {
        val ext = file.extension.lowercase()
        val syms = mutableListOf<IndexedSymbol>()
        val imps = mutableListOf<String>()
        val lines = text.lines()

        lines.forEachIndexed { idx, raw ->
            val line = raw.trim()
            val lineNo = idx + 1
            if (ext in setOf("kt", "java", "groovy")) {
                if (line.startsWith("import ")) {
                    imps.add(line.removePrefix("import ").trim().trimEnd(';'))
                }
                Regex("""^(?:public\s+|private\s+|internal\s+|data\s+|sealed\s+|open\s+|abstract\s+)*class\s+([A-Za-z_][A-Za-z0-9_]*)""")
                    .find(line)?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.CLASS, rel, file.canonicalPath, lineNo)) }
                Regex("""^(?:public\s+|private\s+|internal\s+)*interface\s+([A-Za-z_][A-Za-z0-9_]*)""")
                    .find(line)?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.INTERFACE, rel, file.canonicalPath, lineNo)) }
                Regex("""^(?:private\s+|internal\s+)?object\s+([A-Za-z_][A-Za-z0-9_]*)""")
                    .find(line)?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.OBJECT, rel, file.canonicalPath, lineNo)) }
                Regex("""^(?:private\s+|public\s+|protected\s+|internal\s+|override\s+|suspend\s+)*fun\s+([A-Za-z_][A-Za-z0-9_]*)""")
                    .find(line)?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.FUNCTION, rel, file.canonicalPath, lineNo)) }
                if (line.contains("@Entity")) {
                    syms.add(IndexedSymbol(file.nameWithoutExtension, SymbolKind.ENTITY, rel, file.canonicalPath, lineNo))
                }
                if (line.contains("@Dao")) {
                    syms.add(IndexedSymbol(file.nameWithoutExtension, SymbolKind.DAO, rel, file.canonicalPath, lineNo))
                }
            } else if (ext == "py") {
                Regex("""^class\s+([A-Za-z_][A-Za-z0-9_]*)""").find(line)
                    ?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.CLASS, rel, file.canonicalPath, lineNo)) }
                Regex("""^(?:async\s+)?def\s+([A-Za-z_][A-Za-z0-9_]*)""").find(line)
                    ?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.FUNCTION, rel, file.canonicalPath, lineNo)) }
            } else if (ext in setOf("js", "ts", "php")) {
                Regex("""^(?:export\s+)?(?:async\s+)?function\s+([A-Za-z_][A-Za-z0-9_]*)""").find(line)
                    ?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.FUNCTION, rel, file.canonicalPath, lineNo)) }
                Regex("""^(?:export\s+)?class\s+([A-Za-z_][A-Za-z0-9_]*)""").find(line)
                    ?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.CLASS, rel, file.canonicalPath, lineNo)) }
            } else if (ext == "xml") {
                Regex("""android:id="@\+id/([A-Za-z0-9_]+)"""").find(line)
                    ?.let { syms.add(IndexedSymbol(it.groupValues[1], SymbolKind.XML_ID, rel, file.canonicalPath, lineNo)) }
            }
        }
        return syms to imps
    }

    private fun collectDuplicateBlocks(
        rel: String,
        text: String,
        buckets: MutableMap<String, MutableList<Pair<String, Int>>>,
    ) {
        val meaningful = text.lines()
            .mapIndexed { idx, s -> idx + 1 to s.trim() }
            .filter { it.second.length >= 12 && !it.second.startsWith("import ") && !it.second.startsWith("//") }
        val windowSize = 6
        if (meaningful.size < windowSize) return
        val md = MessageDigest.getInstance("SHA-256")
        var i = 0
        while (i + windowSize <= meaningful.size) {
            val chunk = meaningful.subList(i, i + windowSize).joinToString("\n") { it.second }
            val hash = md.digest(chunk.toByteArray()).joinToString("") { "%02x".format(it) }
            buckets.getOrPut(hash) { mutableListOf() }.add(rel to meaningful[i].first)
            i += 3
        }
    }

    private fun classifyLayer(rel: String): String {
        val lower = rel.lowercase()
        return when {
            lower.endsWith(".gradle") || lower.endsWith(".gradle.kts") -> "Build / Gradle"
            lower.endsWith("androidmanifest.xml") || lower.contains("/res/") -> "Resources & Manifest"
            lower.contains("/test/") -> "Tests"
            lower.contains("viewmodel") || lower.contains("state") -> "Presentation / State"
            lower.contains("screen") || lower.contains("ui/") || lower.contains("activity") -> "UI Screens"
            lower.contains("repository") || lower.contains("dao") || lower.contains("database") -> "Data Layer"
            lower.contains("network") || lower.contains("api") -> "Networking"
            else -> "Core / Source"
        }
    }
}
