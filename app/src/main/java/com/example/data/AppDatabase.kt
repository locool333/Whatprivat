package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

@Database(
    entities = [
        ContactEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        StatusEntity::class,
        CallRecordEntity::class,
        SignalMetaEntity::class,
        SignalIdentityEntity::class,
        SignalSessionEntity::class,
        SignalPreKeyEntity::class,
        SignalSignedPreKeyEntity::class,
        SignalKyberPreKeyEntity::class,
        SignalReplayIdEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun contactDao(): ContactDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun statusDao(): StatusDao
    abstract fun callRecordDao(): CallRecordDao
    abstract fun signalStateDao(): SignalStateDao

    companion object {
        const val DB_NAME = "privchat_sqlcipher_v3.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        @Volatile
        private var sqlCipherLoaded = false

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN isEdited INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN editedAt INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contacts_isOnline ON contacts(isOnline)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contacts_isSelf ON contacts(isSelf)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_conversations_isArchived_isPinned_lastMessageAt ON conversations(isArchived, isPinned, lastMessageAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_isStarred_timestamp ON messages(isStarred, timestamp)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_isFromMe_deliveryStatus ON messages(isFromMe, deliveryStatus)")
            }
        }

        private fun ensureSqlCipherLoaded() {
            if (!sqlCipherLoaded) {
                synchronized(this) {
                    if (!sqlCipherLoaded) {
                        System.loadLibrary("sqlcipher")
                        sqlCipherLoaded = true
                    }
                }
            }
        }

        fun getInstance(context: Context, rawDek: ByteArray): AppDatabase {
            require(rawDek.size == 32) { "SQLCipher DEK must be 32 bytes" }
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val isRobolectricJvm = android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
                    val loaded = runCatching { ensureSqlCipherLoaded() }.isSuccess
                    if (!loaded && !isRobolectricJvm) {
                        ensureSqlCipherLoaded()
                    }
                    if (loaded) {
                        val passphraseCopy = rawDek.copyOf()
                        val factory = SupportOpenHelperFactory(passphraseCopy)
                        Room.databaseBuilder(
                            context.applicationContext,
                            AppDatabase::class.java,
                            DB_NAME
                        )
                            .openHelperFactory(factory)
                            .addMigrations(MIGRATION_3_4)
                            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                            .build()
                            .also {
                                INSTANCE = it
                            }
                    } else {
                        Room.inMemoryDatabaseBuilder(
                            context.applicationContext,
                            AppDatabase::class.java
                        )
                            .allowMainThreadQueries()
                            .addMigrations(MIGRATION_3_4)
                            .build()
                            .also { INSTANCE = it }
                    }
                }
            }
        }

        fun openVerifiedDatabase(context: Context, rawDek: ByteArray): AppDatabase {
            require(rawDek.size == 32) { "SQLCipher DEK must be 32 bytes" }
            val appCtx = context.applicationContext
            val firstAttempt = getInstance(appCtx, rawDek)
            val openError = runCatching {
                firstAttempt.openHelper.writableDatabase
            }.exceptionOrNull() ?: return firstAttempt

            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null

                val dbFile = appCtx.getDatabasePath(DB_NAME)
                if (sqlCipherLoaded && dbFile.exists()) {
                    val migratedFromZeroKey = runCatching {
                        val legacyDb = SQLiteDatabase.openDatabase(
                            dbFile.absolutePath,
                            ByteArray(32),
                            null,
                            SQLiteDatabase.OPEN_READWRITE,
                            null
                        )
                        try {
                            legacyDb.changePassword(rawDek.copyOf())
                        } finally {
                            runCatching { legacyDb.close() }
                        }
                        true
                    }.getOrDefault(false)

                    if (migratedFromZeroKey) {
                        val reopened = getInstance(appCtx, rawDek)
                        if (runCatching { reopened.openHelper.writableDatabase }.isSuccess) {
                            return reopened
                        }
                        runCatching { INSTANCE?.close() }
                        INSTANCE = null
                    }
                }

                closeAndEraseInstance(appCtx)
                val fresh = getInstance(appCtx, rawDek)
                val freshErr = runCatching { fresh.openHelper.writableDatabase }.exceptionOrNull()
                if (freshErr != null) {
                    throw RuntimeException("Failed to open SQLCipher vault: ${freshErr.message}", openError)
                }
                return fresh
            }
        }

        fun closeInstance() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
            }
        }

        fun isSqlCipherActive(): Boolean = sqlCipherLoaded

        fun closeAndEraseInstance(context: Context) {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
                val dbFile = context.getDatabasePath(DB_NAME)
                for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                    val f = File(dbFile.absolutePath + suffix)
                    if (f.exists()) runCatching { f.delete() }
                }
            }
        }
    }
}
