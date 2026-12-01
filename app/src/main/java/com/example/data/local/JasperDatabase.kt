package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalConversationEntity::class,
        LocalMessageEntity::class,
        LocalMemoryEntity::class,
        LocalNoteEntity::class,
        LocalAgentRunEntity::class,
        DownloadedModelEntity::class,
        SavedDocumentEntity::class,
        KnowledgeCacheEntity::class,
        ErrorRecordEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class JasperDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun memoryDao(): MemoryDao
    abstract fun noteDao(): NoteDao
    abstract fun agentRunDao(): AgentRunDao
    abstract fun downloadedModelDao(): DownloadedModelDao
    abstract fun savedDocumentDao(): SavedDocumentDao
    abstract fun knowledgeCacheDao(): KnowledgeCacheDao
    abstract fun errorRecordDao(): ErrorRecordDao

    companion object {
        @Volatile
        private var INSTANCE: JasperDatabase? = null

        fun getInstance(context: Context): JasperDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JasperDatabase::class.java,
                    "jasper_assistant.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
