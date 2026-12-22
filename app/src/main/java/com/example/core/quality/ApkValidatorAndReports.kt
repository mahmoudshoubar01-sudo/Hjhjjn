package com.example.core.quality

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

class APKValidator(private val context: Context) {

    suspend fun validateLatestApk(projectRoot: File, workspaceApkDir: File): ApkValidationResult =
        withContext(Dispatchers.IO) {
            val apk = projectRoot.walkTopDown()
                .firstOrNull { it.isFile && it.extension.equals("apk", true) }
                ?: workspaceApkDir.listFiles()?.firstOrNull { it.isFile && it.extension.equals("apk", true) }

            if (apk == null) {
                return@withContext ApkValidationResult(
                    apkPath = null,
                    status = QualityStatus.NOT_TESTED,
                    notes = "No APK generated yet. Compile with a complete Android toolchain or CI workflow to validate an APK.",
                )
            }
            validateFile(apk)
        }

    suspend fun validateFile(file: File): ApkValidationResult = withContext(Dispatchers.IO) {
        if (!file.exists()) {
            return@withContext ApkValidationResult(
                apkPath = file.absolutePath,
                status = QualityStatus.FAILED,
                notes = "APK file does not exist.",
            )
        }

        var zipValid = false
        var hasManifest = false
        var hasDexOrRes = false
        var isSigned = false
        val nativeAbis = linkedSetOf<String>()

        runCatching {
            ZipFile(file).use { zip ->
                zipValid = true
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    when {
                        name == "AndroidManifest.xml" -> hasManifest = true
                        name == "classes.dex" || name == "resources.arsc" -> hasDexOrRes = true
                        name.startsWith("META-INF/") && (name.endsWith(".RSA") || name.endsWith(".EC") || name.endsWith(".DSA")) ->
                            isSigned = true
                        name.startsWith("lib/") && name.endsWith(".so") -> {
                            val abi = name.removePrefix("lib/").substringBefore('/')
                            if (abi.isNotEmpty()) nativeAbis.add(abi)
                        }
                    }
                }
            }
        }

        val isGenuine = zipValid && hasManifest && hasDexOrRes
        val sha = runCatching { WorkspacePathValidator.sha256Hex(file) }.getOrDefault("n/a")

        val pm = context.packageManager
        val pkgInfo = if (isGenuine) runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SIGNING_CERTIFICATES).toLong()
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SIGNATURES,
                )
            }
        }.getOrNull() else null

        val perms = pkgInfo?.requestedPermissions?.toList().orEmpty()
        val versionCode = if (pkgInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
            else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
        } else 0L

        val status = when {
            !isGenuine -> QualityStatus.FAILED
            !isSigned -> QualityStatus.WARNINGS
            else -> QualityStatus.PASSED
        }

        ApkValidationResult(
            apkPath = file.absolutePath,
            status = status,
            isGenuineApk = isGenuine,
            zipValid = zipValid,
            hasManifest = hasManifest,
            hasDexOrResources = hasDexOrRes,
            packageName = pkgInfo?.packageName ?: "Unparsed",
            versionName = pkgInfo?.versionName ?: "—",
            versionCode = versionCode,
            minSdk = pkgInfo?.applicationInfo?.minSdkVersion ?: 0,
            targetSdk = pkgInfo?.applicationInfo?.targetSdkVersion ?: 0,
            permissions = perms,
            componentsCount = pkgInfo?.activities?.size ?: 0,
            nativeAbis = nativeAbis.toList(),
            fileSizeBytes = file.length(),
            sha256 = sha,
            isSigned = isSigned,
            signingInfo = if (isSigned) "META-INF signature block present" else "Unsigned APK (cannot install without signing)",
            notes = if (isGenuine) "Verified genuine APK archive structure." else "Rejected: archive is not a valid Android APK.",
        )
    }
}

