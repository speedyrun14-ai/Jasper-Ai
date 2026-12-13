package com.example

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppCheckSessionState
import com.example.core.MemoryPressureLevel
import com.example.core.awaitAppCheckInitialized
import com.example.core.configureAppCheck
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.Conciseness
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import com.example.files.DocumentProcessor
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.TaskIntent
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class JasperUltraUpgradeVerificationTest {

    private lateinit var context: Context
    private lateinit var originalAbis: Array<String>
    private val inputEngine = InputUnderstandingEngine()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalAbis = Build.SUPPORTED_ABIS ?: emptyArray()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a"))

        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:1234567890:android:test")
                    .setApiKey("test-api-key")
                    .setProjectId("test-project")
                    .build()
            )
        }
    }

    @After
    fun tearDown() {
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", originalAbis)
        AppCheckSessionState.resetForTesting()
    }

    @Test
    fun `app check configureAppCheck resolves readiness gate without throwing`() = runBlocking {
        AppCheckSessionState.resetForTesting()
        configureAppCheck(context, null)
        assertTrue("AppCheck should report configured", AppCheckSessionState.isConfigured())
        val ready = awaitAppCheckInitialized(timeoutMs = 1_500L)
        assertTrue("AppCheck initialization deferred should resolve cleanly", ready)
    }

    @Test
    fun `input understanding classifies punctuated and casual greetings strictly as conversational`() {
        val prompts = listOf(
            "How are you?",
            "Hi Jasper! How are you?",
            "Hey Jasper, how r u?",
            "Jasper - how are you doing?",
            "kaise hain",
            "kya haal hai"
        )
        prompts.forEach { text ->
            val analysis = inputEngine.analyze(text, hasAttachedOrSavedDocs = false)
            assertEquals("Expected CONVERSATIONAL for '$text'", TaskIntent.CONVERSATIONAL, analysis.intent)
            assertFalse("Greeting '$text' must never require web search", analysis.needsExternalKnowledge)
        }
    }

    @Test
    fun `all 7 curated offline models have valid tailored sampling profiles and load cleanly`() = runBlocking {
        val catalog = LocalModelManager.defaultCuratedCatalog()
        assertEquals(7, catalog.size)

        val tempDir = File(context.cacheDir, "ultra_models").apply { mkdirs() }
        val loadedPaths = mutableListOf<String>()
        var releasedCount = 0

        val fakeRuntime = object : LlamaNativeRuntime {
            override suspend fun loadModel(
                modelPath: String,
                contextSize: Int,
                threads: Int,
                temperature: Float,
                topP: Float,
                topK: Int
            ): NativeModelHandle {
                loadedPaths += modelPath
                assertTrue(temperature in 0.1f..1.0f)
                assertTrue(topP in 0.5f..1.0f)
                assertTrue(topK in 10..100)
                return object : NativeModelHandle() {}
            }

            override suspend fun complete(
                handle: NativeModelHandle,
                prompt: String,
                systemPrompt: String,
                maxTokens: Int
            ): NativeCompletionResult {
                return NativeCompletionResult(
                    text = "Offline response generated cleanly for the active model.",
                    tokensGenerated = 9,
                    tokensPerSecond = 24f
                )
            }

            override fun releaseModel(handle: NativeModelHandle) {
                releasedCount++
            }
        }

        val engine = LocalLlmEngine(
            context = context,
            nativeRuntime = fakeRuntime,
            diagnostics = AiPerformanceDiagnostics()
        )

        try {
            catalog.forEach { spec ->
                val profile = LocalLlmEngine.samplingProfileForModel(spec.modelId, spec.displayName)
                assertTrue(profile.temperature in 0.1f..0.9f)
                assertTrue(profile.topP in 0.8f..1.0f)
                assertTrue(profile.topK in 20..64)

                val gguf = File(tempDir, "${spec.modelId}.gguf").apply {
                    outputStream().use { out ->
                        out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
                        out.write(ByteArray(128))
                    }
                }
                val loaded = engine.loadModel(spec.modelId, gguf.absolutePath, displayName = spec.displayName)
                assertTrue("Failed loading ${spec.modelId}: ${loaded.exceptionOrNull()}", loaded.isSuccess)
                assertTrue(engine.isModelLoaded(spec.modelId))

                val chunks = engine.generateStreaming(
                    prompt = "Hello, introduce yourself briefly.",
                    maxTokens = 128,
                    userQueryHint = "Hello"
                ).toList()
                assertTrue("No output streamed for ${spec.modelId}", chunks.isNotEmpty())
            }
            assertEquals(7, loadedPaths.size)
            assertEquals(6, releasedCount)
            engine.unloadModel()
            assertEquals(7, releasedCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `local prompt builder scales history and doc budgets by context window and memory pressure`() {
        val longDoc = SavedDocumentEntity(
            id = "doc_scale",
            userId = "u1",
            name = "spec.txt",
            mimeType = "text/plain",
            sizeBytes = 5000L,
            sourceUri = "content://doc/spec.txt",
            extractedText = "Kotlin coroutines technical specification. ".repeat(150),
            wordCount = 600,
            pageCount = 2,
            createdAtMillis = 1L
        )
        val history = (1..8).map { i ->
            LocalMessageEntity(
                id = "m$i",
                userId = "u1",
                conversationId = "c1",
                role = if (i % 2 == 1) "user" else "assistant",
                content = "Turn $i: " + "Detailed context message ".repeat(12),
                engineMode = "Online",
                citationsJson = "[]",
                attachmentsJson = "[]",
                agentRunId = "",
                errorFlag = false,
                createdAtMillis = i * 1000L,
                updatedAtMillis = i * 1000L
            )
        }
        val settings = UserSettingsRecord(
            userId = "u1",
            responseStyle = ResponseStyle.TECHNICAL.wireValue,
            conciseness = Conciseness.DETAILED.wireValue
        )
        val memories = listOf(
            LocalMemoryEntity(
                id = "mem1",
                userId = "u1",
                type = "preference",
                content = "Prefers concise Android Kotlin examples",
                keywords = "kotlin",
                sourceConversationId = "c1",
                approvedByUser = true,
                createdAtMillis = 1L,
                updatedAtMillis = 1L
            )
        )

        val smallWindow = LocalLlmEngine.buildLocalPrompts(
            userInput = "Summarize the specification.",
            priorHistory = history,
            attachedDocs = listOf(longDoc),
            relevantMemories = memories,
            referenceContext = "Extra saved reference ".repeat(60),
            settings = settings,
            memoryPressure = MemoryPressureLevel.HIGH,
            contextSize = 1024
        )
        val largeWindow = LocalLlmEngine.buildLocalPrompts(
            userInput = "Summarize the specification.",
            priorHistory = history,
            attachedDocs = listOf(longDoc),
            relevantMemories = memories,
            referenceContext = "Extra saved reference ".repeat(60),
            settings = settings,
            memoryPressure = MemoryPressureLevel.LOW,
            contextSize = 2048
        )

        assertTrue(
            "Small context + high pressure prompt (${smallWindow.second.length}) must be smaller than large window (${largeWindow.second.length})",
            smallWindow.second.length < largeWindow.second.length
        )
    }

    @Test
    fun `document processor extracts txt csv json docx xlsx and pptx reliably`() = runBlocking {
        val processor = DocumentProcessor(context)
        val workDir = File(context.cacheDir, "doc_extract_tests").apply { mkdirs() }

        try {
            // TXT
            val txtFile = File(workDir, "notes.txt").apply {
                writeText("Jasper architectural checklist for offline and online AI.")
            }
            val txtRes = processor.processDocumentUri("u1", Uri.fromFile(txtFile), isImage = false)
            assertTrue(txtRes.isSuccess)
            assertTrue(txtRes.getOrNull()?.savedDocument?.extractedText?.contains("architectural checklist") == true)

            // CSV
            val csvFile = File(workDir, "metrics.csv").apply {
                writeText("Engine,Status\nOnline,Ready\nOffline,Ready\n")
            }
            val csvRes = processor.processDocumentUri("u1", Uri.fromFile(csvFile), isImage = false)
            assertTrue(csvRes.isSuccess)
            assertTrue(csvRes.getOrNull()?.savedDocument?.extractedText?.contains("Offline,Ready") == true)

            // JSON
            val jsonFile = File(workDir, "config.json").apply {
                writeText("""{"assistant":"Jasper","mode":"hybrid"}""")
            }
            val jsonRes = processor.processDocumentUri("u1", Uri.fromFile(jsonFile), isImage = false)
            assertTrue(jsonRes.isSuccess)
            assertTrue(jsonRes.getOrNull()?.savedDocument?.extractedText?.contains("hybrid") == true)

            // DOCX (OOXML zip with word/document.xml)
            val docxFile = File(workDir, "report.docx")
            writeMinimalZip(
                docxFile,
                "word/document.xml" to """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Jasper DOCX Revenue Summary</w:t></w:r></w:p></w:body></w:document>"""
            )
            val docxRes = processor.processDocumentUri("u1", Uri.fromFile(docxFile), isImage = false)
            assertTrue(docxRes.isSuccess)
            assertTrue(docxRes.getOrNull()?.savedDocument?.extractedText?.contains("Revenue Summary") == true)

            // XLSX (OOXML zip with xl/sharedStrings.xml + xl/worksheets/sheet1.xml)
            val xlsxFile = File(workDir, "budget.xlsx")
            writeMinimalZip(
                xlsxFile,
                "xl/sharedStrings.xml" to """<?xml version="1.0" encoding="UTF-8"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>Quarterly Budget</t></si><si><t>Approved</t></si></sst>""",
                "xl/worksheets/sheet1.xml" to """<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row></sheetData></worksheet>"""
            )
            val xlsxRes = processor.processDocumentUri("u1", Uri.fromFile(xlsxFile), isImage = false)
            assertTrue(xlsxRes.isSuccess)
            val xlsxText = xlsxRes.getOrNull()?.savedDocument?.extractedText.orEmpty()
            assertTrue(xlsxText.contains("Quarterly Budget") && xlsxText.contains("Approved"))

            // PPTX (OOXML zip with ppt/slides/slide1.xml)
            val pptxFile = File(workDir, "deck.pptx")
            writeMinimalZip(
                pptxFile,
                "ppt/slides/slide1.xml" to """<?xml version="1.0" encoding="UTF-8"?><p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Jasper Launch Deck</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
            )
            val pptxRes = processor.processDocumentUri("u1", Uri.fromFile(pptxFile), isImage = false)
            assertTrue(pptxRes.isSuccess)
            assertTrue(pptxRes.getOrNull()?.savedDocument?.extractedText?.contains("Jasper Launch Deck") == true)

            // Empty TXT returns clean failure instead of silent broken document
            val emptyFile = File(workDir, "empty.txt").apply { writeText("   \n  ") }
            val emptyRes = processor.processDocumentUri("u1", Uri.fromFile(emptyFile), isImage = false)
            assertTrue(emptyRes.isFailure)
            assertNotNull(emptyRes.exceptionOrNull()?.message)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun writeMinimalZip(dest: File, vararg entries: Pair<String, String>) {
        ZipOutputStream(FileOutputStream(dest)).use { zos ->
            entries.forEach { (name, xml) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }
}
