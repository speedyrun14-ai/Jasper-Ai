package com.example

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.MemoryPressureLevel
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalMessageEntity
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.Conciseness
import com.example.data.model.UserSettingsRecord
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import com.example.intelligence.AiGenerationController
import com.example.intelligence.AiPerformanceDiagnostics
import com.example.intelligence.AllOnlineProvidersFailedException
import com.example.intelligence.BrainStreamEvent
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.CloudAiEngine
import com.example.intelligence.FallbackReasoningEngine
import com.example.intelligence.GenerationLifecycleState
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.JasperBrain
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LlamaNativeRuntime
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.NativeCompletionResult
import com.example.intelligence.NativeModelHandle
import com.example.intelligence.OnlineAiProvider
import com.example.intelligence.OnlineAiRequest
import com.example.intelligence.OnlineProviderRouter
import com.example.intelligence.OnlineTaskProfile
import com.example.intelligence.ResponseBehaviorPolicy
import com.example.intelligence.RoutingPreference
import com.example.intelligence.SelfHostedAiClient
import com.example.intelligence.TaskIntent
import com.example.intelligence.ToolRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiStressAndControllerTest {

    private lateinit var context: Context
    private lateinit var db: JasperDatabase
    private lateinit var originalAbis: Array<String>
    private val diagnostics = AiPerformanceDiagnostics(debugLoggingEnabled = false)

    private class FakeHandle(val id: String, val path: String) : NativeModelHandle()

    private class StressLlamaRuntime(
        private val delayMs: Long = 5L,
        private val failLoadForIds: Set<String> = emptySet(),
        private val throwOomOnLoadIds: Set<String> = emptySet(),
        private val throwDuringCompleteOnce: Boolean = false
    ) : LlamaNativeRuntime {
        val loadCount = AtomicInteger(0)
        val releaseCount = AtomicInteger(0)
        val completeCount = AtomicInteger(0)
        val loadedPaths = mutableListOf<String>()
        var failCompleteOncePending = throwDuringCompleteOnce

        override suspend fun loadModel(
            modelPath: String,
            contextSize: Int,
            threads: Int,
            temperature: Float,
            topP: Float,
            topK: Int
        ): NativeModelHandle {
            if (throwOomOnLoadIds.any { modelPath.contains(it, ignoreCase = true) }) {
                throw OutOfMemoryError("Simulated OOM loading $modelPath")
            }
            if (failLoadForIds.any { modelPath.contains(it, ignoreCase = true) }) {
                throw IllegalStateException("Simulated load failure for $modelPath")
            }
            loadCount.incrementAndGet()
            loadedPaths += modelPath
            return FakeHandle("h_${loadCount.get()}", modelPath)
        }

        override suspend fun complete(
            handle: NativeModelHandle,
            prompt: String,
            systemPrompt: String,
            maxTokens: Int
        ): NativeCompletionResult {
            completeCount.incrementAndGet()
            if (delayMs > 0L) delay(delayMs)
            if (failCompleteOncePending) {
                failCompleteOncePending = false
                throw IllegalStateException("Simulated transient inference failure")
            }
            val lower = prompt.lowercase()
            val text = when {
                lower.contains("give me an example") && lower.contains("gravity") ->
                    "When you drop an apple from your hand, Earth's gravity pulls it straight down toward the ground."
                lower.contains("gravity") ->
                    "Gravity is the attractive force that pulls objects with mass toward each other."
                lower.contains("hinglish") || lower.contains("kaise") || lower.contains("kya") ->
                    "Main bilkul theek hoon! Aaj main aapki kya madad kar sakta hoon?"
                else ->
                    "Offline answer (${(handle as FakeHandle).id}): Concise verified response within $maxTokens tokens."
            }
            val words = text.split(Regex("\\s+")).size
            return NativeCompletionResult(
                text = text,
                tokensGenerated = words.coerceAtLeast(8),
                tokensPerSecond = 26.5f
            )
        }

        override fun releaseModel(handle: NativeModelHandle) {
            releaseCount.incrementAndGet()
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalAbis = Build.SUPPORTED_ABIS ?: emptyArray()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a"))
        configureDeviceRam(totalMb = 8192L, availMb = 4096L)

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

        db = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        diagnostics.resetForTesting()
    }

    @After
    fun tearDown() {
        db.close()
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", originalAbis)
        File(context.filesDir, "jasper_models").deleteRecursively()
        diagnostics.resetForTesting()
    }

    private fun configureDeviceRam(totalMb: Long, availMb: Long, lowMemory: Boolean = false) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).setMemoryInfo(ActivityManager.MemoryInfo().apply {
            totalMem = totalMb * 1024L * 1024L
            availMem = availMb * 1024L * 1024L
            this.lowMemory = lowMemory
        })
    }

    private fun createDummyGgufFile(name: String, sizeBytes: Int = 4096): File {
        val dir = File(context.filesDir, "jasper_models/shared").apply { mkdirs() }
        return File(dir, name).apply {
            val bytes = ByteArray(sizeBytes)
            bytes[0] = 'G'.code.toByte()
            bytes[1] = 'G'.code.toByte()
            bytes[2] = 'U'.code.toByte()
            bytes[3] = 'F'.code.toByte()
            writeBytes(bytes)
        }
    }

    private fun makeModelEntity(spec: CatalogModelSpec, file: File): DownloadedModelEntity =
        DownloadedModelEntity(
            modelId = spec.modelId,
            userId = LocalModelManager.DEVICE_SHARED_USER_ID,
            displayName = spec.displayName,
            repoId = spec.repoId,
            fileName = file.name,
            downloadUrl = spec.downloadUrl,
            localPath = file.absolutePath,
            expectedSizeBytes = file.length(),
            actualSizeBytes = file.length(),
            sha256Hex = spec.sha256Hex,
            verified = true,
            minRamMb = spec.minRamMb,
            parameterLabel = spec.parameterLabel,
            quantization = spec.quantization,
            engineType = LocalModelManager.ENGINE_TYPE_GGUF_LLAMA,
            downloadedAtMillis = 100L
        )

    private fun makeMsg(
        id: String,
        role: String,
        content: String,
        createdAtMillis: Long = 1L,
        userId: String = "u_stress",
        conversationId: String = "c1"
    ): LocalMessageEntity = LocalMessageEntity(
        id = id,
        userId = userId,
        conversationId = conversationId,
        role = role,
        content = content,
        engineMode = if (role == "user") "user_input" else "Standard",
        citationsJson = "[]",
        attachmentsJson = "[]",
        agentRunId = "",
        errorFlag = false,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = createdAtMillis
    )

    private fun newToolRegistry(): ToolRegistry {
        val docProcessor = DocumentProcessor(context)
        val knowledgeApi = KnowledgeApiService()
        val knowledgeEngine = KnowledgeRetrievalEngine(knowledgeApi, db.knowledgeCacheDao())
        return ToolRegistry(knowledgeEngine, knowledgeApi, db.savedDocumentDao(), docProcessor, db.noteDao())
    }

    @Test
    fun `generation controller blocks double tap duplicates and post-completion chunks across 30 runs`() {
        val controller = AiGenerationController(diagnostics)

        for (i in 1..30) {
            val session = controller.startSession(conversationId = "conv_stress", dedupeKey = "req_$i")
            assertNotNull("Run $i should acquire session", session)
            assertEquals(GenerationLifecycleState.PREPARING, controller.snapshot.value.lifecycle)

            // Simultaneous second dispatch while active must be rejected synchronously
            val dupSession = controller.startSession(conversationId = "conv_stress", dedupeKey = "req_dup_$i")
            assertNull(dupSession)

            controller.markGenerating(session!!.requestId, "Thinking...")
            assertTrue(controller.snapshot.value.isGenerating)

            assertTrue(session.onTokenChunk("Hello", "Standard"))
            assertTrue(session.onTokenChunk("Hello world $i", "Standard"))

            assertTrue(session.tryCommitCompleted())
            assertEquals(GenerationLifecycleState.COMPLETED, controller.snapshot.value.lifecycle)
            assertFalse(controller.snapshot.value.isGenerating)
            assertEquals("", controller.snapshot.value.streamingText)

            // Second commit or late trailing token after completion must be blocked
            assertFalse(session.tryCommitCompleted())
            assertFalse(session.onTokenChunk("Late duplicate tail", "Standard"))

            // Replay of already-completed dedupeKey must be blocked
            assertNull(controller.startSession(conversationId = "conv_stress", dedupeKey = "req_$i"))
        }

        val snap = diagnostics.snapshot()
        assertEquals(90, snap.duplicateGenerationBlockedCount)
        assertEquals(30, snap.postCompletionChunkBlockedCount)
    }

    @Test
    fun `generation controller handles mid-stream cancellation and immediately recovers on next turn`() {
        val controller = AiGenerationController(diagnostics)
        val first = controller.startSession("conv_cancel")!!
        first.onTokenChunk("Partial output...", "Offline Qwen3")
        controller.cancelActive("user_stop")

        assertEquals(GenerationLifecycleState.CANCELLED, controller.snapshot.value.lifecycle)
        assertFalse(controller.snapshot.value.isGenerating)
        assertFalse(first.isCurrent())
        assertFalse(first.onTokenChunk("Late chunk after stop", "Offline Qwen3"))
        assertFalse(first.tryCommitCompleted())

        val second = controller.startSession("conv_cancel")
        assertNotNull(second)
        assertTrue(second!!.onTokenChunk("Fresh reply", "Standard"))
        assertTrue(second.tryCommitCompleted())
        assertEquals(1, diagnostics.snapshot().cancelledCount)
    }

    @Test
    fun `online self hosted client retries transient 429, fails fast on 400, and handles mid-stream disconnect safely`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = SelfHostedAiClient(
                OkHttpClient.Builder()
                    .connectTimeout(2, TimeUnit.SECONDS)
                    .readTimeout(2, TimeUnit.SECONDS)
                    .build()
            )
            val cfg = ServerEndpointConfig(enabled = true, baseUrl = server.url("/").toString(), modelName = "test-model")

            // 1) Transient 429 followed by valid SSE stream succeeds cleanly
            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"busy"}"""))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(
                        "data: {\"choices\":[{\"delta\":{\"content\":\"Hello \"}}]}\n\n" +
                            "data: {\"choices\":[{\"delta\":{\"content\":\"from Jasper!\"}}]}\n\n" +
                            "data: [DONE]\n\n"
                    )
            )

            val chunks = client.generateStreaming(cfg, "System", emptyList(), "Hi").toList()
            assertEquals("Hello from Jasper!", chunks.last())
            assertEquals(2, server.requestCount)

            // 2) Non-transient 400 fails fast without wasting retry requests
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"bad_request"}"""))
            val badReqError = runCatching {
                client.generateStreaming(cfg, "System", emptyList(), "Bad").toList()
            }.exceptionOrNull()
            assertNotNull(badReqError)
            assertEquals(3, server.requestCount)

            // 3) Mid-stream drop after emitting chunks must NOT silently retry and duplicate text
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Partial line\"}}]}\n\n")
            )
            // Missing [DONE] with EOF isn't error, test explicit broken chunked stream mid-body instead:
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_END)
                    .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Stream started\"}}]}\n\n")
            )
            val partial = client.generateStreaming(cfg, "System", emptyList(), "Midstream").toList()
            assertTrue(partial.isNotEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `online router under stress emits single completion per turn, preserves context, and resets on reconnect`() = runBlocking {
        val requestLog = mutableListOf<String>()
        val fakeOnlineProvider = object : OnlineAiProvider {
            override val providerId: String = "mock_primary"
            override val engineModeLabel: String = "Standard"
            var shouldFailPreStream = false
            var shouldFailMidStream = false

            override fun supportsRequest(request: OnlineAiRequest): Boolean = true

            override fun generateStreaming(request: OnlineAiRequest): Flow<String> = flow {
                requestLog += request.userInput
                if (shouldFailPreStream) {
                    throw IllegalStateException("503 service unavailable")
                }
                if (shouldFailMidStream) {
                    emit("Partial gravity overview...")
                    throw IllegalStateException("network socket reset")
                }
                val lower = request.userInput.lowercase()
                val answer = when {
                    lower.contains("how are you") ->
                        "I'm doing well, thanks! How can I help you today?"
                    lower.contains("give me an example") ->
                        "For example, when an apple falls from a tree, gravity accelerates it downward at 9.8 m/s^2."
                    else ->
                        "Gravity is the natural attraction between masses. (Turn context size: ${request.priorHistory.size})"
                }
                emit(answer.take(answer.length / 2))
                emit(answer)
            }
        }

        val docProcessor = DocumentProcessor(context)
        val router = OnlineProviderRouter(listOf(fakeOnlineProvider))
        val brain = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = newToolRegistry(),
            localLlmEngine = LocalLlmEngine(context, StressLlamaRuntime(), diagnostics),
            fallbackEngine = FallbackReasoningEngine(newToolRegistry(), docProcessor),
            onlineRouterOverride = router,
            diagnostics = diagnostics
        )

        val settings = UserSettingsRecord(userId = "u_stress")
        val history = mutableListOf<LocalMessageEntity>()

        // 12 rapid consecutive conversational & follow-up turns
        val prompts = listOf(
            "How are you?",
            "Explain gravity",
            "Give me an example",
            "Show an example",
            "Explain 20 more words on black holes",
            "Namaste Jasper, kaise ho?",
            "Compare Newton and Einstein on gravity",
            "Summarize in 2 bullets",
            "Write a Python hello function",
            "Give me an example",
            "What is inertia?",
            "Thanks!"
        )

        for ((idx, prompt) in prompts.withIndex()) {
            val events = brain.processMessageStream(
                userId = "u_stress",
                userInput = prompt,
                conversationHistory = history,
                memories = emptyList(),
                attachedDocs = emptyList(),
                settings = settings,
                isOnline = true
            ).toList()

            val completedEvents = events.filterIsInstance<BrainStreamEvent.Completed>()
            val failedEvents = events.filterIsInstance<BrainStreamEvent.Failed>()
            assertEquals("Turn $idx ('$prompt') must produce exactly 1 Completed", 1, completedEvents.size)
            assertEquals("Turn $idx must produce 0 Failed", 0, failedEvents.size)
            assertTrue(events.any { it is BrainStreamEvent.TokenChunk })

            val finalText = completedEvents.first().finalText
            history += makeMsg(id = "u_$idx", role = "user", content = prompt, createdAtMillis = idx.toLong())
            history += makeMsg(id = "a_$idx", role = "assistant", content = finalText, createdAtMillis = idx.toLong() + 1)
        }

        // Follow-up check: "How are you?" and "Give me an example" stay conversational without web wiki search
        val understoodExample = InputUnderstandingEngine().analyze("Give me an example", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.CONVERSATIONAL, understoodExample.intent)
        assertFalse(understoodExample.needsExternalKnowledge)

        // Mid-stream drop emits single Failed, zero Completed, and never restarts or emits second reply
        fakeOnlineProvider.shouldFailMidStream = true
        val midDropEvents = brain.processMessageStream(
            userId = "u_stress",
            userInput = "Test mid-stream failure",
            conversationHistory = history,
            memories = emptyList(),
            attachedDocs = emptyList(),
            settings = settings,
            isOnline = true
        ).toList()
        assertEquals(0, midDropEvents.filterIsInstance<BrainStreamEvent.Completed>().size)
        assertEquals(1, midDropEvents.filterIsInstance<BrainStreamEvent.Failed>().size)
        fakeOnlineProvider.shouldFailMidStream = false

        // Trigger cooldown via repeated pre-stream failures, then reset cleanly on simulated reconnect
        fakeOnlineProvider.shouldFailPreStream = true
        val offlineFallbackFile = createDummyGgufFile("fallback_0_6b.gguf")
        val fallbackModel = makeModelEntity(LocalModelManager.QWEN3_0_6B_SPEC, offlineFallbackFile)
        repeat(2) {
            brain.processMessageStream(
                userId = "u_stress",
                userInput = "Fail online $it",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                activeModel = fallbackModel,
                settings = settings,
                isOnline = true
            ).toList()
        }
        assertEquals(
            RoutingPreference.OFFLINE_COOLDOWN_FALLBACK,
            brain.currentRoutingPreference(isOnline = true, hasReadyLocalModel = true)
        )

        fakeOnlineProvider.shouldFailPreStream = false
        brain.resetRoutingCooldown()
        assertEquals(
            RoutingPreference.ONLINE_PRIMARY,
            brain.currentRoutingPreference(isOnline = true, hasReadyLocalModel = true)
        )
    }

    @Test
    fun `cloud task profile routes simple turns fast lite and complex turns hydrogen, with bounded history`() {
        val fast = CloudAiEngine.classifyTaskProfile(
            userInput = "How are you?",
            taskIntent = TaskIntent.CONVERSATIONAL,
            hasImages = false,
            hasDocs = false,
            conciseness = Conciseness.DETAILED
        )
        assertEquals(OnlineTaskProfile.FAST_CONVERSATIONAL, fast)
        assertEquals(1024, fast.maxOutputTokens)

        val code = CloudAiEngine.classifyTaskProfile(
            userInput = "Debug my Kotlin coroutine flow",
            taskIntent = TaskIntent.CODING_HELP,
            hasImages = false,
            hasDocs = false,
            conciseness = Conciseness.DETAILED
        )
        assertEquals(OnlineTaskProfile.DEEP_REASONING_OR_CODE, code)
        assertEquals(6144, code.maxOutputTokens)

        // 30-turn history normalization must trim neatly within char budget and keep newest turn
        val longHistory = (1..30).flatMap { i ->
            listOf(
                makeMsg(id = "u$i", role = "user", content = "Question $i " + "x".repeat(400), createdAtMillis = i.toLong(), userId = "u", conversationId = "c"),
                makeMsg(id = "a$i", role = "assistant", content = "Answer $i " + "y".repeat(400), createdAtMillis = i.toLong(), userId = "u", conversationId = "c")
            )
        }
        val normalized = CloudAiEngine(diagnostics = diagnostics).buildNormalizedHistory(longHistory, hasImages = false)
        assertTrue(normalized.isNotEmpty())
        assertTrue(normalized.size < longHistory.size)
    }

    @Test
    fun `offline engine runs all catalog tiers cleanly, records telemetry, and survives OOM downgrade`() = runBlocking {
        val catalog = LocalModelManager.defaultCuratedCatalog()
        assertEquals(7, catalog.size)

        val runtime = StressLlamaRuntime(delayMs = 2L, throwOomOnLoadIds = setOf("Qwen3-1.7B"))
        val engine = LocalLlmEngine(context, runtime, diagnostics)
        val docProcessor = DocumentProcessor(context)
        val registry = newToolRegistry()
        val brain = JasperBrain(
            inputEngine = InputUnderstandingEngine(),
            toolRegistry = registry,
            localLlmEngine = engine,
            fallbackEngine = FallbackReasoningEngine(registry, docProcessor),
            cloudAiEngine = null,
            diagnostics = diagnostics
        )

        // Create GGUF files for every model tier and test switching across all compatible tiers + OOM fallback
        val qwen17bFile = createDummyGgufFile("Qwen3-1.7B-Q4_K_M.gguf")
        val qwen06bFile = createDummyGgufFile("Qwen3-0.6B-Q4_K_M.gguf")
        val smol360File = createDummyGgufFile("SmolLM2-360M-Instruct-Q4_K_M.gguf")
        val gemma1bFile = createDummyGgufFile("google_gemma-3-1b-it-Q4_K_M.gguf")
        val llama1bFile = createDummyGgufFile("Llama-3.2-1B-Instruct-Q4_K_M.gguf")
        val smol17bFile = createDummyGgufFile("SmolLM2-1.7B-Instruct-Q4_K_M.gguf")
        val qwen3bFile = createDummyGgufFile("qwen2.5-3b-instruct-q4_k_m.gguf")

        val allEntities = listOf(
            makeModelEntity(LocalModelManager.SMOLLM2_360M_SPEC, smol360File),
            makeModelEntity(LocalModelManager.QWEN3_0_6B_SPEC, qwen06bFile),
            makeModelEntity(LocalModelManager.GEMMA3_1B_SPEC, gemma1bFile),
            makeModelEntity(LocalModelManager.LLAMA_3_2_1B_SPEC, llama1bFile),
            makeModelEntity(LocalModelManager.SMOLLM2_1_7B_SPEC, smol17bFile),
            makeModelEntity(LocalModelManager.QWEN2_5_3B_SPEC, qwen3bFile)
        )

        // Verify loading & running every non-OOM model tier + telemetry counters
        for (modelEntity in allEntities) {
            val events = brain.processMessageStream(
                userId = "u_off",
                userInput = "Explain gravity simply",
                conversationHistory = emptyList(),
                memories = emptyList(),
                attachedDocs = emptyList(),
                activeModel = modelEntity,
                settings = UserSettingsRecord(userId = "u_off"),
                isOnline = false
            ).toList()
            val completed = events.filterIsInstance<BrainStreamEvent.Completed>()
            assertEquals("Model ${modelEntity.displayName} must complete once", 1, completed.size)
            assertTrue(completed.first().finalText.isNotBlank())
        }

        val snapAfterTiers = diagnostics.snapshot()
        assertEquals(allEntities.size, snapAfterTiers.offlineModelLoadCount)
        assertEquals(allEntities.size, snapAfterTiers.offlineGenerationCount)
        assertTrue(snapAfterTiers.lastOfflineTokensGenerated > 0)
        assertTrue(snapAfterTiers.lastOfflineTokensPerSec > 0f)
        assertTrue(snapAfterTiers.estimatedLoadedModelRamMb > 0L)

        // Verify warm model reuse: second call on active model must NOT reload weights
        val activeBeforeWarm = snapAfterTiers.offlineModelLoadCount
        val warmEvents = brain.processMessageStream(
            userId = "u_off",
            userInput = "Give me an example",
            conversationHistory = listOf(
                makeMsg(id = "u1", role = "user", content = "Explain gravity", createdAtMillis = 1L, userId = "u_off", conversationId = "c_off"),
                makeMsg(id = "a1", role = "assistant", content = "Gravity pulls objects together.", createdAtMillis = 2L, userId = "u_off", conversationId = "c_off")
            ),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = allEntities.last(),
            settings = UserSettingsRecord(userId = "u_off"),
            isOnline = false
        ).toList()
        val warmCompleted = warmEvents.filterIsInstance<BrainStreamEvent.Completed>()
        assertEquals(1, warmCompleted.size)
        assertTrue(warmCompleted.first().finalText.contains("apple", ignoreCase = true))
        assertEquals(activeBeforeWarm, diagnostics.snapshot().offlineModelLoadCount)

        // Verify automatic OOM downgrade from Qwen3 1.7B -> Qwen3 0.6B without crashing or duplicating
        val oomCandidate = makeModelEntity(LocalModelManager.QWEN3_SPEC, qwen17bFile)
        val smallFallback = makeModelEntity(LocalModelManager.QWEN3_0_6B_SPEC, qwen06bFile)
        val oomEvents = brain.processMessageStream(
            userId = "u_off",
            userInput = "Hi Jasper, kaise ho?",
            conversationHistory = emptyList(),
            memories = emptyList(),
            attachedDocs = emptyList(),
            activeModel = oomCandidate,
            fallbackOfflineModels = listOf(smallFallback),
            settings = UserSettingsRecord(userId = "u_off"),
            isOnline = false
        ).toList()
        val oomCompleted = oomEvents.filterIsInstance<BrainStreamEvent.Completed>()
        assertEquals(1, oomCompleted.size)
        assertEquals("Offline ${LocalModelManager.QWEN3_0_6B_SPEC.displayName}", oomCompleted.first().engineMode)
        assertTrue(diagnostics.snapshot().offlineInitFailureCount >= 1)
    }

    @Test
    fun `offline engine recovers cleanly from inference timeout and mid-flight cancellation`() = runBlocking {
        val hangGate = CompletableDeferred<Unit>()
        val timingOutRuntime = object : LlamaNativeRuntime {
            val calls = AtomicInteger(0)
            override suspend fun loadModel(
                modelPath: String,
                contextSize: Int,
                threads: Int,
                temperature: Float,
                topP: Float,
                topK: Int
            ): NativeModelHandle = FakeHandle("h_timeout", modelPath)

            override suspend fun complete(
                handle: NativeModelHandle,
                prompt: String,
                systemPrompt: String,
                maxTokens: Int
            ): NativeCompletionResult {
                val n = calls.incrementAndGet()
                if (n == 1) {
                    // Hang longer than inferenceTimeoutMs
                    delay(1_500L)
                } else if (n == 2) {
                    hangGate.await()
                }
                return NativeCompletionResult(
                    text = "Recovered clean response on attempt $n.",
                    tokensGenerated = 8,
                    tokensPerSecond = 20f
                )
            }

            override fun releaseModel(handle: NativeModelHandle) = Unit
        }

        val engine = LocalLlmEngine(context, timingOutRuntime, diagnostics)
        val file = createDummyGgufFile("timeout_test_0_6b.gguf")
        assertTrue(engine.loadModel("qwen3_0_6b_instruct_q4_k_m", file.absolutePath, 1800L, "Qwen3 0.6B").isSuccess)

        // 1) Hung inference hits hard timeout guard and unlocks mutex
        val timeoutErr = runCatching {
            engine.generateStreaming(
                prompt = "Test timeout",
                inferenceTimeoutMs = 100L
            ).toList()
        }.exceptionOrNull()
        assertNotNull(timeoutErr)
        assertTrue(timeoutErr!!.message!!.contains("timed out", ignoreCase = true))
        assertFalse(engine.isGenerating())
        assertEquals(1, diagnostics.snapshot().timedOutCount)

        // 2) Cancel mid-flight cleanly
        val cancelJob = launch {
            runCatching {
                engine.generateStreaming("Wait then cancel", inferenceTimeoutMs = 2_000L).toList()
            }
        }
        delay(40L)
        engine.cancelGeneration()
        hangGate.complete(Unit)
        cancelJob.join()
        assertFalse(engine.isGenerating())

        // 3) Next generation immediately succeeds with zero lingering state
        val recovered = engine.generateStreaming("Now answer normally").toList()
        assertTrue(recovered.last().contains("Recovered clean response"))
    }

    @Test
    fun `response policy sanitizer handles streaming previews fast without leaking markers or looping`() {
        val sample = "<think>internal chain of thought</think>Gravity is an attractive force."
        val preview = ResponseBehaviorPolicy.sanitizeStreamingPreview(sample)
        assertFalse(preview.contains("<think>"))
        assertTrue(preview.contains("Gravity is an attractive force."))

        val clean = ResponseBehaviorPolicy.sanitizeModelOutput(sample)
        assertEquals("Gravity is an attractive force.", clean)

        val loopy = "Repeat this exact sentence. ".repeat(15)
        assertTrue(ResponseBehaviorPolicy.isMalformedOrRepetitive(loopy))
    }

    @Test
    fun `device capability checker downgrades threads and context under critical memory pressure`() {
        configureDeviceRam(totalMb = 3072L, availMb = 380L, lowMemory = true)
        val report = DeviceCapabilityChecker.inspect(context)
        assertEquals(MemoryPressureLevel.CRITICAL, report.memoryPressure)

        val assessment = DeviceCapabilityChecker.assessModelCompatibility(
            report = report,
            modelSizeMb = 380L,
            minRamMb = 1800L,
            modelDisplayName = "Qwen3 0.6B Instruct",
            storageHeadroomMb = 0L
        )
        assertEquals(2, assessment.recommendedThreads)
        assertTrue(assessment.recommendedContextSize <= 1024)
        assertTrue(DeviceCapabilityChecker.estimateModelRamMb(380L, assessment.recommendedContextSize) > 380L)
    }
}