object ReleaseGateManager {
    fun evaluate(
        policy: ReleaseGatePolicy,
        compilationStatus: QualityStatus,
        testResults: List<TestCategoryResult>,
        issues: List<QualityIssue>,
        apk: ApkValidationResult,
    ): ReleaseGateEvaluation {
        val checks = mutableListOf<GateCheckItem>()
        val criticalSec = issues.count { it.category == IssueCategory.SECURITY && it.severity == IssueSeverity.CRITICAL }
        val warnings = issues.count { it.severity == IssueSeverity.WARNING }
        val unitTest = testResults.firstOrNull { it.category == "Unit Tests" }

        if (policy.requireCompilation) {
            val ok = compilationStatus == QualityStatus.PASSED
            checks.add(GateCheckItem("Compilation must pass", ok, compilationStatus, "Status: ${compilationStatus.label}"))
        }
        if (policy.requireTests) {
            val ok = unitTest?.status == QualityStatus.PASSED
            checks.add(
                GateCheckItem(
                    "Unit tests must pass",
                    ok,
                    unitTest?.status ?: QualityStatus.NOT_TESTED,
                    unitTest?.environmentNote ?: "Not run",
                )
            )
        }
        if (policy.requireApkIntegrity) {
            val ok = apk.isGenuineApk
            checks.add(GateCheckItem("APK integrity verified", ok, apk.status, apk.notes))
        }
        if (policy.requireValidSignature) {
            val ok = apk.isSigned
            checks.add(
                GateCheckItem(
                    "APK signing valid",
                    ok,
                    if (ok) QualityStatus.PASSED else QualityStatus.FAILED,
                    apk.signingInfo,
                )
            )
        }
        if (policy.blockOnCriticalSecurity) {
            val ok = criticalSec == 0
            checks.add(
                GateCheckItem(
                    "No critical security findings",
                    ok,
                    if (ok) QualityStatus.PASSED else QualityStatus.FAILED,
                    "$criticalSec critical MASVS findings",
                )
            )
        }
        val warnOk = warnings <= policy.maxAllowedWarnings
        checks.add(
            GateCheckItem(
                "Warnings ≤ ${policy.maxAllowedWarnings}",
                warnOk,
                if (warnOk) QualityStatus.PASSED else QualityStatus.WARNINGS,
                "$warnings warnings detected",
            )
        )

        return ReleaseGateEvaluation(
            policy = policy,
            overallPassed = checks.all { it.passed },
            checks = checks,
        )
    }
}

object QualityReportGenerator {

