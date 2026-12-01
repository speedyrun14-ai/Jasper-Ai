package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.JasperDatabase
import com.example.data.local.LocalNoteEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.MathEvaluator
import com.example.intelligence.TaskIntent
import com.example.intelligence.ToolRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JasperIntelligenceTest {

    private val inputEngine = InputUnderstandingEngine()

    @Test
    fun `math evaluator computes expressions accurately and rejects invalid division by zero`() {
        assertEquals(25.0, MathEvaluator.evaluate("(2 + 3) * 5").getOrThrow(), 1e-6)
        assertEquals(12.0, MathEvaluator.evaluate("sqrt(144)").getOrThrow(), 1e-6)
        assertEquals(1.0, MathEvaluator.evaluate("sin(90)").getOrThrow(), 1e-6)
        assertTrue(MathEvaluator.evaluate("10 / 0").isFailure)
        assertTrue(MathEvaluator.evaluate("((2 + 3)").isFailure)
    }

    @Test
    fun `input understanding classifies intents and protects sensitive secrets from memory`() {
        val math = inputEngine.analyze("Calculate (1450 * 0.18) + 275", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.MATH_CALCULATION, math.intent)
        assertEquals("(1450 * 0.18) + 275", math.mathExpression)

        val unit = inputEngine.analyze("Convert 25 km to miles", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.UNIT_CONVERSION, unit.intent)

        val weather = inputEngine.analyze("What is the weather in Tokyo?", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.WEATHER, weather.intent)
        assertEquals("Tokyo", weather.weatherLocation)

        val memorySafe = inputEngine.analyze("Remember that I prefer concise Kotlin code", hasAttachedOrSavedDocs = false)
        assertEquals(TaskIntent.MEMORY_COMMAND, memorySafe.intent)
        assertEquals("I prefer concise Kotlin code", memorySafe.memoryCandidate)

        val memorySecret = inputEngine.analyze("Remember that my api_key is sk-1234567890abcdef1234", hasAttachedOrSavedDocs = false)
        assertNull(memorySecret.memoryCandidate)
        assertTrue(memorySecret.containsSensitiveSecret)
    }

    @Test
    fun `tool registry executes unit conversion date calculation code inspection and document analysis`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, JasperDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val api = KnowledgeApiService()
            db.savedDocumentDao().upsert(
                SavedDocumentEntity(
                    id = "doc1",
                    userId = "u1",
                    name = "architecture.md",
                    mimeType = "text/markdown",
                    sizeBytes = 400L,
                    sourceUri = "content://doc1",
                    extractedText = "Jasper uses MediaPipe GenAI for optional on-device inference and an honest Fallback Engine with Wikipedia and Open-Meteo retrieval.",
                    wordCount = 21,
                    pageCount = 1,
                    createdAtMillis = 1000L
                )
            )
            db.noteDao().upsert(
                LocalNoteEntity(
                    id = "n1",
                    userId = "u1",
                    title = "Kotlin Checklist",
                    content = "Verify structured concurrency and Room userId scoping.",
                    tags = "kotlin",
                    createdAtMillis = 1000L,
                    updatedAtMillis = 1000L
                )
            )

            val registry = ToolRegistry(
                knowledgeEngine = KnowledgeRetrievalEngine(api, db.knowledgeCacheDao()),
                apiService = api,
                documentDao = db.savedDocumentDao(),
                documentProcessor = DocumentProcessor(context),
                noteDao = db.noteDao()
            )

            val unitRes = registry.executeUnitConversion("Convert 100 C to F")
            assertTrue(unitRes.success)
            assertTrue(unitRes.outputText.contains("212"))

            val dateRes = registry.executeDateCalculation("Days between 2026-01-01 and 2026-01-11")
            assertTrue(dateRes.success)
            assertTrue(dateRes.outputText.contains("10 days"))

            val codeBad = registry.executeCodeHelper("fun test() { println(\"hi\"")
            assertTrue(codeBad.success)
            assertTrue(codeBad.outputText.contains("mismatch", ignoreCase = true))

            val codeGood = registry.executeCodeHelper("fun test() { println(\"hi\") }")
            assertTrue(codeGood.success)
            assertTrue(codeGood.outputText.contains("balanced", ignoreCase = true))

            val calcRes = registry.executeCalculator("12 * 12 + 6")
            assertTrue(calcRes.success)
            assertTrue(calcRes.outputText.contains("150"))

            val docRes = registry.executeDocumentAnalysis("u1", "MediaPipe Fallback")
            assertTrue(docRes.success)
            assertTrue(docRes.outputText.contains("architecture.md"))

            val noteRes = registry.executeNotesSearch("u1", "concurrency")
            assertTrue(noteRes.success)
            assertTrue(noteRes.outputText.contains("Kotlin Checklist"))
        } finally {
            db.close()
        }
    }
}
