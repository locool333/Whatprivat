package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.crypto.CryptoEngine
import com.example.crypto.LockCredentialRecord
import com.example.crypto.SignalProtocolManager
import com.example.crypto.SignalPublicPreKeyBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class VaultRepository(
    private val context: Context,
    private val db: AppDatabase,
    val prefs: PreferencesStore,
    val mediaVault: MediaVaultManager
) {
    val signalManager: SignalProtocolManager = SignalProtocolManager(RoomSignalPersistenceBridge(db.signalStateDao()))
    private val textDecryptCache = ConcurrentHashMap<String, String>()

    fun clearRuntimeCaches() {
        textDecryptCache.clear()
        mediaVault.clearMemoryCaches()
    }

    private fun decryptCached(cipher: String, iv: String): String {
        if (cipher.isEmpty() || iv.isEmpty()) return ""
        val key = "$cipher|$iv"
        textDecryptCache[key]?.let { return it }
        val plain = CryptoEngine.decryptLocalString(cipher, iv)
        if (textDecryptCache.size > 600) textDecryptCache.clear()
        textDecryptCache[key] = plain
        return plain
    }

    val profileFlow: Flow<UserProfile> = prefs.profileFlow

    val contactsFlow: Flow<List<ContactUi>> = db.contactDao().observeAll().map { list ->
        list.map { it.toUi() }
    }.flowOn(Dispatchers.IO)

    val conversationsFlow: Flow<List<ConversationUi>> = combine(
        db.conversationDao().observeAll(),
        db.contactDao().observeAll()
    ) { convList, contactList ->
        val peerMap = contactList.associateBy { it.keyId }
        convList.map { entity ->
            val preview = decryptCached(entity.lastMessageCipher, entity.lastMessageIv)
            val draft = decryptCached(entity.draftTextCipher, entity.draftTextIv)
            val peer = entity.peerKeyId?.let { peerMap[it] }
            ConversationUi(
                conversationId = entity.conversationId,
                title = entity.title,
                peerKeyId = entity.peerKeyId,
                isGroup = entity.isGroup,
                isSelf = entity.isSelf,
                memberKeyIds = entity.memberKeyIdsCsv.split(",").filter { it.isNotBlank() },
                avatarEncPath = peer?.avatarEncPath ?: entity.avatarEncPath,
                lastMessagePreview = preview,
                lastMessageType = runCatching { MessageType.valueOf(entity.lastMessageType) }
                    .getOrDefault(MessageType.TEXT),
                lastMessageAt = entity.lastMessageAt,
                lastMessageFromMe = entity.lastMessageFromMe,
                lastMessageStatus = runCatching { MessageDeliveryStatus.valueOf(entity.lastMessageStatus) }
                    .getOrDefault(MessageDeliveryStatus.SENT),
                unreadCount = entity.unreadCount,
                isPinned = entity.isPinned,
                isMuted = entity.isMuted,
                isFavorite = entity.isFavorite,
                isArchived = entity.isArchived,
                wallpaperEncPath = entity.wallpaperEncPath,
                wallpaperTintHex = entity.wallpaperTintHex,
                peerLastSeenAt = peer?.lastSeenAt ?: 0L,
                isOnline = peer?.isOnline ?: false,
                disappearingSeconds = entity.disappearingSeconds,
                draftText = draft
            )
        }
    }.flowOn(Dispatchers.IO)

    val activeStatusesFlow: Flow<List<StatusUi>> =
        db.statusDao().observeActive(System.currentTimeMillis()).map { list ->
            list.map { entity ->
                StatusUi(
                    statusId = entity.statusId,
                    ownerKeyId = entity.ownerKeyId,
                    ownerName = entity.ownerName,
                    isMine = entity.isMine,
                    type = runCatching { StatusType.valueOf(entity.type) }.getOrDefault(StatusType.TEXT),
                    caption = CryptoEngine.decryptLocalString(entity.captionCipher, entity.captionIv),
                    mediaEncPath = entity.mediaEncPath,
                    backgroundColorHex = entity.backgroundColorHex,
                    timestamp = entity.timestamp,
                    expiresAt = entity.expiresAt,
                    isViewed = entity.isViewed
                )
            }
        }.flowOn(Dispatchers.IO)

    val callRecordsFlow: Flow<List<CallRecordUi>> = db.callRecordDao().observeAll().map { list ->
        list.map { entity ->
            CallRecordUi(
                callId = entity.callId,
                peerKeyId = entity.peerKeyId,
                peerName = entity.peerName,
                peerAvatarEncPath = entity.peerAvatarEncPath,
                direction = runCatching { CallDirection.valueOf(entity.direction) }
                    .getOrDefault(CallDirection.OUTGOING),
                callType = runCatching { CallType.valueOf(entity.callType) }
                    .getOrDefault(CallType.VOICE),
                durationSeconds = entity.durationSeconds,
                timestamp = entity.timestamp
            )
        }
    }.flowOn(Dispatchers.IO)

    fun observeMessages(conversationId: String): Flow<List<MessageUi>> =
        db.messageDao().observeForConversation(conversationId).map { list -> list.map { it.toUi() } }.flowOn(Dispatchers.IO)

    fun observeLatestMessages(conversationId: String, limit: Int): Flow<List<MessageUi>> =
        db.messageDao().observeLatestForConversation(conversationId, limit)
            .map { list -> list.map { it.toUi() } }
            .flowOn(Dispatchers.IO)

    suspend fun loadOlderMessages(conversationId: String, beforeTimestamp: Long, limit: Int): List<MessageUi> =
        withContext(Dispatchers.IO) {
            db.messageDao().loadMessagesBefore(conversationId, beforeTimestamp, limit)
                .asReversed()
                .map { it.toUi() }
        }

    suspend fun countMessagesForConversation(conversationId: String): Int =
        withContext(Dispatchers.IO) {
            db.messageDao().countForConversation(conversationId)
        }

    fun observeMediaForConversation(conversationId: String): Flow<List<MessageUi>> =
        db.messageDao().observeMediaForConversation(conversationId).map { list -> list.map { it.toUi() } }.flowOn(Dispatchers.IO)

    fun observeStarredMessages(): Flow<List<MessageUi>> =
        db.messageDao().observeStarred().map { list -> list.map { it.toUi() } }.flowOn(Dispatchers.IO)

    fun observeContact(keyId: String): Flow<ContactUi?> =
        db.contactDao().observeById(keyId).map { it?.toUi() }.flowOn(Dispatchers.IO)

    suspend fun getContact(keyId: String): ContactEntity? = db.contactDao().getById(keyId)

    suspend fun getConversation(conversationId: String): ConversationEntity? =
        db.conversationDao().getById(conversationId)

    suspend fun initializeSignalIdentity(): SignalPublicPreKeyBundle = withContext(Dispatchers.IO) {
        signalManager.initialize()
    }

    suspend fun completeOnboarding(
        displayName: String,
        aboutText: String,
        avatarUri: Uri?,
        selfConversationTitle: String,
        operatingMode: AppOperatingMode = AppOperatingMode.STANDARD_LAN,
        lockRecord: LockCredentialRecord? = null,
        biometricEnabled: Boolean = false
    ): UserProfile = withContext(Dispatchers.IO) {
        val keyMat = CryptoEngine.generateIdentityKeyMaterial()
        val signalBundle = signalManager.initialize()
        val avatarEncPath = avatarUri?.let { mediaVault.importAndEncryptUri(it, "jpg")?.encPath }
        prefs.saveNewIdentity(
            displayName = displayName,
            aboutText = aboutText,
            avatarEncPath = avatarEncPath,
            keyId = keyMat.keyId,
            publicKeyBase64 = keyMat.publicKeyBase64,
            privateKeyBase64 = keyMat.privateKeyBase64,
            operatingMode = operatingMode,
            lockRecord = lockRecord,
            biometricEnabled = biometricEnabled
        )
        db.contactDao().upsert(
            ContactEntity(
                keyId = keyMat.keyId,
                displayName = displayName.trim(),
                aboutText = aboutText.trim(),
                publicKeyBase64 = keyMat.publicKeyBase64,
                signalIdentityKeyBase64 = signalBundle.identityKeyBase64,
                avatarEncPath = avatarEncPath,
                isOnline = true,
                isVerified = true,
                isSelf = true
            )
        )
        db.conversationDao().upsert(
            ConversationEntity(
                conversationId = selfConversationId(keyMat.keyId),
                title = selfConversationTitle,
                peerKeyId = keyMat.keyId,
                isGroup = false,
                isSelf = true,
                avatarEncPath = avatarEncPath,
                isPinned = true,
                lastMessageAt = System.currentTimeMillis()
            )
        )
        prefs.getProfileSnapshot()
    }

    suspend fun updateMyProfile(displayName: String, aboutText: String, avatarUri: Uri?) {
        val profile = prefs.getProfileSnapshot()
        val newAvatarPath = if (avatarUri != null) {
            mediaVault.importAndEncryptUri(avatarUri, "jpg")?.encPath
        } else {
            profile.avatarEncPath
        }
        prefs.updateProfileDetails(displayName, aboutText, newAvatarPath)
        db.contactDao().getById(profile.keyId)?.let { selfContact ->
            db.contactDao().upsert(
                selfContact.copy(
                    displayName = displayName.trim(),
                    aboutText = aboutText.trim(),
                    avatarEncPath = newAvatarPath
                )
            )
        }
    }

    suspend fun addOrUpdatePeer(
        keyId: String,
        displayName: String,
        publicKeyBase64: String,
        lanHost: String? = null,
        lanPort: Int = 0,
        aboutText: String = "",
        isOnline: Boolean = false,
        signalIdentityKeyBase64: String? = null
    ): ConversationEntity {
        val normalizedId = keyId.trim().uppercase()
        val existing = db.contactDao().getById(normalizedId)
        val contact = ContactEntity(
            keyId = normalizedId,
            displayName = displayName.trim().ifEmpty { normalizedId },
            aboutText = aboutText.ifEmpty { existing?.aboutText.orEmpty() },
            publicKeyBase64 = publicKeyBase64.ifEmpty { existing?.publicKeyBase64.orEmpty() },
            signalIdentityKeyBase64 = signalIdentityKeyBase64 ?: existing?.signalIdentityKeyBase64,
            avatarEncPath = existing?.avatarEncPath,
            lanHost = lanHost?.takeIf { it.isNotBlank() } ?: existing?.lanHost,
            lanPort = if (lanPort in 1..65535) lanPort else existing?.lanPort ?: 0,
            isOnline = isOnline,
            lastSeenAt = if (isOnline) System.currentTimeMillis() else existing?.lastSeenAt ?: 0L,
            isFavorite = existing?.isFavorite ?: false,
            isMuted = existing?.isMuted ?: false,
            isBlocked = existing?.isBlocked ?: false,
            isVerified = existing?.isVerified ?: false,
            isSelf = false
        )
        db.contactDao().upsert(contact)

        val convId = peerConversationId(normalizedId)
        val existingConv = db.conversationDao().getById(convId)
        val conv = existingConv?.copy(title = contact.displayName) ?: ConversationEntity(
            conversationId = convId,
            title = contact.displayName,
            peerKeyId = normalizedId,
            isGroup = false,
            isSelf = false,
            lastMessageAt = System.currentTimeMillis(),
            disappearingSeconds = prefs.getProfileSnapshot().defaultDisappearingSeconds
        )
        db.conversationDao().upsert(conv)
        return conv
    }

    suspend fun approvePeerIdentityChange(peerKeyId: String, newIdentityKeyBase64: String) =
        withContext(Dispatchers.IO) {
            val norm = peerKeyId.trim().uppercase()
            signalManager.approveIdentityKeyChange(norm, newIdentityKeyBase64)
            db.contactDao().updateSignalIdentity(norm, newIdentityKeyBase64)
            db.contactDao().setVerified(norm, false)
        }

    suspend fun createGroupConversation(title: String, memberKeyIds: List<String>): ConversationEntity {
        val profile = prefs.getProfileSnapshot()
        val allMembers = (memberKeyIds + profile.keyId).distinct()
        val convId = "grp_${UUID.randomUUID().toString().take(8)}"
        val conv = ConversationEntity(
            conversationId = convId,
            title = title.trim(),
            peerKeyId = null,
            isGroup = true,
            isSelf = false,
            memberKeyIdsCsv = allMembers.joinToString(","),
            lastMessageAt = System.currentTimeMillis(),
            disappearingSeconds = profile.defaultDisappearingSeconds
        )
        db.conversationDao().upsert(conv)
        return conv
    }

    suspend fun updatePeerPresence(keyId: String, online: Boolean, host: String?, port: Int) {
        db.contactDao().updatePresence(keyId, online, host, port, System.currentTimeMillis())
    }

    suspend fun clearAllPeerOnlineFlags() {
        db.contactDao().clearAllOnlineFlags()
    }

    suspend fun getAllContactsSnapshot(): List<ContactEntity> = db.contactDao().getAllSnapshot()

    suspend fun getPendingOutgoingMessages(): List<MessageEntity> = db.messageDao().getPendingOutgoingMessages()

    suspend fun sendMessage(
        conversationId: String,
        type: MessageType,
        text: String,
        mediaEncPath: String? = null,
        mediaMimeType: String? = null,
        mediaDurationMs: Long = 0L,
        mediaSizeBytes: Long = 0L,
        mediaFileName: String? = null,
        waveform: List<Float> = emptyList(),
        replyTo: MessageUi? = null,
        initialStatus: MessageDeliveryStatus = MessageDeliveryStatus.SENT
    ): MessageEntity {
        val profile = prefs.getProfileSnapshot()
        val conv = db.conversationDao().getById(conversationId)
        val encText = CryptoEngine.encryptLocalString(text)
        val replyPreviewEnc = replyTo?.let { CryptoEngine.encryptLocalString(it.text.ifBlank { it.type.name }) }
        val now = System.currentTimeMillis()
        val expiresAt = conv?.disappearingSeconds?.takeIf { it > 0L }?.let { now + it * 1000L }

        val msg = MessageEntity(
            messageId = UUID.randomUUID().toString(),
            conversationId = conversationId,
            senderKeyId = profile.keyId,
            isFromMe = true,
            type = type.name,
            contentCipher = encText.ciphertextBase64,
            contentIv = encText.ivBase64,
            mediaEncPath = mediaEncPath,
            mediaMimeType = mediaMimeType,
            mediaDurationMs = mediaDurationMs,
            mediaSizeBytes = mediaSizeBytes,
            mediaFileName = mediaFileName,
            waveformCsv = waveform.joinToString(",") { "%.2f".format(it) },
            replyToMessageId = replyTo?.messageId,
            replyToPreviewCipher = replyPreviewEnc?.ciphertextBase64.orEmpty(),
            replyToPreviewIv = replyPreviewEnc?.ivBase64.orEmpty(),
            replyToSenderName = replyTo?.let { if (it.isFromMe) profile.displayName else conv?.title },
            deliveryStatus = if (conv?.isSelf == true) MessageDeliveryStatus.READ.name else initialStatus.name,
            timestamp = now,
            expiresAt = expiresAt
        )
        db.messageDao().upsert(msg)
        if (conv != null) {
            db.conversationDao().upsert(
                conv.copy(
                    lastMessageCipher = encText.ciphertextBase64,
                    lastMessageIv = encText.ivBase64,
                    lastMessageType = type.name,
                    lastMessageAt = now,
                    lastMessageFromMe = true,
                    lastMessageStatus = msg.deliveryStatus,
                    draftTextCipher = "",
                    draftTextIv = ""
                )
            )
        }
        return msg
    }

    suspend fun saveIncomingMessage(
        messageId: String,
        senderKeyId: String,
        senderName: String,
        senderPubKeyBase64: String,
        senderHost: String?,
        senderPort: Int,
        type: MessageType,
        plaintext: String,
        mediaBytes: ByteArray? = null,
        mediaMimeType: String? = null,
        mediaFileName: String? = null,
        mediaDurationMs: Long = 0L,
        waveform: List<Float> = emptyList(),
        timestamp: Long = System.currentTimeMillis(),
        isActiveConversation: Boolean = false,
        senderSignalIdentityKeyBase64: String? = null
    ) {
        if (db.messageDao().getById(messageId) != null) return
        val contact = db.contactDao().getById(senderKeyId)
        if (contact?.isBlocked == true) return
        val conv = addOrUpdatePeer(
            keyId = senderKeyId,
            displayName = contact?.displayName ?: senderName,
            publicKeyBase64 = senderPubKeyBase64,
            lanHost = senderHost,
            lanPort = senderPort,
            isOnline = true,
            signalIdentityKeyBase64 = senderSignalIdentityKeyBase64
        )
        val storedMedia = if (mediaBytes != null && mediaBytes.isNotEmpty()) {
            mediaVault.encryptAndStoreBytes(
                rawBytes = mediaBytes,
                mimeType = mediaMimeType ?: "application/octet-stream",
                fileName = mediaFileName ?: "media_${System.currentTimeMillis()}",
                durationMs = mediaDurationMs
            )
        } else null

        val encText = CryptoEngine.encryptLocalString(plaintext)
        val expiresAt = conv.disappearingSeconds.takeIf { it > 0L }?.let { timestamp + it * 1000L }
        val msg = MessageEntity(
            messageId = messageId,
            conversationId = conv.conversationId,
            senderKeyId = senderKeyId,
            isFromMe = false,
            type = type.name,
            contentCipher = encText.ciphertextBase64,
            contentIv = encText.ivBase64,
            mediaEncPath = storedMedia?.encPath,
            mediaMimeType = storedMedia?.mimeType ?: mediaMimeType,
            mediaDurationMs = mediaDurationMs,
            mediaSizeBytes = storedMedia?.sizeBytes ?: 0L,
            mediaFileName = storedMedia?.fileName ?: mediaFileName,
            waveformCsv = waveform.joinToString(",") { "%.2f".format(it) },
            deliveryStatus = if (isActiveConversation) MessageDeliveryStatus.READ.name else MessageDeliveryStatus.DELIVERED.name,
            timestamp = timestamp,
            expiresAt = expiresAt
        )
        db.messageDao().upsert(msg)
        db.conversationDao().upsert(
            conv.copy(
                lastMessageCipher = encText.ciphertextBase64,
                lastMessageIv = encText.ivBase64,
                lastMessageType = type.name,
                lastMessageAt = timestamp,
                lastMessageFromMe = false,
                lastMessageStatus = msg.deliveryStatus,
                unreadCount = if (isActiveConversation) 0 else conv.unreadCount + 1
            )
        )
    }

    suspend fun updateMessageStatus(messageId: String, status: MessageDeliveryStatus) {
        db.messageDao().updateStatus(messageId, status.name)
    }

    suspend fun markConversationRead(conversationId: String) {
        db.conversationDao().clearUnread(conversationId)
        db.messageDao().markConversationIncomingRead(conversationId)
    }

    suspend fun toggleReaction(messageId: String, emoji: String, myKeyId: String) {
        val msg = db.messageDao().getById(messageId) ?: return
        val map = parseReactions(msg.reactionsJson).toMutableMap()
        if (map[myKeyId] == emoji) map.remove(myKeyId) else map[myKeyId] = emoji
        val json = JSONObject()
        map.forEach { (k, v) -> json.put(k, v) }
        db.messageDao().updateReactions(messageId, json.toString())
    }

    suspend fun toggleStar(messageId: String, currentlyStarred: Boolean) {
        db.messageDao().setStarred(messageId, !currentlyStarred)
    }

    suspend fun deleteMessage(messageId: String) {
        db.messageDao().getById(messageId)?.mediaEncPath?.let { path ->
            mediaVault.secureDeleteMedia(path)
        }
        db.messageDao().softDelete(messageId)
    }

    suspend fun editMessage(messageId: String, newText: String): MessageEntity? = withContext(Dispatchers.IO) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return@withContext null
        val existing = db.messageDao().getById(messageId) ?: return@withContext null
        if (existing.isDeleted || !existing.isFromMe) return@withContext null
        val enc = CryptoEngine.encryptLocalString(trimmed)
        val now = System.currentTimeMillis()
        db.messageDao().updateEditedContent(messageId, enc.ciphertextBase64, enc.ivBase64, now)
        val conv = db.conversationDao().getById(existing.conversationId)
        if (conv != null && conv.lastMessageAt <= existing.timestamp + 2L) {
            db.conversationDao().upsert(
                conv.copy(lastMessageCipher = enc.ciphertextBase64, lastMessageIv = enc.ivBase64)
            )
        }
        db.messageDao().getById(messageId)
    }

    suspend fun applyRemoteEdit(messageId: String, newText: String, editedAt: Long) = withContext(Dispatchers.IO) {
        val existing = db.messageDao().getById(messageId) ?: return@withContext
        if (existing.isDeleted) return@withContext
        val enc = CryptoEngine.encryptLocalString(newText)
        db.messageDao().updateEditedContent(messageId, enc.ciphertextBase64, enc.ivBase64, editedAt)
        val conv = db.conversationDao().getById(existing.conversationId)
        if (conv != null && conv.lastMessageAt <= existing.timestamp + 2L) {
            db.conversationDao().upsert(
                conv.copy(lastMessageCipher = enc.ciphertextBase64, lastMessageIv = enc.ivBase64)
            )
        }
    }

    suspend fun forwardMessage(source: MessageUi, targetConversationId: String): MessageEntity =
        withContext(Dispatchers.IO) {
            val copiedMedia = source.mediaEncPath?.let { path ->
                val bytes = mediaVault.decryptToBytes(path)
                if (bytes != null && bytes.isNotEmpty()) {
                    mediaVault.encryptAndStoreBytes(
                        rawBytes = bytes,
                        mimeType = source.mediaMimeType ?: "application/octet-stream",
                        fileName = source.mediaFileName ?: "fwd_${System.currentTimeMillis()}",
                        durationMs = source.mediaDurationMs,
                        stripMetadata = false
                    )
                } else null
            }
            sendMessage(
                conversationId = targetConversationId,
                type = source.type,
                text = source.text,
                mediaEncPath = copiedMedia?.encPath,
                mediaMimeType = copiedMedia?.mimeType ?: source.mediaMimeType,
                mediaDurationMs = source.mediaDurationMs,
                mediaSizeBytes = copiedMedia?.sizeBytes ?: source.mediaSizeBytes,
                mediaFileName = copiedMedia?.fileName ?: source.mediaFileName,
                waveform = source.waveform
            )
        }

    suspend fun saveDraft(conversationId: String, text: String) {
        if (text.isBlank()) {
            db.conversationDao().updateDraft(conversationId, "", "")
        } else {
            val enc = CryptoEngine.encryptLocalString(text)
            db.conversationDao().updateDraft(conversationId, enc.ciphertextBase64, enc.ivBase64)
        }
    }

    suspend fun togglePinConversation(conversationId: String, pinned: Boolean) {
        db.conversationDao().setPinned(conversationId, pinned)
    }

    suspend fun toggleMuteConversation(conversationId: String, muted: Boolean) {
        db.conversationDao().setMuted(conversationId, muted)
    }

    suspend fun toggleFavoriteConversation(conversationId: String, favorite: Boolean) {
        db.conversationDao().setFavorite(conversationId, favorite)
        db.conversationDao().getById(conversationId)?.peerKeyId?.let { peerId ->
            db.contactDao().setFavorite(peerId, favorite)
        }
    }

    suspend fun setArchivedConversation(conversationId: String, archived: Boolean) {
        db.conversationDao().setArchived(conversationId, archived)
    }

    suspend fun setConversationWallpaper(conversationId: String, encPath: String?, tintHex: Long) {
        db.conversationDao().setWallpaper(conversationId, encPath, tintHex)
    }

    suspend fun setDisappearingTimer(conversationId: String, seconds: Long) {
        db.conversationDao().setDisappearing(conversationId, seconds)
    }

    suspend fun clearConversation(conversationId: String) {
        db.messageDao().getMediaPathsForConversation(conversationId).forEach { path ->
            mediaVault.secureDeleteMedia(path)
        }
        db.messageDao().deleteByConversation(conversationId)
        val conv = db.conversationDao().getById(conversationId) ?: return
        db.conversationDao().upsert(
            conv.copy(
                lastMessageCipher = "",
                lastMessageIv = "",
                unreadCount = 0
            )
        )
    }

    suspend fun deleteConversation(conversationId: String) {
        db.messageDao().getMediaPathsForConversation(conversationId).forEach { path ->
            mediaVault.secureDeleteMedia(path)
        }
        db.messageDao().deleteByConversation(conversationId)
        db.conversationDao().deleteById(conversationId)
    }

    suspend fun setContactVerified(keyId: String, verified: Boolean) {
        db.contactDao().setVerified(keyId, verified)
    }

    suspend fun setContactBlocked(keyId: String, blocked: Boolean) {
        db.contactDao().setBlocked(keyId, blocked)
    }

    suspend fun postMyStatus(
        type: StatusType,
        caption: String,
        mediaEncPath: String? = null,
        backgroundColorHex: Long = 0xFF008069L
    ): StatusEntity {
        val profile = prefs.getProfileSnapshot()
        val encCaption = CryptoEngine.encryptLocalString(caption)
        val now = System.currentTimeMillis()
        val status = StatusEntity(
            statusId = UUID.randomUUID().toString(),
            ownerKeyId = profile.keyId,
            ownerName = profile.displayName,
            isMine = true,
            type = type.name,
            captionCipher = encCaption.ciphertextBase64,
            captionIv = encCaption.ivBase64,
            mediaEncPath = mediaEncPath,
            backgroundColorHex = backgroundColorHex,
            timestamp = now,
            expiresAt = now + 86_400_000L,
            isViewed = true
        )
        db.statusDao().upsert(status)
        return status
    }

    suspend fun saveIncomingStatus(
        statusId: String,
        ownerKeyId: String,
        ownerName: String,
        type: StatusType,
        caption: String,
        mediaBytes: ByteArray?,
        backgroundColorHex: Long,
        timestamp: Long
    ) {
        val mediaEncPath = if (mediaBytes != null && mediaBytes.isNotEmpty()) {
            val mime = if (type == StatusType.VIDEO) "video/mp4" else "image/jpeg"
            mediaVault.encryptAndStoreBytes(mediaBytes, mime, "status_${statusId.take(6)}").encPath
        } else null
        val encCaption = CryptoEngine.encryptLocalString(caption)
        db.statusDao().upsert(
            StatusEntity(
                statusId = statusId,
                ownerKeyId = ownerKeyId,
                ownerName = ownerName,
                isMine = false,
                type = type.name,
                captionCipher = encCaption.ciphertextBase64,
                captionIv = encCaption.ivBase64,
                mediaEncPath = mediaEncPath,
                backgroundColorHex = backgroundColorHex,
                timestamp = timestamp,
                expiresAt = timestamp + 86_400_000L,
                isViewed = false
            )
        )
    }

    suspend fun markStatusViewed(statusId: String) {
        db.statusDao().markViewed(statusId)
    }

    suspend fun deleteStatus(statusId: String) {
        db.statusDao().getById(statusId)?.mediaEncPath?.let { path ->
            mediaVault.secureDeleteMedia(path)
        }
        db.statusDao().deleteById(statusId)
    }

    suspend fun logCall(
        peerKeyId: String,
        peerName: String,
        peerAvatarEncPath: String?,
        direction: CallDirection,
        callType: CallType,
        durationSeconds: Long
    ) {
        db.callRecordDao().insert(
            CallRecordEntity(
                callId = UUID.randomUUID().toString(),
                peerKeyId = peerKeyId,
                peerName = peerName,
                peerAvatarEncPath = peerAvatarEncPath,
                direction = direction.name,
                callType = callType.name,
                durationSeconds = durationSeconds,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun purgeExpired() {
        val now = System.currentTimeMillis()
        db.messageDao().getExpiredMediaPaths(now).forEach { mediaVault.secureDeleteMedia(it) }
        db.statusDao().getExpiredMediaPaths(now).forEach { mediaVault.secureDeleteMedia(it) }
        db.messageDao().purgeExpired(now)
        db.statusDao().purgeExpired(now)
    }

    suspend fun exportEncryptedBackup(passphrase: String): File = withContext(Dispatchers.IO) {
        val profile = prefs.getProfileSnapshot()
        val contactsArr = JSONArray()
        db.contactDao().getAllSnapshot().forEach { c ->
            contactsArr.put(
                JSONObject().apply {
                    put("keyId", c.keyId)
                    put("displayName", c.displayName)
                    put("aboutText", c.aboutText)
                    put("publicKeyBase64", c.publicKeyBase64)
                    put("signalIdentityKeyBase64", c.signalIdentityKeyBase64.orEmpty())
                    put("isFavorite", c.isFavorite)
                    put("isVerified", c.isVerified)
                    put("isSelf", c.isSelf)
                }
            )
        }
        val convsArr = JSONArray()
        db.conversationDao().getAllSnapshot().forEach { conv ->
            convsArr.put(
                JSONObject().apply {
                    put("conversationId", conv.conversationId)
                    put("title", conv.title)
                    put("peerKeyId", conv.peerKeyId.orEmpty())
                    put("isGroup", conv.isGroup)
                    put("isSelf", conv.isSelf)
                    put("memberKeyIdsCsv", conv.memberKeyIdsCsv)
                    put("isPinned", conv.isPinned)
                    put("isFavorite", conv.isFavorite)
                    put("disappearingSeconds", conv.disappearingSeconds)
                }
            )
        }
        val msgsArr = JSONArray()
        db.messageDao().getAllSnapshot().forEach { m ->
            if (!m.isDeleted && m.mediaEncPath == null) {
                val plainText = CryptoEngine.decryptLocalString(m.contentCipher, m.contentIv)
                msgsArr.put(
                    JSONObject().apply {
                        put("messageId", m.messageId)
                        put("conversationId", m.conversationId)
                        put("senderKeyId", m.senderKeyId)
                        put("isFromMe", m.isFromMe)
                        put("type", m.type)
                        put("text", plainText)
                        put("isStarred", m.isStarred)
                        put("timestamp", m.timestamp)
                    }
                )
            }
        }
        val root = JSONObject().apply {
            put("app", "PrivChat")
            put("version", 3)
            put("exportedAt", System.currentTimeMillis())
            put("keyId", profile.keyId)
            put("displayName", profile.displayName)
            put("contacts", contactsArr)
            put("conversations", convsArr)
            put("messages", msgsArr)
        }
        mediaVault.exportPassphraseBackup(root.toString(), passphrase)
    }

    suspend fun importEncryptedBackup(encryptedBytes: ByteArray, passphrase: String): Int =
        withContext(Dispatchers.IO) {
            val plainBytes = CryptoEngine.decryptWithPassphrase(encryptedBytes, passphrase) ?: return@withContext -1
            val root = runCatching { JSONObject(String(plainBytes, Charsets.UTF_8)) }.getOrNull() ?: return@withContext -1
            if (root.optString("app") != "PrivChat") return@withContext -1
        var restored = 0
        root.optJSONArray("contacts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val kid = c.optString("keyId")
                if (kid.isBlank()) continue
                db.contactDao().upsert(
                    ContactEntity(
                        keyId = kid,
                        displayName = c.optString("displayName", kid),
                        aboutText = c.optString("aboutText"),
                        publicKeyBase64 = c.optString("publicKeyBase64"),
                        signalIdentityKeyBase64 = c.optString("signalIdentityKeyBase64").takeIf { it.isNotBlank() },
                        isFavorite = c.optBoolean("isFavorite"),
                        isVerified = c.optBoolean("isVerified"),
                        isSelf = c.optBoolean("isSelf")
                    )
                )
            }
        }
        root.optJSONArray("conversations")?.let { arr ->
            for (i in 0 until arr.length()) {
                val conv = arr.getJSONObject(i)
                val cid = conv.optString("conversationId")
                if (cid.isBlank()) continue
                db.conversationDao().upsert(
                    ConversationEntity(
                        conversationId = cid,
                        title = conv.optString("title"),
                        peerKeyId = conv.optString("peerKeyId").takeIf { it.isNotBlank() },
                        isGroup = conv.optBoolean("isGroup"),
                        isSelf = conv.optBoolean("isSelf"),
                        memberKeyIdsCsv = conv.optString("memberKeyIdsCsv"),
                        isPinned = conv.optBoolean("isPinned"),
                        isFavorite = conv.optBoolean("isFavorite"),
                        disappearingSeconds = conv.optLong("disappearingSeconds", 0L)
                    )
                )
            }
        }
        root.optJSONArray("messages")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                val text = m.optString("text")
                val enc = CryptoEngine.encryptLocalString(text)
                db.messageDao().upsert(
                    MessageEntity(
                        messageId = m.getString("messageId"),
                        conversationId = m.getString("conversationId"),
                        senderKeyId = m.optString("senderKeyId"),
                        isFromMe = m.optBoolean("isFromMe"),
                        type = m.optString("type", MessageType.TEXT.name),
                        contentCipher = enc.ciphertextBase64,
                        contentIv = enc.ivBase64,
                        isStarred = m.optBoolean("isStarred"),
                        deliveryStatus = MessageDeliveryStatus.READ.name,
                        timestamp = m.optLong("timestamp", System.currentTimeMillis())
                    )
                )
                restored++
            }
        }
        restored
    }

    suspend fun wipeEverything() = withContext(Dispatchers.IO) {
        signalManager.wipeAll()
        db.messageDao().deleteAll()
        db.conversationDao().deleteAll()
        db.contactDao().deleteAll()
        db.statusDao().deleteAll()
        db.callRecordDao().deleteAll()
        mediaVault.wipeAllMedia()
        prefs.clearAll()
        AppDatabase.closeAndEraseInstance(context)
        CryptoEngine.cryptographicEraseVaultKeys()
    }

    suspend fun buildPairingCodeAsync(profile: UserProfile, localAddress: String): String =
        withContext(Dispatchers.IO) {
            val bundle = runCatching { signalManager.getPublicPreKeyBundle() }.getOrNull()
            encodePairingCode(profile, localAddress, bundle)
        }

    fun buildPairingCode(profile: UserProfile, localAddress: String): String {
        val bundle = signalManager.getCachedPublicPreKeyBundle()
        return encodePairingCode(profile, localAddress, bundle)
    }

    private fun encodePairingCode(
        profile: UserProfile,
        localAddress: String,
        bundle: SignalPublicPreKeyBundle?
    ): String {
        val obj = JSONObject().apply {
            put("v", 2)
            put("id", profile.keyId)
            put("n", profile.displayName)
            put("pk", profile.publicKeyBase64)
            if (localAddress.isNotBlank()) put("a", localAddress)
            bundle?.let { b ->
                put("spk", JSONObject().apply {
                    put("r", b.registrationId)
                    put("d", b.deviceId)
                    put("ik", b.identityKeyBase64)
                    put("si", b.signedPreKeyId)
                    put("sk", b.signedPreKeyBase64)
                    put("ss", b.signedPreKeySignatureBase64)
                    put("ki", b.kyberPreKeyId)
                    put("kk", b.kyberPreKeyBase64)
                    put("ks", b.kyberPreKeySignatureBase64)
                    if (b.preKeyId != null && b.preKeyBase64 != null) {
                        put("pi", b.preKeyId)
                        put("pk", b.preKeyBase64)
                    }
                })
            }
        }
        return "privchat://" + Base64.encodeToString(
            obj.toString().toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP
        )
    }

    data class ParsedPairingCode(
        val keyId: String,
        val displayName: String,
        val publicKeyBase64: String,
        val host: String?,
        val port: Int,
        val signalBundle: SignalPublicPreKeyBundle? = null
    )

    fun parsePairingCode(raw: String): ParsedPairingCode? {
        val trimmed = raw.trim()
        if (trimmed.length > 8192) return null
        return runCatching {
            val b64 = trimmed.removePrefix("privchat://")
            val json = JSONObject(String(Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8))
            val addr = json.optString("a", json.optString("addr", ""))
            val parts = addr.split(":")
            val host = parts.getOrNull(0)?.takeIf { it.isNotBlank() }
            val port = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val kid = json.getString("id")
            val pk = json.optString("pk", "")
            if (pk.isNotBlank() && !CryptoEngine.verifyKeyIdBinding(kid, pk)) return@runCatching null
            val signalBundle = json.optJSONObject("spk")?.let { s ->
                runCatching {
                    SignalPublicPreKeyBundle(
                        registrationId = s.getInt("r"),
                        deviceId = s.optInt("d", SignalProtocolManager.DEFAULT_DEVICE_ID),
                        identityKeyBase64 = s.getString("ik"),
                        signedPreKeyId = s.getInt("si"),
                        signedPreKeyBase64 = s.getString("sk"),
                        signedPreKeySignatureBase64 = s.getString("ss"),
                        kyberPreKeyId = s.getInt("ki"),
                        kyberPreKeyBase64 = s.getString("kk"),
                        kyberPreKeySignatureBase64 = s.getString("ks"),
                        preKeyId = if (s.has("pi")) s.getInt("pi") else null,
                        preKeyBase64 = s.optString("pk").takeIf { it.isNotBlank() }
                    )
                }.getOrNull()
            }
            ParsedPairingCode(
                keyId = kid,
                displayName = json.optString("n", kid),
                publicKeyBase64 = pk,
                host = host,
                port = port,
                signalBundle = signalBundle
            )
        }.getOrNull()
    }

    private fun ContactEntity.toUi() = ContactUi(
        keyId = keyId,
        displayName = displayName,
        aboutText = aboutText,
        publicKeyBase64 = publicKeyBase64,
        signalIdentityKeyBase64 = signalIdentityKeyBase64,
        avatarEncPath = avatarEncPath,
        lanHost = lanHost,
        lanPort = lanPort,
        isOnline = isOnline,
        lastSeenAt = lastSeenAt,
        isFavorite = isFavorite,
        isMuted = isMuted,
        isBlocked = isBlocked,
        isVerified = isVerified,
        isSelf = isSelf
    )

    private fun MessageEntity.toUi() = MessageUi(
        messageId = messageId,
        conversationId = conversationId,
        senderKeyId = senderKeyId,
        isFromMe = isFromMe,
        type = runCatching { MessageType.valueOf(type) }.getOrDefault(MessageType.TEXT),
        text = if (isDeleted) "" else decryptCached(contentCipher, contentIv),
        mediaEncPath = mediaEncPath,
        mediaMimeType = mediaMimeType,
        mediaDurationMs = mediaDurationMs,
        mediaSizeBytes = mediaSizeBytes,
        mediaFileName = mediaFileName,
        waveform = waveformCsv.split(",").mapNotNull { it.toFloatOrNull() },
        replyToMessageId = replyToMessageId,
        replyToPreview = decryptCached(replyToPreviewCipher, replyToPreviewIv),
        replyToSenderName = replyToSenderName,
        reactions = parseReactions(reactionsJson),
        deliveryStatus = runCatching { MessageDeliveryStatus.valueOf(deliveryStatus) }
            .getOrDefault(MessageDeliveryStatus.SENT),
        isStarred = isStarred,
        isDeleted = isDeleted,
        isEdited = isEdited,
        editedAt = editedAt,
        timestamp = timestamp,
        expiresAt = expiresAt
    )

    private fun parseReactions(jsonStr: String): Map<String, String> {
        if (jsonStr.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(jsonStr)
            buildMap { obj.keys().forEach { k -> put(k, obj.optString(k)) } }
        }.getOrDefault(emptyMap())
    }

    companion object {
        fun selfConversationId(keyId: String) = "self_$keyId"
        fun peerConversationId(keyId: String) = "peer_$keyId"
    }
}
