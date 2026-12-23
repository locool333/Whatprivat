package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.crypto.CryptoEngine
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
    version = 3,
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
                        // Fail closed on any Android device or emulator: never open unencrypted vault on device.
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
                            .build()
                            .also {
                                INSTANCE = it
                                CryptoEngine.wipeBytes(passphraseCopy)
                            }
                    } else {
                        Room.inMemoryDatabaseBuilder(
                            context.applicationContext,
                            AppDatabase::class.java
                        )
                            .allowMainThreadQueries()
                            .build()
                            .also { INSTANCE = it }
                    }
                }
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
