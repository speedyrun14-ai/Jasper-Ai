package com.example

import android.app.Application
import com.example.core.NetworkMonitor
import com.example.data.local.JasperDatabase
import com.example.data.local.PreferencesDataStore
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.KnowledgeApiService
import com.example.files.DocumentProcessor
import com.example.intelligence.AgentEngine
import com.example.intelligence.FallbackReasoningEngine
import com.example.intelligence.InputUnderstandingEngine
import com.example.intelligence.JasperBrain
import com.example.intelligence.KnowledgeRetrievalEngine
import com.example.intelligence.LocalLlmEngine
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ToolRegistry
import com.google.firebase.firestore.FirebaseFirestore

class JasperApplication : Application() {
    val database: JasperDatabase by lazy { JasperDatabase.getInstance(this) }
    val preferencesDataStore: PreferencesDataStore by lazy { PreferencesDataStore(this) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(this) }
    val knowledgeApiService: KnowledgeApiService by lazy { KnowledgeApiService() }
    val documentProcessor: DocumentProcessor by lazy { DocumentProcessor(this) }

    val firestoreRepository: FirestoreRepository by lazy {
        val db = FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        FirestoreRepository(db)
    }

    val knowledgeRetrievalEngine: KnowledgeRetrievalEngine by lazy {
        KnowledgeRetrievalEngine(knowledgeApiService, database.knowledgeCacheDao())
    }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry(
            knowledgeEngine = knowledgeRetrievalEngine,
            apiService = knowledgeApiService,
            documentDao = database.savedDocumentDao(),
            documentProcessor = documentProcessor,
            noteDao = database.noteDao()
        )
    }

    val inputUnderstandingEngine: InputUnderstandingEngine by lazy { InputUnderstandingEngine() }
    val localLlmEngine: LocalLlmEngine by lazy { LocalLlmEngine(this) }
    val localModelManager: LocalModelManager by lazy {
        LocalModelManager(this, database.downloadedModelDao(), knowledgeApiService)
    }
    val fallbackReasoningEngine: FallbackReasoningEngine by lazy {
        FallbackReasoningEngine(toolRegistry, documentProcessor)
    }
    val jasperBrain: JasperBrain by lazy {
        JasperBrain(inputUnderstandingEngine, toolRegistry, localLlmEngine, fallbackReasoningEngine)
    }
    val agentEngine: AgentEngine by lazy {
        AgentEngine(inputUnderstandingEngine, toolRegistry)
    }
}
