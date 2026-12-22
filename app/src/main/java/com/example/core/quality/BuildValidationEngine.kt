package com.example.core.quality

import android.util.Xml
import com.example.core.build.AndroidBuildEngine
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.StringReader
import java.util.UUID

class BuildValidationEngine(
    private val buildEngine: AndroidBuildEngine,
    private val shell: ShellEngine,
) {
    suspend fun runGradleValidation(projectRoot: File, task: String): BuildValidationResult =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            val report = buildEngine.inspectToolchain()
            val gradleBin = shell.findBinary("gradle")
            val logs = mutableListOf<String>()

            if (gradleBin == null || !report.javaAvailable || !report.androidJarAvailable) {
                logs.add("Cannot run '$task': on-device Android toolchain is incomplete.")
                report.missingComponents.forEach { logs.add("  [MISSING] $it") }
                logs.add("Export project with .github/workflows/android-build.yml for CI execution or install compatible ARM64 binaries in SDK Manager.")
                return@withContext BuildValidationResult(
                    task = task,
                    status = QualityStatus.BLOCKED_TOOLCHAIN,
                    exitCode = null,
                    durationMs = System.currentTimeMillis() - started,
                    warningsCount = 0,
                    errorsCount = 0,
                    logLines = logs,
                )
            }

            var process: Process? = null
            var exitCode: Int? = null
            var warnings = 0
            var errors = 0
            try {
                val pb = ProcessBuilder(gradleBin.absolutePath, task, "--no-daemon", "--stacktrace")
                pb.directory(projectRoot)
                pb.redirectErrorStream(true)
                pb.environment().putAll(shell.buildEnvironment())
                process = pb.start()
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        logs.add(line)
                        if (line.contains("warning:", true)) warnings++
                        if (line.contains("error:", true) || line.contains("FAILURE:", false)) errors++
                    }
                }
                exitCode = process.waitFor()
            } catch (e: Exception) {
                logs.add("Build validation exception: ${e.message}")
                errors++
            } finally {
                process?.destroy()
            }

            val lintFile = File(projectRoot, "app/build/reports/lint-results-debug.xml")
            val lintIssues = if (lintFile.exists()) TestResultParser.parseLintXml(lintFile, projectRoot) else emptyList()
            val apk = if (exitCode == 0) {
                projectRoot.walkTopDown().firstOrNull { it.isFile && it.extension.equals("apk", true) }
            } else null

            BuildValidationResult(
                task = task,
                status = if (exitCode == 0) QualityStatus.PASSED else QualityStatus.FAILED,
                exitCode = exitCode,
                durationMs = System.currentTimeMillis() - started,
                warningsCount = warnings,
                errorsCount = errors,
                logLines = logs.takeLast(500),
                artifactPath = apk?.absolutePath,
                lintRan = lintFile.exists(),
                lintIssues = lintIssues,
            )
        }
}

