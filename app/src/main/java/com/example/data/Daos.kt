package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY isSelf DESC, isFavorite DESC, displayName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts")
    suspend fun getAllSnapshot(): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE keyId = :keyId LIMIT 1")
    suspend fun getById(keyId: String): ContactEntity?

    @Query("SELECT * FROM contacts WHERE keyId = :keyId LIMIT 1")
    fun observeById(keyId: String): Flow<ContactEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(contact: ContactEntity)

    @Query("UPDATE contacts SET isOnline = :online, lanHost = :host, lanPort = :port, lastSeenAt = :seenAt WHERE keyId = :keyId")
    suspend fun updatePresence(keyId: String, online: Boolean, host: String?, port: Int, seenAt: Long)

    @Query("UPDATE contacts SET isOnline = 0 WHERE isSelf = 0")
    suspend fun clearAllOnlineFlags()

    @Query("UPDATE contacts SET signalIdentityKeyBase64 = :identityKeyBase64 WHERE keyId = :keyId")
    suspend fun updateSignalIdentity(keyId: String, identityKeyBase64: String?)

    @Query("UPDATE contacts SET isVerified = :verified WHERE keyId = :keyId")
    suspend fun setVerified(keyId: String, verified: Boolean)

    @Query("UPDATE contacts SET isFavorite = :favorite WHERE keyId = :keyId")
    suspend fun setFavorite(keyId: String, favorite: Boolean)

    @Query("UPDATE contacts SET isMuted = :muted WHERE keyId = :keyId")
    suspend fun setMuted(keyId: String, muted: Boolean)

    @Query("UPDATE contacts SET isBlocked = :blocked WHERE keyId = :keyId")
    suspend fun setBlocked(keyId: String, blocked: Boolean)

    @Query("DELETE FROM contacts")
    suspend fun deleteAll()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, lastMessageAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations")
    suspend fun getAllSnapshot(): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE conversationId = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE conversationId = :id LIMIT 1")
    fun observeById(id: String): Flow<ConversationEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(conversation: ConversationEntity)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE conversationId = :id")
    suspend fun clearUnread(id: String)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE conversationId = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE conversations SET isMuted = :muted WHERE conversationId = :id")
    suspend fun setMuted(id: String, muted: Boolean)

    @Query("UPDATE conversations SET isFavorite = :favorite WHERE conversationId = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE conversations SET isArchived = :archived WHERE conversationId = :id")
    suspend fun setArchived(id: String, archived: Boolean)

    @Query("UPDATE conversations SET wallpaperEncPath = :encPath, wallpaperTintHex = :tintHex WHERE conversationId = :id")
    suspend fun setWallpaper(id: String, encPath: String?, tintHex: Long)

    @Query("UPDATE conversations SET disappearingSeconds = :seconds WHERE conversationId = :id")
    suspend fun setDisappearing(id: String, seconds: Long)

    @Query("UPDATE conversations SET draftTextCipher = :cipher, draftTextIv = :iv WHERE conversationId = :id")
    suspend fun updateDraft(id: String, cipher: String, iv: String)

    @Query("DELETE FROM conversations WHERE conversationId = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    fun observeForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM (SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC LIMIT :limit) ORDER BY timestamp ASC")
    fun observeLatestForConversation(conversationId: String, limit: Int): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND timestamp < :beforeTimestamp ORDER BY timestamp DESC LIMIT :limit")
    suspend fun loadMessagesBefore(conversationId: String, beforeTimestamp: Long, limit: Int): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :conversationId")
    suspend fun countForConversation(conversationId: String): Int

    @Query("SELECT * FROM messages")
    suspend fun getAllSnapshot(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE isFromMe = 1 AND isDeleted = 0 AND deliveryStatus = 'PENDING' ORDER BY timestamp ASC")
    suspend fun getPendingOutgoingMessages(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND isDeleted = 0 AND type IN ('IMAGE', 'VIDEO') ORDER BY timestamp DESC")
    fun observeMediaForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE isStarred = 1 AND isDeleted = 0 ORDER BY timestamp DESC")
    fun observeStarred(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE messageId = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(message: MessageEntity)

    @Query("UPDATE messages SET deliveryStatus = :status WHERE messageId = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE messages SET contentCipher = :contentCipher, contentIv = :contentIv, isEdited = 1, editedAt = :editedAt WHERE messageId = :id")
    suspend fun updateEditedContent(id: String, contentCipher: String, contentIv: String, editedAt: Long)

    @Query("UPDATE messages SET deliveryStatus = 'READ' WHERE conversationId = :conversationId AND isFromMe = 0 AND deliveryStatus != 'READ'")
    suspend fun markConversationIncomingRead(conversationId: String)

    @Query("UPDATE messages SET isStarred = :starred WHERE messageId = :id")
    suspend fun setStarred(id: String, starred: Boolean)

    @Query("UPDATE messages SET reactionsJson = :reactionsJson WHERE messageId = :id")
    suspend fun updateReactions(id: String, reactionsJson: String)

    @Query("UPDATE messages SET isDeleted = 1, contentCipher = '', contentIv = '', mediaEncPath = NULL WHERE messageId = :id")
    suspend fun softDelete(id: String)

    @Query("SELECT mediaEncPath FROM messages WHERE conversationId = :conversationId AND mediaEncPath IS NOT NULL")
    suspend fun getMediaPathsForConversation(conversationId: String): List<String>

    @Query("SELECT mediaEncPath FROM messages WHERE expiresAt IS NOT NULL AND expiresAt <= :now AND mediaEncPath IS NOT NULL")
    suspend fun getExpiredMediaPaths(now: Long): List<String>

    @Query("DELETE FROM messages WHERE expiresAt IS NOT NULL AND expiresAt <= :now")
    suspend fun purgeExpired(now: Long)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteByConversation(conversationId: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun countAll(): Int
}

@Dao
interface StatusDao {
    @Query("SELECT * FROM statuses WHERE expiresAt > :now ORDER BY timestamp DESC")
    fun observeActive(now: Long): Flow<List<StatusEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(status: StatusEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(status: StatusEntity)

    @Query("UPDATE statuses SET isViewed = 1 WHERE statusId = :id")
    suspend fun markViewed(id: String)

    @Query("SELECT * FROM statuses WHERE statusId = :id LIMIT 1")
    suspend fun getById(id: String): StatusEntity?

    @Query("SELECT mediaEncPath FROM statuses WHERE expiresAt <= :now AND mediaEncPath IS NOT NULL")
    suspend fun getExpiredMediaPaths(now: Long): List<String>

    @Query("DELETE FROM statuses WHERE statusId = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM statuses WHERE expiresAt <= :now")
    suspend fun purgeExpired(now: Long)

    @Query("DELETE FROM statuses")
    suspend fun deleteAll()
}

@Dao
interface CallRecordDao {
    @Query("SELECT * FROM call_records ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<CallRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: CallRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSync(record: CallRecordEntity)

    @Query("DELETE FROM call_records")
    suspend fun deleteAll()
}
