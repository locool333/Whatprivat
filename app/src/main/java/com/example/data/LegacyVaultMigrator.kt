package com.example.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class LegacyMigrationReport(
    val migratedContacts: Int = 0,
    val migratedConversations: Int = 0,
    val migratedMessages: Int = 0,
    val migratedStatuses: Int = 0,
    val migratedCallRecords: Int = 0,
    val deletedLegacyFiles: List<String> = emptyList(),
    val hadLegacyData: Boolean = false
)

object LegacyVaultMigrator {
    private val LEGACY_DB_NAMES = listOf("privchat_encrypted_vault.db", "privchat_vault.db")
    private const val LEGACY_DATASTORE_FILE = "privchat_prefs.preferences_pb"

    suspend fun migrateIfNeeded(context: Context, targetDb: AppDatabase): LegacyMigrationReport =
        withContext(Dispatchers.IO) {
            var contactsCount = 0
            var convsCount = 0
            var msgsCount = 0
            var statusesCount = 0
            var callsCount = 0
            val deleted = mutableListOf<String>()
            var foundAny = false

            for (dbName in LEGACY_DB_NAMES) {
                val dbFile = context.getDatabasePath(dbName)
                if (!dbFile.exists()) continue
                foundAny = true
                runCatching {
                    SQLiteDatabase.openDatabase(
                        dbFile.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY
                    ).use { legacyDb ->
                        contactsCount += copyContacts(legacyDb, targetDb)
                        convsCount += copyConversations(legacyDb, targetDb)
                        msgsCount += copyMessages(legacyDb, targetDb)
                        statusesCount += copyStatuses(legacyDb, targetDb)
                        callsCount += copyCallRecords(legacyDb, targetDb)
                    }
                }
                for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                    val f = File(dbFile.absolutePath + suffix)
                    if (f.exists() && f.delete()) {
                        deleted.add(f.name)
                    }
                }
            }

            val legacyDs = File(context.filesDir, "datastore/$LEGACY_DATASTORE_FILE")
            if (legacyDs.exists()) {
                foundAny = true
                if (legacyDs.delete()) {
                    deleted.add(legacyDs.name)
                }
            }