    fun toJson(report: QualityReport): String {
        val obj = JSONObject().apply {
            put("report_id", report.reportId)
            put("project_name", report.projectName)
            put("project_version", report.projectVersion)
            put("build_id", report.buildId)
            put("created_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date(report.createdAt)))
            put("toolchain", report.toolchainSummary)
            put("overall_status", report.overallStatus.label)
            put("compilation", report.compilationStatus.label)
            put("lint", report.lintStatus.label)
            put("security", report.securityStatus.label)
            put("performance", report.performanceStatus.label)
            put("visual_a11y", report.visualStatus.label)
            put("device_installation", report.deviceInstallStatus.label)
            put("apk_sha256", report.apkValidation.sha256)
            put("apk_signed", report.apkValidation.isSigned)
            put("issues_count", report.issues.size)
            put("modified_files", JSONArray(report.modifiedFiles))
            val testsArr = JSONArray()
            report.testResults.forEach { t ->
                testsArr.put(
                    JSONObject()
                        .put("category", t.category)
                        .put("status", t.status.label)
                        .put("passed", t.passed)
                        .put("failed", t.failed)
                        .put("skipped", t.skipped)
                        .put("not_run", t.notRun)
                )
            }
            put("tests", testsArr)
            val issuesArr = JSONArray()
            report.issues.forEach { i ->
                issuesArr.put(
                    JSONObject()
                        .put("rule_id", i.ruleId)
                        .put("category", i.category.label)
                        .put("severity", i.severity.label)
                        .put("file", i.relativePath)
                        .put("line", i.line)
                        .put("message", i.message)
                )
            }
            put("issues", issuesArr)
        }
        return obj.toString(2)
    }

    fun toHtml(report: QualityReport): String {
        val issueRows = report.issues.joinToString("\n") { i ->
            "<tr><td>${i.severity.label}</td><td>${i.category.label}</td><td>${escape(i.relativePath)}:${i.line}</td><td>${escape(i.title)}</td></tr>"
        }
        val testRows = report.testResults.joinToString("\n") { t ->
            "<tr><td>${escape(t.category)}</td><td>${t.status.label}</td><td>${t.passed}</td><td>${t.failed}</td><td>${t.skipped}</td><td>${t.notRun}</td></tr>"
        }
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <title>CodeForge Quality Report — ${escape(report.projectName)}</title>
              <style>
                body { font-family: system-ui, sans-serif; background: #0b0f14; color: #e6edf3; padding: 24px; }
                table { width: 100%; border-collapse: collapse; margin: 16px 0; }
                th, td { border: 1px solid #2b3a4a; padding: 8px; text-align: left; font-size: 13px; }
                th { background: #17202b; color: #22d3ee; }
              </style>
            </head>
            <body>
              <h1>CodeForge IDE — Quality Report</h1>
              <p><strong>Project:</strong> ${escape(report.projectName)} (${escape(report.buildId)})</p>
              <p><strong>Overall:</strong> ${report.overallStatus.label} | <strong>Compilation:</strong> ${report.compilationStatus.label} | <strong>Device Install:</strong> ${report.deviceInstallStatus.label}</p>
              <h2>Test Results</h2>
              <table><tr><th>Category</th><th>Status</th><th>Passed</th><th>Failed</th><th>Skipped</th><th>Not Run</th></tr>$testRows</table>
              <h2>Findings (${report.issues.size})</h2>
              <table><tr><th>Severity</th><th>Category</th><th>Location</th><th>Title</th></tr>$issueRows</table>
            </body>
            </html>
        """.trimIndent()
    }

    suspend fun saveReportFile(workspace: WorkspaceManager, report: QualityReport, format: String): File =
        withContext(Dispatchers.IO) {
            if (format.equals("pdf", true)) {
                return@withContext savePdfReport(workspace, report)
            }
            val content = if (format == "html") toHtml(report) else toJson(report)
            val file = File(workspace.logsDir, "quality_${report.projectName}_${System.currentTimeMillis()}.$format")
            file.writeText(content, Charsets.UTF_8)
            file
        }

    private fun savePdfReport(workspace: WorkspaceManager, report: QualityReport): File {
        val doc = android.graphics.pdf.PdfDocument()
        val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas
        val titlePaint = android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(11, 15, 20)
            textSize = 18f
            isFakeBoldText = true
        }
        val bodyPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(30, 41, 59)
            textSize = 10.5f
        }
        var y = 48f
        canvas.drawText("CodeForge IDE — Quality & Testing Report", 36f, y, titlePaint)
        y += 24f
        val lines = buildList {
            add("Project: ${report.projectName}  |  Build ID: ${report.buildId}  |  Mode: ${report.mode.label}")
            add("Overall: ${report.overallStatus.label}  |  Compilation: ${report.compilationStatus.label}  |  Security: ${report.securityStatus.label}")
            add("Files scanned: ${report.inspection?.totalFiles ?: 0}  |  Inaccessible: ${report.inspection?.inaccessibleFiles?.size ?: 0}  |  Unsupported: ${report.inspection?.unsupportedFiles?.size ?: 0}")
            add("Findings: ${report.issues.size} total  |  Modified: ${report.modifiedFiles.size}  |  Rolled back: ${report.rolledBackFiles.size}")
            add("APK Status: ${report.apkValidation.status.label}  |  Signed: ${report.apkValidation.isSigned}  |  Device Install: ${report.deviceInstallStatus.label}")
            add("")
            add("Tests:")
            report.testResults.forEach { t ->
                add("  - ${t.category}: ${t.status.label} (P:${t.passed} F:${t.failed} S:${t.skipped} NR:${t.notRun})")
            }
            add("")
            add("Top Prioritized Findings:")
            report.issues.take(22).forEach { i ->
                add("  [${i.priorityTier.label}/${i.priorityScore}] ${i.relativePath}:${i.line} — ${i.title}".take(92))
            }
            if (report.unverifiedAreas.isNotEmpty()) {
                add("")
                add("Unverified Areas:")
                report.unverifiedAreas.take(6).forEach { add("  • $it".take(92)) }
            }
        }
        lines.forEach { line ->
            if (y < 810f) {
                canvas.drawText(line, 36f, y, bodyPaint)
                y += 16f
            }
        }
        doc.finishPage(page)
        val outFile = File(workspace.logsDir, "quality_${report.projectName}_${System.currentTimeMillis()}.pdf")
        outFile.outputStream().use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
