package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.core.build.AndroidBuildEngine
import com.example.core.notifications.KodoNotificationCategory
import com.example.core.notifications.KodoNotificationManager
import com.example.core.storage.WorkspaceManager
import com.example.core.terminal.ShellEngine
import com.example.ui.theme.SyntaxKodoDark
import com.example.ui.theme.syntaxPaletteById
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KodoBrandAndEngineTest {

    @Test
    fun appIdentityAndTaglineMatchKodo() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("KODO", ctx.getString(R.string.app_name))
        assertEquals("CODE. CREATE. BUILD.", ctx.getString(R.string.app_tagline))
    }

    @Test
    fun languageDetectionSupportsCSharpAndToml() {
        assertEquals("csharp", WorkspaceManager.detectLanguage("Program.cs"))
        assertEquals("toml", WorkspaceManager.detectLanguage("pyproject.toml"))
        assertEquals("yaml", WorkspaceManager.detectLanguage("config.yml"))
    }

    @Test
    fun monochromePaletteIsDefaultFallback() {
        assertEquals(SyntaxKodoDark.id, syntaxPaletteById("unknown_id").id)
    }

    @Test
    fun buildEngineReportsMissingToolchainHonestly() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val ws = WorkspaceManager(ctx)
        val shell = ShellEngine(ws)
        val engine = AndroidBuildEngine(ws, shell)
        val report = engine.inspectToolchain()
        if (!report.canCompileAndroidApk) {
            assertTrue(report.missingComponents.isNotEmpty())
        }
    }

    @Test
    fun notificationManagerRecordsAndClearsHistory() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val mgr = KodoNotificationManager(ctx)
        mgr.notify(KodoNotificationCategory.BUILD, "KODO Build", "Toolchain check complete")
        assertEquals(1, mgr.history.value.size)
        assertFalse(mgr.history.value.first().isRead)
        mgr.markAllRead()
        assertTrue(mgr.history.value.first().isRead)
        mgr.clearHistory()
        assertTrue(mgr.history.value.isEmpty())
    }
}