            LegacyMigrationReport(
                migratedContacts = contactsCount,
                migratedConversations = convsCount,
                migratedMessages = msgsCount,
                migratedStatuses = statusesCount,
                migratedCallRecords = callsCount,
                deletedLegacyFiles = deleted,
                hadLegacyData = foundAny
            )
        }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean {
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(table)
        ).use { c -> return c.moveToFirst() }
    }

    private fun copyContacts(legacyDb: SQLiteDatabase, targetDb: AppDatabase): Int {
        if (!hasTable(legacyDb, "contacts")) return 0
        var count = 0
        legacyDb.rawQuery("SELECT * FROM contacts", null).use { c ->
            while (c.moveToNext()) {
                val keyId = c.str("keyId", "key_id")
                if (keyId.isBlank()) continue
                targetDb.contactDao().upsertSync(
                    ContactEntity(
                        keyId = keyId,
                        displayName = c.str("displayName", "display_name").ifBlank { keyId },
                        aboutText = c.str("aboutText", "about_text"),
                        publicKeyBase64 = c.str("publicKeyBase64", "public_key_base64"),
                        avatarEncPath = c.optStr("avatarEncPath", "avatar_enc_path"),
                        lanHost = c.optStr("lanHost", "lan_host"),
                        lanPort = c.int("lanPort", "lan_port"),
                        isOnline = c.bool("isOnline", "is_online"),
                        lastSeenAt = c.long("lastSeenAt", "last_seen_at"),
                        isFavorite = c.bool("isFavorite", "is_favorite"),
                        isMuted = c.bool("isMuted", "is_muted"),
                        isBlocked = c.bool("isBlocked", "is_blocked"),
                        isVerified = c.bool("isVerified", "is_verified"),
                        isSelf = c.bool("isSelf", "is_self"),
                        addedAt = c.long("addedAt", "added_at").takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                )
                count++
            }
        }
        return count
    }

    private fun copyConversations(legacyDb: SQLiteDatabase, targetDb: AppDatabase): Int {
        if (!hasTable(legacyDb, "conversations")) return 0
        var count = 0
        legacyDb.rawQuery("SELECT * FROM conversations", null).use { c ->
            while (c.moveToNext()) {
                val cid = c.str("conversationId", "conversation_id")
                if (cid.isBlank()) continue
                targetDb.conversationDao().upsertSync(
                    ConversationEntity(
                        conversationId = cid,
                        title = c.str("title"),
                        peerKeyId = c.optStr("peerKeyId", "peer_key_id"),
                        isGroup = c.bool("isGroup", "is_group"),
                        isSelf = c.bool("isSelf", "is_self"),
                        memberKeyIdsCsv = c.str("memberKeyIdsCsv", "member_key_ids_csv"),
                        avatarEncPath = c.optStr("avatarEncPath", "avatar_enc_path"),
                        lastMessageCipher = c.str("lastMessageCipher", "last_message_cipher"),
                        lastMessageIv = c.str("lastMessageIv", "last_message_iv"),
                        lastMessageType = c.str("lastMessageType", "last_message_type").ifBlank { MessageType.TEXT.name },
                        lastMessageAt = c.long("lastMessageAt", "last_message_at").takeIf { it > 0L } ?: System.currentTimeMillis(),
                        lastMessageFromMe = c.bool("lastMessageFromMe", "last_message_from_me"),
                        lastMessageStatus = c.str("lastMessageStatus", "last_message_status").ifBlank { MessageDeliveryStatus.SENT.name },
                        unreadCount = c.int("unreadCount", "unread_count"),
                        isPinned = c.bool("isPinned", "is_pinned"),
                        isMuted = c.bool("isMuted", "is_muted"),
                        isFavorite = c.bool("isFavorite", "is_favorite"),
                        isArchived = c.bool("isArchived", "is_archived"),
                        wallpaperEncPath = c.optStr("wallpaperEncPath", "wallpaper_enc_path"),
                        wallpaperTintHex = c.long("wallpaperTintHex", "wallpaper_tint_hex"),
                        disappearingSeconds = c.long("disappearingSeconds", "disappearing_seconds"),
                        draftTextCipher = c.str("draftTextCipher", "draft_text_cipher"),
                        draftTextIv = c.str("draftTextIv", "draft_text_iv")
                    )
                )
                count++
            }
        }
        return count
    }

    private fun copyMessages(legacyDb: SQLiteDatabase, targetDb: AppDatabase): Int {
        if (!hasTable(legacyDb, "messages")) return 0
        var count = 0
        legacyDb.rawQuery("SELECT * FROM messages", null).use { c ->
            while (c.moveToNext()) {
                val mid = c.str("messageId", "message_id")
                val cid = c.str("conversationId", "conversation_id")
                if (mid.isBlank() || cid.isBlank()) continue
                targetDb.messageDao().upsertSync(
                    MessageEntity(
                        messageId = mid,
                        conversationId = cid,
                        senderKeyId = c.str("senderKeyId", "sender_key_id"),
                        isFromMe = c.bool("isFromMe", "is_from_me"),
                        type = c.str("type").ifBlank { MessageType.TEXT.name },
                        contentCipher = c.str("contentCipher", "content_cipher"),
                        contentIv = c.str("contentIv", "content_iv"),
                        mediaEncPath = c.optStr("mediaEncPath", "media_enc_path"),
                        mediaMimeType = c.optStr("mediaMimeType", "media_mime_type"),
                        mediaDurationMs = c.long("mediaDurationMs", "media_duration_ms"),
                        mediaSizeBytes = c.long("mediaSizeBytes", "media_size_bytes"),
                        mediaFileName = c.optStr("mediaFileName", "media_file_name"),
                        waveformCsv = c.str("waveformCsv", "waveform_csv"),
                        replyToMessageId = c.optStr("replyToMessageId", "reply_to_message_id"),
                        replyToPreviewCipher = c.str("replyToPreviewCipher", "reply_to_preview_cipher"),
                        replyToPreviewIv = c.str("replyToPreviewIv", "reply_to_preview_iv"),
                        replyToSenderName = c.optStr("replyToSenderName", "reply_to_sender_name"),
                        reactionsJson = c.str("reactionsJson", "reactions_json"),
                        deliveryStatus = c.str("deliveryStatus", "delivery_status").ifBlank { MessageDeliveryStatus.SENT.name },
                        isStarred = c.bool("isStarred", "is_starred"),
                        isDeleted = c.bool("isDeleted", "is_deleted"),
                        timestamp = c.long("timestamp").takeIf { it > 0L } ?: System.currentTimeMillis(),
                        expiresAt = c.optLong("expiresAt", "expires_at")
                    )
                )
                count++
            }
        }
        return count
    }

    private fun copyStatuses(legacyDb: SQLiteDatabase, targetDb: AppDatabase): Int {
        if (!hasTable(legacyDb, "statuses")) return 0
        var count = 0
        legacyDb.rawQuery("SELECT * FROM statuses", null).use { c ->
            while (c.moveToNext()) {
                val sid = c.str("statusId", "status_id")
                if (sid.isBlank()) continue
                targetDb.statusDao().upsertSync(
                    StatusEntity(
                        statusId = sid,
                        ownerKeyId = c.str("ownerKeyId", "owner_key_id"),
                        ownerName = c.str("ownerName", "owner_name"),
                        isMine = c.bool("isMine", "is_mine"),
                        type = c.str("type").ifBlank { StatusType.TEXT.name },
                        captionCipher = c.str("captionCipher", "caption_cipher"),
                        captionIv = c.str("captionIv", "caption_iv"),
                        mediaEncPath = c.optStr("mediaEncPath", "media_enc_path"),
                        backgroundColorHex = c.long("backgroundColorHex", "background_color_hex").takeIf { it != 0L } ?: 0xFF008069L,
                        timestamp = c.long("timestamp").takeIf { it > 0L } ?: System.currentTimeMillis(),
                        expiresAt = c.long("expiresAt", "expires_at").takeIf { it > 0L } ?: (System.currentTimeMillis() + 86_400_000L),
                        isViewed = c.bool("isViewed", "is_viewed")
                    )
                )
                count++
            }
        }
        return count
    }

    private fun copyCallRecords(legacyDb: SQLiteDatabase, targetDb: AppDatabase): Int {
        if (!hasTable(legacyDb, "call_records")) return 0
        var count = 0
        legacyDb.rawQuery("SELECT * FROM call_records", null).use { c ->
            while (c.moveToNext()) {
                val cid = c.str("callId", "call_id")
                if (cid.isBlank()) continue
                targetDb.callRecordDao().insertSync(
                    CallRecordEntity(
                        callId = cid,
                        peerKeyId = c.str("peerKeyId", "peer_key_id"),
                        peerName = c.str("peerName", "peer_name"),
                        peerAvatarEncPath = c.optStr("peerAvatarEncPath", "peer_avatar_enc_path"),
                        direction = c.str("direction").ifBlank { CallDirection.OUTGOING.name },
                        callType = c.str("callType", "call_type").ifBlank { CallType.VOICE.name },
                        durationSeconds = c.long("durationSeconds", "duration_seconds"),
                        timestamp = c.long("timestamp").takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                )
                count++
            }
        }
        return count
    }

    private fun Cursor.idx(vararg names: String): Int {
        for (n in names) {
            val i = getColumnIndex(n)
            if (i >= 0) return i
        }
        return -1
    }

    private fun Cursor.str(vararg names: String): String {
        val i = idx(*names)
        return if (i >= 0 && !isNull(i)) getString(i).orEmpty() else ""
    }

    private fun Cursor.optStr(vararg names: String): String? {
        val i = idx(*names)
        return if (i >= 0 && !isNull(i)) getString(i)?.takeIf { it.isNotEmpty() } else null
    }

    private fun Cursor.int(vararg names: String): Int {
        val i = idx(*names)
        return if (i >= 0 && !isNull(i)) getInt(i) else 0
    }

    private fun Cursor.long(vararg names: String): Long {
        val i = idx(*names)
        return if (i >= 0 && !isNull(i)) getLong(i) else 0L
    }

    private fun Cursor.optLong(vararg names: String): Long? {
        val i = idx(*names)
        return if (i >= 0 && !isNull(i)) getLong(i) else null
    }

    private fun Cursor.bool(vararg names: String): Boolean = int(*names) != 0
}
