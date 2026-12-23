package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MessageType {
    TEXT, IMAGE, VIDEO, VOICE, DOCUMENT, CONTACT_KEY, SYSTEM, STICKER
}

enum class MessageDeliveryStatus {
    PENDING, SENT, DELIVERED, READ
}

enum class StatusType {
    TEXT, IMAGE, VIDEO
}

enum class CallDirection {
    INCOMING, OUTGOING, MISSED
}

enum class CallType {
    VOICE, VIDEO
}

@Entity(
    tableName = "contacts",
    indices = [
        Index(value = ["isOnline"]),
        Index(value = ["isSelf"])
    ]
)
data class ContactEntity(
    @PrimaryKey val keyId: String,
    val displayName: String,
    val aboutText: String = "",
    val publicKeyBase64: String = "",
    val signalIdentityKeyBase64: String? = null,
    val avatarEncPath: String? = null,
    val lanHost: String? = null,
    val lanPort: Int = 0,
    val isOnline: Boolean = false,
    val lastSeenAt: Long = 0L,
    val isFavorite: Boolean = false,
    val isMuted: Boolean = false,
    val isBlocked: Boolean = false,
    val isVerified: Boolean = false,
    val isSelf: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "conversations",
    indices = [
        Index(value = ["isArchived", "isPinned", "lastMessageAt"])
    ]
)
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    val title: String,
    val peerKeyId: String? = null,
    val isGroup: Boolean = false,
    val isSelf: Boolean = false,
    val memberKeyIdsCsv: String = "",
    val avatarEncPath: String? = null,
    val lastMessageCipher: String = "",
    val lastMessageIv: String = "",
    val lastMessageType: String = MessageType.TEXT.name,
    val lastMessageAt: Long = System.currentTimeMillis(),
    val lastMessageFromMe: Boolean = false,
    val lastMessageStatus: String = MessageDeliveryStatus.SENT.name,
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val wallpaperEncPath: String? = null,
    val wallpaperTintHex: Long = 0L,
    val disappearingSeconds: Long = 0L,
    val draftTextCipher: String = "",
    val draftTextIv: String = ""
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationId", "timestamp"]),
        Index(value = ["isStarred", "timestamp"]),
        Index(value = ["isFromMe", "deliveryStatus"])
    ]
)
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val senderKeyId: String,
    val isFromMe: Boolean,
    val type: String = MessageType.TEXT.name,
    val contentCipher: String = "",
    val contentIv: String = "",
    val mediaEncPath: String? = null,
    val mediaMimeType: String? = null,
    val mediaDurationMs: Long = 0L,
    val mediaSizeBytes: Long = 0L,
    val mediaFileName: String? = null,
    val waveformCsv: String = "",
    val replyToMessageId: String? = null,
    val replyToPreviewCipher: String = "",
    val replyToPreviewIv: String = "",
    val replyToSenderName: String? = null,
    val reactionsJson: String = "",
    val deliveryStatus: String = MessageDeliveryStatus.SENT.name,
    val isStarred: Boolean = false,
    val isDeleted: Boolean = false,
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val expiresAt: Long? = null
)

@Entity(tableName = "statuses")
data class StatusEntity(
    @PrimaryKey val statusId: String,
    val ownerKeyId: String,
    val ownerName: String,
    val isMine: Boolean,
    val type: String = StatusType.TEXT.name,
    val captionCipher: String = "",
    val captionIv: String = "",
    val mediaEncPath: String? = null,
    val backgroundColorHex: Long = 0xFF008069L,
    val timestamp: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 86_400_000L,
    val isViewed: Boolean = false
)

@Entity(tableName = "call_records")
data class CallRecordEntity(
    @PrimaryKey val callId: String,
    val peerKeyId: String,
    val peerName: String,
    val peerAvatarEncPath: String? = null,
    val direction: String = CallDirection.OUTGOING.name,
    val callType: String = CallType.VOICE.name,
    val durationSeconds: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)
