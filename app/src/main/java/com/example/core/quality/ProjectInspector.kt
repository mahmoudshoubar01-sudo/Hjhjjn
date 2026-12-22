package com.example.core.quality

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ProjectInspector {

    suspend fun inspect(projectRoot: File): ProjectInspectionResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val issues = mutableListOf<QualityIssue>()
        val edges = mutableListOf<DependencyEdge>()

        val allEntries = if (projectRoot.exists()) projectRoot.walkTopDown().toList().drop(1) else emptyList()
        val files = allEntries.filter { it.isFile }
        val dirs = allEntries.filter { it.isDirectory }

        val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
        fun rel(f: File): String = f.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')

        val supportedExts = setOf(
            "kt", "kts", "java", "xml", "gradle", "properties", "pro", "json",
            "html", "htm", "css", "js", "ts", "php", "sql", "md", "txt", "yml", "yaml", "toml",
            "sh", "c", "cpp", "h", "hpp", "png", "jpg", "jpeg", "webp", "svg", "ttf", "otf",
            "so", "jar", "aar", "apk", "aab", "gitignore",
        )
        val inaccessibleFiles = files.filter { !it.canRead() }.map { rel(it) }
        val unsupportedFiles = files.filter {
            it.canRead() && it.extension.isNotEmpty() && it.extension.lowercase() !in supportedExts
        }.map { rel(it) }

        val ktFiles = files.filter { it.extension.equals("kt", true) }
        val javaFiles = files.filter { it.extension.equals("java", true) }
        val xmlFiles = files.filter { it.extension.equals("xml", true) }
        val gradleFiles = files.filter { it.name.endsWith(".gradle") || it.name.endsWith(".gradle.kts") }
        val assetFiles = files.filter { rel(it).contains("/assets/") }
        val databaseApiFiles = files.count { f ->
            val lower = rel(f).lowercase()
            lower.contains("dao") || lower.contains("database") || lower.contains("repository") ||
                lower.contains("api") || lower.contains("retrofit") || lower.contains("network") ||
                lower.contains("auth") || f.extension.equals("sql", true)
        }
        val nativeLibs = files.filter { it.extension.equals("so", true) }.map { rel(it) }

        val hasProguard = files.any { it.name.equals("proguard-rules.pro", true) }
        val hasWrapper = files.any { it.name == "gradlew" || rel(it).endsWith("gradle/wrapper/gradle-wrapper.properties") }

        // Parse Manifest(s)
        val manifestFile = files.firstOrNull { it.name == "AndroidManifest.xml" }
        val permissions = mutableListOf<String>()
        val exportedComponents = mutableListOf<String>()
        var pkgName = "—"
        var minSdk = "—"
        var targetSdk = "—"
        var compileSdk = "—"

        if (manifestFile != null) {
            val xml = runCatching { manifestFile.readText() }.getOrDefault("")
            Regex("""package\s*=\s*"([^"]+)"""").find(xml)?.let { pkgName = it.groupValues[1] }
            Regex("""<uses-permission[^>]*android:name\s*=\s*"([^"]+)"""").findAll(xml).forEach {
                permissions.add(it.groupValues[1])
            }
            // Check activities/services/receivers with intent-filter lacking android:exported
            val compRegex = Regex("""<(activity|service|receiver)\b([\s\S]*?)>""")
            compRegex.findAll(xml).forEach { m ->
                val tag = m.groupValues[1]
                val attrs = m.groupValues[2]
                val name = Regex("""android:name\s*=\s*"([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: tag
                val exported = Regex("""android:exported\s*=\s*"([^"]+)"""").find(attrs)?.groupValues?.get(1)
                if (exported == "true") exportedComponents.add("$tag:$name")
                val lineNo = xml.substring(0, m.range.first).count { it == '\n' } + 1
                val afterEnd = xml.indexOf("</$tag>", m.range.last).takeIf { it > 0 } ?: m.range.last
                val block = xml.substring(m.range.first, afterEnd)
                if (block.contains("<intent-filter") && exported == null) {
                    issues.add(
                        QualityIssue(
                            id = UUID.randomUUID().toString(),
                            category = IssueCategory.ANDROID,
                            severity = IssueSeverity.ERROR,
                            ruleId = "MANIFEST_EXPORTED_MISSING",
                            title = "Missing android:exported on $tag '$name'",
                            message = "Android 12+ (API 31+) requires explicit android:exported on components with an <intent-filter>.",
                            filePath = manifestFile.canonicalPath,
                            relativePath = rel(manifestFile),
                            line = lineNo,
                            autoRepairable = true,
                        )
                    )
                }
            }
        } else if (gradleFiles.isNotEmpty() && ktFiles.plus(javaFiles).isNotEmpty()) {
            issues.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.ANDROID,
                    severity = IssueSeverity.WARNING,
                    ruleId = "MANIFEST_MISSING",
                    title = "No AndroidManifest.xml found",
                    message = "Android app modules require app/src/main/AndroidManifest.xml (ignore for pure JVM CLI projects).",
                    filePath = projectRoot.canonicalPath,
                    relativePath = "/",
                    isRootCause = true,
                )
            )
        }

        // Parse Gradle files for SDK versions & dependency graph
        val deps = linkedSetOf<String>()
        gradleFiles.forEach { gf ->
            val txt = runCatching { gf.readText() }.getOrDefault("")
            val gfRel = rel(gf)
            Regex("""namespace\s*=?\s*"([^"]+)"""").find(txt)?.let { if (pkgName == "—") pkgName = it.groupValues[1] }
            Regex("""applicationId\s*=?\s*"([^"]+)"""").find(txt)?.let { pkgName = it.groupValues[1] }
            Regex("""compileSdk\s*=?\s*(\d+)""").find(txt)?.let { compileSdk = it.groupValues[1] }
            Regex("""minSdk\s*=?\s*(\d+)""").find(txt)?.let { minSdk = it.groupValues[1] }
            Regex("""targetSdk\s*=?\s*(\d+)""").find(txt)?.let { targetSdk = it.groupValues[1] }

            Regex("""(?:implementation|api|testImplementation|androidTestImplementation|ksp)\s*\(\s*"([^"]+)"""").findAll(txt).forEach {
                val coord = it.groupValues[1]
                deps.add(coord)
                edges.add(DependencyEdge(gfRel, coord, "maven"))
            }
            Regex("""include\s*\(\s*"([^"]+)"""").findAll(txt).forEach {
                edges.add(DependencyEdge(gfRel, it.groupValues[1], "module"))
            }
        }

        // Collect declared strings/layouts/drawables & detect duplicates
        val declaredStrings = mutableMapOf<String, Int>()
        val declaredLayouts = files.filter { rel(it).contains("/res/layout/") && it.extension == "xml" }
            .map { it.nameWithoutExtension }.toSet()
        val declaredDrawables = files.filter { rel(it).contains("/res/drawable") }
            .map { it.nameWithoutExtension }.toSet()

        val duplicateResources = mutableListOf<String>()
        xmlFiles.filter { rel(it).contains("/res/values/") }.forEach { vf ->
            val txt = runCatching { vf.readText() }.getOrDefault("")
            Regex("""<string\s+name\s*=\s*"([^"]+)"""").findAll(txt).forEach { m ->
                val name = m.groupValues[1]
                val count = (declaredStrings[name] ?: 0) + 1
                declaredStrings[name] = count
                if (count == 2) {
                    duplicateResources.add("@string/$name")
                    issues.add(
                        QualityIssue(
                            id = UUID.randomUUID().toString(),
                            category = IssueCategory.XML,
                            severity = IssueSeverity.ERROR,
                            ruleId = "DUPLICATE_STRING_RES",
                            title = "Duplicate string resource '$name'",
                            message = "Resource @string/$name is declared multiple times, which breaks AAPT2 resource merging.",
                            filePath = vf.canonicalPath,
                            relativePath = rel(vf),
                            isRootCause = true,
                        )
                    )
                }
            }
        }

        // Find referenced resources & missing references
        val missingRefs = linkedSetOf<String>()
        val usedStrings = mutableSetOf<String>()
        val usedLayouts = mutableSetOf<String>()
        val usedDrawables = mutableSetOf<String>()

        (ktFiles + javaFiles + xmlFiles).forEach { sf ->
            val txt = runCatching { sf.readText() }.getOrDefault("")
            val sfRel = rel(sf)
            // Kotlin/Java imports graph
            if (sf.extension in setOf("kt", "java")) {
                Regex("""^\s*import\s+([A-Za-z0-9_.*]+)""", RegexOption.MULTILINE).findAll(txt).take(15).forEach {
                    edges.add(DependencyEdge(sfRel, it.groupValues[1], "import"))
                }
            }
            // @string/foo or R.string.foo
            Regex("""(?:@string/|R\.string\.)([A-Za-z0-9_]+)""").findAll(txt).forEach { m ->
                val name = m.groupValues[1]
                usedStrings.add(name)
                if (declaredStrings.isNotEmpty() && name !in declaredStrings) {
                    missingRefs.add("@string/$name")
                }
            }
            Regex("""(?:@layout/|R\.layout\.)([A-Za-z0-9_]+)""").findAll(txt).forEach { m ->
                val name = m.groupValues[1]
                usedLayouts.add(name)
                if (declaredLayouts.isNotEmpty() && name !in declaredLayouts) {
                    missingRefs.add("@layout/$name")
                }
            }
            Regex("""(?:@drawable/|R\.drawable\.)([A-Za-z0-9_]+)""").findAll(txt).forEach { m ->
                val name = m.groupValues[1]
                usedDrawables.add(name)
                if (declaredDrawables.isNotEmpty() && name !in declaredDrawables) {
                    missingRefs.add("@drawable/$name")
                }
            }
        }

        missingRefs.forEach { ref ->
            issues.add(
                QualityIssue(
                    id = UUID.randomUUID().toString(),
                    category = IssueCategory.ANDROID,
                    severity = IssueSeverity.WARNING,
                    ruleId = "MISSING_RESOURCE_REF",
                    title = "Unresolved resource $ref",
                    message = "Referenced resource '$ref' was not found inside this project's res/ folders (verify if provided by a library).",
                    filePath = projectRoot.canonicalPath,
                    relativePath = "res/",
                )
            )
        }

        val unusedResources = buildList {
            declaredStrings.keys.filter { it !in usedStrings && it != "app_name" }.forEach { add("@string/$it") }
            declaredLayouts.filter { it !in usedLayouts }.forEach { add("@layout/$it") }
        }

        ProjectInspectionResult(
            projectName = projectRoot.name,
            projectPath = projectRoot.canonicalPath,
            totalFiles = files.size,
            totalDirectories = dirs.size,
            kotlinFiles = ktFiles.size,
            javaFiles = javaFiles.size,
            xmlFiles = xmlFiles.size,
            gradleFiles = gradleFiles.size,
            assetFiles = assetFiles.size,
            databaseApiFiles = databaseApiFiles,
            nativeLibs = nativeLibs,
            inaccessibleFiles = inaccessibleFiles,
            unsupportedFiles = unsupportedFiles,
            packageName = pkgName,
            minSdk = minSdk,
            targetSdk = targetSdk,
            compileSdk = compileSdk,
            permissions = permissions,
            exportedComponents = exportedComponents,
            hasProguardRules = hasProguard,
            hasGradleWrapper = hasWrapper,
            dependencies = deps.toList(),
            dependencyGraph = edges.take(200),
            missingReferences = missingRefs.toList(),
            duplicateResources = duplicateResources,
            unusedResources = unusedResources,
            issues = issues,
            durationMs = System.currentTimeMillis() - started,
        )
    }
}
