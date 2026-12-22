package com.example

import com.example.core.ai.LocalProjectPlanner
import com.example.core.designer.XmlDesignerParser
import com.example.core.editor.DiagnosticsAnalyzer
import com.example.core.model.TemplateType
import com.example.core.security.CommandSafetyGuard
import com.example.core.security.CommandValidationResult
import com.example.core.security.WorkspacePathValidator
import com.example.core.storage.ProjectTemplateGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CodeForgeCoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun pathValidator_blocksTraversal() {
        val root = tempFolder.newFolder("workspace")
        try {
            WorkspacePathValidator.resolveSafe(root, "../../etc/passwd")
            fail("Expected traversal to throw")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun pathValidator_allowsNestedWorkspacePath() {
        val root = tempFolder.newFolder("workspace")
        val resolved = WorkspacePathValidator.resolveSafe(root, "app/src/main/MainActivity.kt")
        assertTrue(resolved.canonicalPath.startsWith(root.canonicalPath))
    }

    @Test
    fun commandSafetyGuard_blocksUnsafeCommands() {
        assertTrue(CommandSafetyGuard.validate("rm -rf /") is CommandValidationResult.Blocked)
        assertTrue(CommandSafetyGuard.validate("su -c id") is CommandValidationResult.Blocked)
        assertTrue(CommandSafetyGuard.validate("ls -la") is CommandValidationResult.Allowed)
        assertTrue(CommandSafetyGuard.validate("pwd") is CommandValidationResult.Allowed)
    }

    @Test
    fun templateGenerator_createsRealAndroidComposeFiles() {
        val dir = tempFolder.newFolder("DemoCompose")
        val count = ProjectTemplateGenerator.generate(dir, "DemoCompose", "com.demo.compose", TemplateType.ANDROID_COMPOSE)
        assertTrue(count >= 7)
        assertTrue(File(dir, "app/src/main/AndroidManifest.xml").exists())
        assertTrue(File(dir, "app/src/main/java/com/demo/compose/MainActivity.kt").exists())
        assertTrue(File(dir, "settings.gradle.kts").exists())
    }

    @Test
    fun localProjectPlanner_generatesPhpEcommercePlan() {
        val root = tempFolder.newFolder("projects")
        val plan = LocalProjectPlanner.buildPlan("Create a PHP e-commerce store named MyStore", root)
        assertEquals("MyStore", plan.projectName)
        assertTrue(plan.fileCount >= 6)
        assertTrue(plan.dirCount >= 3)
        assertTrue(plan.operations.any { it.relativePath.endsWith("database/schema.sql") })
    }

    @Test
    fun diagnosticsAnalyzer_detectsUnclosedBrace() {
        val issues = DiagnosticsAnalyzer.analyze("/tmp/Test.kt", "Test.kt", "kotlin", "fun hello() {\n  val x = 1\n")
        assertTrue(issues.any { it.message.contains("Unclosed '{'") })
    }

    @Test
    fun xmlDesigner_roundTripsLayoutXml() {
        val original = XmlDesignerParser.defaultRoot()
        val xml = XmlDesignerParser.serialize(original)
        assertTrue(xml.contains("<LinearLayout"))
        assertTrue(xml.contains("Forge APK"))
        val parsed = XmlDesignerParser.parse(xml)
        assertEquals("LinearLayout", parsed.tag)
        assertTrue(parsed.children.isNotEmpty())
    }
}
