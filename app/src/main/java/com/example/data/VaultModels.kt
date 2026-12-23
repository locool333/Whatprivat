package com.example.data

data class ContactUi(
    val keyId: String,
    val displayName: String,
    val aboutText: String,
    val publicKeyBase64: String,
    val signalIdentityKeyBase64: String? = null,
    val avatarEncPath: String?,
    val lanHost: String?,
    val lanPort: Int,
    val isOnline: Boolean,
    val lastSeenAt: Long,
    val isFavorite: Boolean,
    val isMuted: Boolean,
    val isBlocked: Boolean,
    val isVerified: Boolean,
    val isSelf: Boolean
)

data class ConversationUi(
    val conversationId: String,
    val title: String,
    val peerKeyId: String?,
    val isGroup: Boolean,
    val isSelf: Boolean,
    val memberKeyIds: List<String>,
    val avatarEncPath: String?,
    val lastMessagePreview: String,
    val lastMessageType: MessageType,
    val lastMessageAt: Long,
    val lastMessageFromMe: Boolean,
    val lastMessageStatus: MessageDeliveryStatus,
    val unreadCount: Int,
    val isPinned: Boolean,
    val isMuted: Boolean,
    val isFavorite: Boolean,
    val isArchived: Boolean = false,
    val wallpaperEncPath: String? = null,
    val wallpaperTintHex: Long = 0L,
    val peerLastSeenAt: Long = 0L,
    val isOnline: Boolean,
    val disappearingSeconds: Long,
    val draftText: String
)

data class MessageUi(
    val messageId: String,
    val conversationId: String,
    val senderKeyId: String,
    val isFromMe: Boolean,
    val type: MessageType,
    val text: String,
    val mediaEncPath: String?,
    val mediaMimeType: String?,
    val mediaDurationMs: Long,
    val mediaSizeBytes: Long,
    val mediaFileName: String?,
    val waveform: List<Float>,
    val replyToMessageId: String?,
    val replyToPreview: String,
    val replyToSenderName: String?,
    val reactions: Map<String, String>,
    val deliveryStatus: MessageDeliveryStatus,
    val isStarred: Boolean,
    val isDeleted: Boolean,
    val timestamp: Long,
    val expiresAt: Long?
)

data class StatusUi(
    val statusId: String,
    val ownerKeyId: String,
    val ownerName: String,
    val isMine: Boolean,
    val type: StatusType,
    val caption: String,
    val mediaEncPath: String?,
    val backgroundColorHex: Long,
    val timestamp: Long,
    val expiresAt: Long,
    val isViewed: Boolean
)

data class StatusGroupUi(
    val ownerKeyId: String,
    val ownerName: String,
    val isMine: Boolean,
    val statuses: List<StatusUi>,
    val hasUnviewed: Boolean
)

data class CallRecordUi(
    val callId: String,
    val peerKeyId: String,
    val peerName: String,
    val peerAvatarEncPath: String?,
    val direction: CallDirection,
    val callType: CallType,
    val durationSeconds: Long,
    val timestamp: Long
)

data class DiscoveredPeer(
    val keyId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val host: String,
    val port: Int,
    val serviceName: String,
    val discoveredAt: Long = System.currentTimeMillis()
)
