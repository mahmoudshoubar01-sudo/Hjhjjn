package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.agent.*
import com.example.core.index.ProjectIndexer
import com.example.core.index.SymbolKind
import com.example.core.localai.*
import com.example.core.privacy.NetworkPrivacyMonitor
import com.example.core.quality.BuildValidationEngine
import com.example.core.build.AndroidBuildEngine
import com.example.core.storage.WorkspaceManager
import com.example.core.terminal.ShellEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalSuperIdeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun ggufHeaderParser_readsValidGgufV3AndRejectsInvalidFile() {
        val valid = tempFolder.newFile("qwen2.5-coder-1.5b-Q4_K_M.gguf")
        val metaBytes = "general.architecture llama context_length:4096".toByteArray(Charsets.UTF_8)
        val buf = ByteBuffer.allocate(24 + metaBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x46554747) // "GGUF"
        buf.putInt(3)          // version 3
        buf.putLong(128L)      // tensor count
        buf.putLong(24L)       // kv count
        buf.put(metaBytes)
        valid.writeBytes(buf.array())

        val meta = GgufHeaderParser.parse(valid)
        assertTrue(meta.isValidGguf)
        assertEquals(3, meta.formatVersion)
        assertEquals(128L, meta.tensorCount)
        assertEquals(24L, meta.kvCount)
        assertEquals("Q4_K_M", meta.quantizationHint)
        assertFalse(meta.hasVisionSupport)

        val invalid = tempFolder.newFile("fake.gguf")
        invalid.writeBytes("NOT_A_GGUF_FILE_PAYLOAD_0123456789".toByteArray())
        val badMeta = GgufHeaderParser.parse(invalid)
        assertFalse(badMeta.isValidGguf)
    }

    @Test
    fun memoryCompatibility_detectsInsufficientRam() {
        val smallDevice = DeviceMemorySnapshot(
            totalRamBytes = 4_000_000_000L,
            availableRamBytes = 1_500_000_000L,
            isLowMemory = false,
            cpuCores = 8,
            primaryAbi = "arm64-v8a",
            isArm64 = true,
            recommendedThreads = 4,
            recommendedContext = 1024,
        )
        val validMeta = GgufMetadata(isValidGguf = true, formatVersion = 3)
        val hugeEst = DeviceMemoryMonitor.estimateModelRamBytes(5_000_000_000L, 4096)
        assertEquals(ModelCompatibilityStatus.INSUFFICIENT_RAM, DeviceMemoryMonitor.checkCompatibility(validMeta, hugeEst, smallDevice))

        val tinyEst = DeviceMemoryMonitor.estimateModelRamBytes(400_000_000L, 1024)
        assertEquals(ModelCompatibilityStatus.COMPATIBLE, DeviceMemoryMonitor.checkCompatibility(validMeta, tinyEst, smallDevice))
    }

    @Test
    fun projectIndexer_indexesSymbolsImportsEntitiesAndUpdatesIncrementally() {
        runBlocking {
            val root = tempFolder.newFolder("IndexProj")
            val src = File(root, "app/src/main/java/com/acme").apply { mkdirs() }
            val userFile = File(src, "UserEntity.kt").apply {
                writeText(
                    """
                    package com.acme
                    import androidx.room.Entity
                    @Entity
                    data class UserEntity(val id: String)
                    fun helperFn() {}
                    """.trimIndent()
                )
            }
            val indexer = ProjectIndexer()
            val snap = indexer.indexProject(root, "IndexProj")
            assertEquals(1, snap.fileCount)
            assertTrue(snap.symbols.any { it.name == "UserEntity" && it.kind == SymbolKind.CLASS })
            assertTrue(snap.symbols.any { it.name == "helperFn" && it.kind == SymbolKind.FUNCTION })
            assertTrue(snap.entities.contains("UserEntity"))
            assertTrue(snap.searchSymbols("helper").isNotEmpty())

            userFile.appendText("\nfun addedLater() {}\n")
            val updatedSyms = indexer.updateFileIncremental(root, userFile)
            assertTrue(updatedSyms.any { it.name == "addedLater" })
        }
    }

    @Test
    fun arabicPlanner_understandsArabicLoginRequest() {
        runBlocking {
            val root = tempFolder.newFolder("ArabicApp")
            val src = File(root, "app/src/main/java/com/arabic/demo").apply { mkdirs() }
            File(src, "MainActivity.kt").writeText("package com.arabic.demo\nclass MainActivity\n")
            val snapshot = ProjectAwareFeaturePlanner.snapshotProject(root, "ArabicApp")
            val (_, ops) = ProjectAwareFeaturePlanner.buildLocalPlan(
                "أضف نظام تسجيل دخول وإنشاء حساب احترافي",
                root,
                snapshot,
            )
            assertTrue(ops.any { it.relativePath.endsWith("auth/LoginScreen.kt") && it.content.contains("package com.arabic.demo.auth") })
            assertTrue(ops.any { it.relativePath.endsWith("auth/RegisterScreen.kt") })
        }
    }

    @Test
    fun toolRegistry_blocksTraversalAndRunsSymbolSearch() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val ws = WorkspaceManager(context)
            val shell = ShellEngine(ws)
            val buildEngine = AndroidBuildEngine(ws, shell)
            val patch = SmartFilePatchEngine(ws)
            val indexer = ProjectIndexer()
            val registry = LocalToolRegistry(ws, patch, indexer, BuildValidationEngine(buildEngine, shell))

            val proj = ws.projectDir("ToolRegTest").apply { mkdirs() }
            File(proj, "App.kt").writeText("class SampleApp { fun boot() {} }")

            val blocked = registry.dispatch(
                proj,
                "ToolRegTest",
                ToolCallRequest(LocalAgentTool.READ_FILE, relativePath = "../../../etc/hosts"),
            )
            assertFalse(blocked.ok)
            assertNotNull(blocked.blockedReason)

            val search = registry.dispatch(
                proj,
                "ToolRegTest",
                ToolCallRequest(LocalAgentTool.SEARCH_SYMBOLS, query = "SampleApp"),
            )
            assertTrue(search.ok)
            assertTrue(search.output.contains("SampleApp"))
            proj.deleteRecursively()
        }
    }

    @Test
    fun privacyMonitor_blocksOutboundWhenOffline() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val monitor = NetworkPrivacyMonitor(context)
        assertTrue(monitor.offlineMode.value)
        assertFalse(monitor.checkAndRecordOutbound("https://example.com", "Test"))
        assertEquals(1, monitor.events.value.size)
        assertFalse(monitor.events.value.first().allowed)

        monitor.setOfflineMode(false)
        assertTrue(monitor.checkAndRecordOutbound("https://example.com", "Optional SDK"))
    }
}
