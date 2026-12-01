package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.PreferencesDataStore
import com.example.data.model.MemoryType
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import com.example.files.DocumentProcessor
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.JasperSplashScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.JasperTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var inMemoryDb: JasperDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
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
        inMemoryDb = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        inMemoryDb.close()
    }

    @Test
    fun `app name matches Jasper`() {
        val appName = context.getString(R.string.app_name)
        assertEquals("Jasper", appName)
    }

    @Test
    fun `room database strictly isolates conversations and memories per userId`() = runBlocking {
        val now = System.currentTimeMillis()
        inMemoryDb.conversationDao().upsert(
            LocalConversationEntity(
                id = "c1",
                userId = "user_alpha",
                title = "Alpha Private Chat",
                archived = false,
                pinned = false,
                lastMessagePreview = "Secret alpha note",
                messageCount = 1L,
                modelUsed = "Fallback Engine",
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        inMemoryDb.conversationDao().upsert(
            LocalConversationEntity(
                id = "c2",
                userId = "user_beta",
                title = "Beta Private Chat",
                archived = false,
                pinned = false,
                lastMessagePreview = "Beta note",
                messageCount = 1L,
                modelUsed = "Fallback Engine",
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        inMemoryDb.memoryDao().upsert(
            LocalMemoryEntity(
                id = "m1",
                userId = "user_alpha",
                type = MemoryType.PREFERENCE.wireValue,
                content = "Prefers Kotlin examples",
                keywords = "kotlin",
                sourceConversationId = "c1",
                approvedByUser = true,
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )

        val alphaConvs = inMemoryDb.conversationDao().getConversationsOnce("user_alpha")
        val betaConvs = inMemoryDb.conversationDao().getConversationsOnce("user_beta")
        val betaMems = inMemoryDb.memoryDao().getMemoriesOnce("user_beta")

        assertEquals(1, alphaConvs.size)
        assertEquals("Alpha Private Chat", alphaConvs.first().title)
        assertEquals(1, betaConvs.size)
        assertEquals("Beta Private Chat", betaConvs.first().title)
        assertTrue(betaMems.isEmpty())
    }

    @Test
    fun `preferences datastore persists settings per user`() = runBlocking {
        val store = PreferencesDataStore(context)
        val settingsA = UserSettingsRecord(
            userId = "uid_a",
            responseStyle = ResponseStyle.TECHNICAL.wireValue,
            webKnowledgeEnabled = false,
            fontScale = 1.2
        )
        store.saveLocalSettings("uid_a", settingsA)
        store.setOnboardingDone("uid_a", true)

        val loadedA = store.observeLocalSettings("uid_a").first()
        val loadedB = store.observeLocalSettings("uid_b").first()
        val doneA = store.observeOnboardingDone("uid_a").first()
        val doneB = store.observeOnboardingDone("uid_b").first()

        assertEquals(ResponseStyle.TECHNICAL.wireValue, loadedA.responseStyle)
        assertFalse(loadedA.webKnowledgeEnabled)
        assertEquals(ResponseStyle.BALANCED.wireValue, loadedB.responseStyle)
        assertTrue(loadedB.webKnowledgeEnabled)
        assertTrue(doneA)
        assertFalse(doneB)
    }

    @Test
    fun `device capability checker flags incompatible ABI and low storage honestly`() {
        val x86Report = DeviceCapabilityReport(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 10000L,
            cpuCores = 8,
            supportedAbis = listOf("x86_64"),
            isArm64 = false,
            supportsMediaPipeLocalLlm = false,
            recommendedMaxModelMb = 0L,
            limitationSummary = "x86_64 emulator"
        )
        val x86Fit = DeviceCapabilityChecker.checkModelFit(x86Report, 520L, 2400L)
        assertFalse(x86Fit.compatible)
        assertTrue(x86Fit.reason.contains("arm64-v8a"))

        val lowStorageArm64 = DeviceCapabilityReport(
            totalRamMb = 8192L,
            availableRamMb = 4096L,
            freeStorageMb = 300L,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            isArm64 = true,
            supportsMediaPipeLocalLlm = true,
            recommendedMaxModelMb = 3200L,
            limitationSummary = "ok"
        )
        val storageFit = DeviceCapabilityChecker.checkModelFit(lowStorageArm64, 520L, 2400L)
        assertFalse(storageFit.compatible)
        assertFalse(storageFit.canDownload)
        assertTrue(storageFit.reason.contains("Insufficient storage"))
    }

    @Test
    fun `document processor extracts key summary and passages`() {
        val processor = DocumentProcessor(context)
        val sampleText = """
            Kotlin coroutines provide lightweight concurrency for Android apps without blocking the main thread.
            Structured concurrency ensures child coroutines cancel automatically when a ViewModel scope clears.
            Weather forecasting relies on atmospheric pressure, temperature gradients, and satellite telemetry.
            Flow streams emit sequential values asynchronously and integrate cleanly with Jetpack Compose state.
        """.trimIndent()

        val summary = processor.summarizeDocumentExtractively(sampleText, maxSentences = 2)
        val passages = processor.searchDocumentPassages(sampleText, "coroutines ViewModel", maxPassages = 2)

        assertTrue(summary.isNotBlank())
        assertTrue(passages.isNotEmpty())
        assertTrue(passages.first().contains("coroutines", ignoreCase = true))
    }

    @Test
    fun `auth screen displays no paid API key badge and Google Sign-In CTA`() {
        composeRule.setContent {
            JasperTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.onNodeWithText("Welcome to Jasper").assertIsDisplayed()
        composeRule.onNodeWithText("No paid AI API key required").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
    }

    @Test
    fun `onboarding screen displays first slide and skip CTA`() {
        composeRule.setContent {
            JasperTheme {
                OnboardingScreen(
                    onComplete = {},
                    onOpenModelsAfterOnboarding = {}
                )
            }
        }
        composeRule.onNodeWithText("Meet Jasper").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_skip_button").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_next_button").assertIsDisplayed()
    }

    @Test
    fun `settings screen shows memory manager and obsidian crimson theme`() {
        composeRule.setContent {
            JasperTheme {
                SettingsScreen(
                    userId = "user_1234567890",
                    userDisplayName = "Ada Lovelace",
                    userEmail = "ada@example.com",
                    userPhotoUrl = null,
                    activeModelLabel = "Fallback Engine",
                    settings = UserSettingsRecord(userId = "user_1234567890"),
                    memories = emptyList(),
                    availableTools = emptyList(),
                    errorRecords = emptyList(),
                    onUpdateSettings = {},
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {},
                    onClearAllMemories = {},
                    onClearAllChats = {},
                    onExportAllDataJson = { "{}" },
                    onReopenOnboarding = {},
                    onOpenModels = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_out_button").assertIsDisplayed()
        composeRule.onNodeWithTag("open_memory_manager").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Obsidian & Crimson Signature Theme"))
        composeRule.onNodeWithText("Obsidian & Crimson Signature Theme").assertIsDisplayed()
    }

    @Test
    fun `animated splash screen displays logo and branding`() {
        composeRule.setContent {
            JasperTheme {
                JasperSplashScreen(onFinished = {})
            }
        }
        composeRule.onNodeWithTag("jasper_loading_screen").assertIsDisplayed()
        composeRule.onNodeWithText("JASPER").assertIsDisplayed()
    }
}
