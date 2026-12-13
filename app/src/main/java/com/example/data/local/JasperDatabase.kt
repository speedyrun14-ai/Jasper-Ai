package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 4,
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

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloaded_models_new` (
                        `modelId` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `repoId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `downloadUrl` TEXT NOT NULL,
                        `localPath` TEXT NOT NULL,
                        `expectedSizeBytes` INTEGER NOT NULL,
                        `actualSizeBytes` INTEGER NOT NULL,
                        `sha256Hex` TEXT NOT NULL,
                        `verified` INTEGER NOT NULL,
                        `minRamMb` INTEGER NOT NULL,
                        `parameterLabel` TEXT NOT NULL,
                        `quantization` TEXT NOT NULL,
                        `engineType` TEXT NOT NULL,
                        `downloadedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`, `modelId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `downloaded_models_new` (
                        `modelId`, `userId`, `displayName`, `repoId`, `fileName`, `downloadUrl`,
                        `localPath`, `expectedSizeBytes`, `actualSizeBytes`, `sha256Hex`, `verified`,
                        `minRamMb`, `parameterLabel`, `quantization`, `engineType`, `downloadedAtMillis`
                    )
                    SELECT
                        `modelId`, `userId`, `displayName`, `repoId`, `fileName`, `downloadUrl`,
                        `localPath`, `expectedSizeBytes`, `actualSizeBytes`, `sha256Hex`, `verified`,
                        `minRamMb`, `parameterLabel`, `quantization`, `engineType`, `downloadedAtMillis`
                    FROM `downloaded_models`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `downloaded_models`")
                db.execSQL("ALTER TABLE `downloaded_models_new` RENAME TO `downloaded_models`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloaded_models_userId` ON `downloaded_models` (`userId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `knowledge_cache_new` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL DEFAULT '',
                        `queryKey` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `cachedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`, `id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `knowledge_cache_new` (
                        `id`, `userId`, `queryKey`, `source`, `title`, `url`, `summary`, `cachedAtMillis`
                    )
                    SELECT `id`, '', `queryKey`, `source`, `title`, `url`, `summary`, `cachedAtMillis`
                    FROM `knowledge_cache`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `knowledge_cache`")
                db.execSQL("ALTER TABLE `knowledge_cache_new` RENAME TO `knowledge_cache`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_cache_userId` ON `knowledge_cache` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_cache_queryKey` ON `knowledge_cache` (`queryKey`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `conversations` ADD COLUMN `syncPending` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `syncPending` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `feedback` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `bookmarked` INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): JasperDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JasperDatabase::class.java,
                    "jasper_assistant.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