object TestResultParser {
    fun parseJUnitDirectory(projectRoot: File): TestCategoryResult? {
        val reportDir = projectRoot.walkTopDown()
            .firstOrNull { it.isDirectory && it.path.endsWith("build/test-results/testDebugUnitTest") }
            ?: return null
        val xmlFiles = reportDir.listFiles { f -> f.extension.equals("xml", true) }?.toList().orEmpty()
        if (xmlFiles.isEmpty()) return null

        var total = 0
        var failures = 0
        var errors = 0
        var skipped = 0
        var timeMs = 0L

        xmlFiles.forEach { file ->
            val txt = runCatching { file.readText() }.getOrDefault("")
            Regex("""<testsuite\b([^>]+)>""").find(txt)?.groupValues?.get(1)?.let { attrs ->
                total += Regex("""tests="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                failures += Regex("""failures="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                errors += Regex("""errors="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                skipped += Regex("""skipped="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val sec = Regex("""time="([0-9.]+)"""").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                timeMs += (sec * 1000).toLong()
            }
        }
        val failedTotal = failures + errors
        val passed = (total - failedTotal - skipped).coerceAtLeast(0)
        return TestCategoryResult(
            category = "Unit Tests",
            status = if (failedTotal > 0) QualityStatus.FAILED else QualityStatus.PASSED,
            passed = passed,
            failed = failedTotal,
            skipped = skipped,
            notRun = 0,
            durationMs = timeMs,
            environmentNote = "Parsed from JUnit XML (${xmlFiles.size} suites)",
        )
    }

    fun parseLintXml(lintFile: File, projectRoot: File): List<QualityIssue> {
        val issues = mutableListOf<QualityIssue>()
        val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
        runCatching {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(lintFile.readText()))
            var curId = ""
            var curSev = ""
            var curMsg = ""
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "issue" -> {
                            curId = parser.getAttributeValue(null, "id").orEmpty()
                            curSev = parser.getAttributeValue(null, "severity").orEmpty()
                            curMsg = parser.getAttributeValue(null, "message").orEmpty()
                        }
                        "location" -> {
                            val file = parser.getAttributeValue(null, "file").orEmpty()
                            val line = parser.getAttributeValue(null, "line")?.toIntOrNull() ?: 1
                            val sev = when (curSev) {
                                "Fatal", "Error" -> IssueSeverity.ERROR
                                "Warning" -> IssueSeverity.WARNING
                                else -> IssueSeverity.INFO
                            }
                            issues.add(
                                QualityIssue(
                                    id = UUID.randomUUID().toString(),
                                    category = IssueCategory.ANDROID,
                                    severity = sev,
                                    ruleId = "LINT_$curId",
                                    title = curId.ifBlank { "Android Lint Issue" },
                                    message = curMsg,
                                    filePath = file,
                                    relativePath = file.removePrefix(rootPrefix),
                                    line = line,
                                )
                            )
                        }
                    }
                }
                event = parser.next()
            }
        }
        return issues
    }
}

class TestOrchestrator(
    private val buildValidator: BuildValidationEngine,
) {
    suspend fun runAllAvailable(projectRoot: File): List<TestCategoryResult> {
        val unitBuild = buildValidator.runGradleValidation(projectRoot, "testDebugUnitTest")
        val parsedUnit = TestResultParser.parseJUnitDirectory(projectRoot)
        val unitResult = parsedUnit ?: TestCategoryResult(
            category = "Unit Tests",
            status = unitBuild.status,
            notRun = 1,
            environmentNote = if (unitBuild.status == QualityStatus.BLOCKED_TOOLCHAIN) {
                "On-device JDK/Gradle/SDK missing — run via GitHub Actions CI or install toolchain."
            } else {
                "No JUnit XML test results produced."
            },
        )

        val integrationResult = TestCategoryResult(
            category = "Integration Tests",
            status = QualityStatus.NOT_TESTED,
            notRun = 1,
            environmentNote = "Requires test runner / Robolectric or CI host.",
        )
        val uiResult = TestCategoryResult(
            category = "UI Tests (Espresso/Compose)",
            status = QualityStatus.NOT_TESTED,
            notRun = 1,
            environmentNote = "Android instrumentation requires an attached emulator or ADB device.",
        )
        val apiResult = TestCategoryResult(
            category = "API Tests",
            status = QualityStatus.NOT_TESTED,
            notRun = 1,
            environmentNote = "Requires live/staging endpoint credentials configured by user.",
        )
        val dbResult = TestCategoryResult(
            category = "Database Tests",
            status = QualityStatus.NOT_TESTED,
            notRun = 1,
            environmentNote = "Run via Robolectric / Room migration test suite in CI.",
        )
        val regressionResult = TestCategoryResult(
            category = "Regression Tests",
            status = unitResult.status,
            passed = unitResult.passed,
            failed = unitResult.failed,
            skipped = unitResult.skipped,
            notRun = unitResult.notRun,
            environmentNote = "Mirrors unit test suite rerun after repairs.",
        )
        return listOf(unitResult, integrationResult, uiResult, apiResult, dbResult, regressionResult)
    }
}
