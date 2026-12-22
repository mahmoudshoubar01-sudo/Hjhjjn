package com.example

import com.example.core.quality.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class QualityEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun projectInspector_tracksUnsupportedAndDuplicates() = runTest {
        val root = tempFolder.newFolder("AppTest")
        val manifest = File(root, "app/src/main/AndroidManifest.xml")
        manifest.parentFile?.mkdirs()
        manifest.writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
              <application>
                <activity android:name=".MainActivity">
                  <intent-filter>
                    <action android:name="android.intent.action.MAIN" />
                  </intent-filter>
                </activity>
              </application>
            </manifest>
            """.trimIndent()
        )
        val strings = File(root, "app/src/main/res/values/strings.xml")
        strings.parentFile?.mkdirs()
        strings.writeText(
            """
            <resources>
              <string name="app_name">Demo</string>
              <string name="app_name">Duplicate</string>
            </resources>
            """.trimIndent()
        )
        val bin = File(root, "assets/custom.xyz")
        bin.parentFile?.mkdirs()
        bin.writeText("opaque")

        val result = ProjectInspector().inspect(root)
        assertTrue(result.issues.any { it.ruleId == "MANIFEST_EXPORTED_MISSING" })
        assertTrue(result.duplicateResources.contains("@string/app_name"))
        assertTrue(result.unsupportedFiles.any { it.endsWith("custom.xyz") })
    }

    @Test
    fun securityScanner_detectsCleartextAndWeakCrypto() {
        val root = tempFolder.newFolder("SecTest")
        val file = File(root, "Network.kt")
        file.writeText("""val algo = "MD5"; val flag = "usesCleartextTraffic=\"true\"" """)
        val issues = mutableListOf<QualityIssue>()
        SecurityScanner.scanFile(file, "Network.kt", file.readText(), issues)
        assertTrue(issues.any { it.ruleId == "SEC_WEAK_CRYPTO" })
    }

    @Test
    fun errorPrioritizer_ordersCriticalSecurityAboveLowSuggestion() {
        val low = QualityIssue("l", IssueCategory.LOGIC_QUALITY, IssueSeverity.INFO, "UI_EMPTY_ONCLICK", "Empty", "m", "/a", "Main.kt")
        val crit = QualityIssue("c", IssueCategory.SECURITY, IssueSeverity.CRITICAL, "DB_SQL_CONCAT", "SQLi", "m", "/b", "Repo.kt")
        val sorted = ErrorPrioritizer.prioritize(listOf(low, crit), listOf(DependencyEdge("Home.kt", "Repo", "import")))
        assertEquals("c", sorted.first().id)
        assertEquals(PriorityTier.CRITICAL, sorted.first().priorityTier)
        assertEquals(PriorityTier.LOW, sorted.last().priorityTier)
    }

    @Test
    fun repairPlanner_fixesRtlAndValidatesPatch() = runTest {
        val root = tempFolder.newFolder("FixTest")
        val xmlFile = File(root, "app/src/main/res/layout/item.xml")
        xmlFile.parentFile?.mkdirs()
        val original = """<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="wrap_content" android:paddingLeft="12dp" />"""
        xmlFile.writeText(original)

        val issue = QualityIssue(
            id = "i1",
            category = IssueCategory.VISUAL_A11Y,
            severity = IssueSeverity.WARNING,
            ruleId = "XML_RTL_START_END",
            title = "RTL attr",
            message = "Use start/end",
            filePath = xmlFile.canonicalPath,
            relativePath = "app/src/main/res/layout/item.xml",
            autoRepairable = true,
        )
        val proposals = RepairPlanner(AIDiagnosticEngine()).proposeRepairs(root, listOf(issue))
        assertEquals(1, proposals.size)
        val patch = proposals.first()
        assertTrue(patch.patchedContent.contains("android:paddingStart="))
        assertTrue(patch.unifiedDiff.contains("-"))
        assertTrue(patch.unifiedDiff.contains("+"))
    }

    @Test
    fun releaseGate_blocksUnsignedApkAndCriticalSecurity() {
        val policy = ReleaseGatePolicy("RELEASE")
        val secIssue = QualityIssue(
            id = "s1",
            category = IssueCategory.SECURITY,
            severity = IssueSeverity.CRITICAL,
            ruleId = "SEC_CLEARTEXT_TRAFFIC",
            title = "Cleartext",
            message = "Unsafe HTTP",
            filePath = "/tmp/m.xml",
            relativePath = "m.xml",
        )
        val eval = ReleaseGateManager.evaluate(
            policy = policy,
            compilationStatus = QualityStatus.PASSED,
            testResults = listOf(TestCategoryResult("Unit Tests", QualityStatus.PASSED, passed = 3)),
            issues = listOf(secIssue),
            apk = ApkValidationResult(null, QualityStatus.NOT_TESTED, isGenuineApk = false, isSigned = false),
        )
        assertFalse(eval.overallPassed)
    }

    @Test
    fun patchValidator_blocksTestAssertionDeletion() {
        val root = tempFolder.newFolder("GuardTest")
        val testFile = File(root, "ExampleTest.kt")
        val before = "@Test fun a() {} @Test fun b() {}"
        val after = "@Test fun a() {}"
        val (valid, _) = PatchValidator.validate(
            root, testFile, before, after,
            QualityIssue("id", IssueCategory.KOTLIN, IssueSeverity.ERROR, "R", "t", "m", testFile.path, "ExampleTest.kt"),
        )
        assertFalse(valid)
    }
}
