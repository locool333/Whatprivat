package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.AppLockManager
import com.example.crypto.CryptoEngine
import com.example.crypto.LockCredentialType
import com.example.data.AppDatabase
import com.example.data.AppOperatingMode
import com.example.data.AppThemeMode
import com.example.data.CallDirection
import com.example.data.CallRecordUi
import com.example.data.CallType
import com.example.data.ContactUi
import com.example.data.ConversationUi
import com.example.data.DiscoveredPeer
import com.example.data.LegacyMigrationReport
import com.example.data.LegacyVaultMigrator
import com.example.data.MediaVaultManager
import com.example.data.MessageDeliveryStatus
import com.example.data.MessageType
import com.example.data.MessageUi
import com.example.data.PreferencesStore
import com.example.data.ServerKind
import com.example.data.StatusGroupUi
import com.example.data.StatusType
import com.example.data.StatusUi
import com.example.data.UserProfile
import com.example.data.VaultRepository
import com.example.media.ActiveCallSession
import com.example.media.ActiveCallStatus
import com.example.media.EncryptedCallEngine
import com.example.media.VoiceMediaHelper
import com.example.media.VoicePlaybackState
import com.example.media.VoiceRecordingState
import com.example.network.MemoryTrafficLedger
import com.example.network.P2PTransportManager
import com.example.network.PrivateRelayServer
import com.example.network.PrivateServerStatus
import com.example.network.RelayConnectionState
import com.example.network.TorNetworkGuard
import com.example.network.TrafficLedgerSnapshot
import com.example.network.TransportEventListener
import com.example.util.AppIconManager
import com.example.util.AppIconStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class ChatFilterChip {
    ALL, UNREAD, FAVORITES, GROUPS
}

@OptIn(ExperimentalCoroutinesApi::class)
class PrivChatViewModel(application: Application) : AndroidViewModel(application), TransportEventListener {
    val prefs = PreferencesStore(application)
    val mediaVault = MediaVaultManager(application)
    val privateServer = PrivateRelayServer()
    val transport = P2PTransportManager(application, this)
    val voiceHelper = VoiceMediaHelper(application)
    val callEngine = EncryptedCallEngine(application)

    private val _repository = MutableStateFlow<VaultRepository?>(null)
    val repository: VaultRepository? get() = _repository.value

    private val _isProfileLoaded = MutableStateFlow(false)
    val isProfileLoaded: StateFlow<Boolean> = _isProfileLoaded.asStateFlow()

    private val _isAppUnlocked = MutableStateFlow(false)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private val _lockError = MutableStateFlow<String?>(null)
    val lockError: StateFlow<String?> = _lockError.asStateFlow()

    private val _migrationReport = MutableStateFlow<LegacyMigrationReport?>(null)
    val migrationReport: StateFlow<LegacyMigrationReport?> = _migrationReport.asStateFlow()

    private val _torProxyReachable = MutableStateFlow<Boolean?>(null)
    val torProxyReachable: StateFlow<Boolean?> = _torProxyReachable.asStateFlow()

    private val _callPolicyNotice = MutableStateFlow<String?>(null)
    val callPolicyNotice: StateFlow<String?> = _callPolicyNotice.asStateFlow()

    private val _typingPeerKeyIds = MutableStateFlow<Set<String>>(emptySet())
    val typingPeerKeyIds: StateFlow<Set<String>> = _typingPeerKeyIds.asStateFlow()

    private val _showArchived = MutableStateFlow(false)
    val showArchived: StateFlow<Boolean> = _showArchived.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _selectedChatFilter = MutableStateFlow(ChatFilterChip.ALL)
    val selectedChatFilter: StateFlow<ChatFilterChip> = _selectedChatFilter.asStateFlow()

    private val _chatSearchQuery = MutableStateFlow("")
    val chatSearchQuery: StateFlow<String> = _chatSearchQuery.asStateFlow()

    private val _vaultSizeBytes = MutableStateFlow(0L)
    val vaultSizeBytes: StateFlow<Long> = _vaultSizeBytes.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    val profile: StateFlow<UserProfile> = prefs.profileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserProfile())

    val contacts: StateFlow<List<ContactUi>> = _repository
        .flatMapLatest { it?.contactsFlow ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversations: StateFlow<List<ConversationUi>> = _repository
        .flatMapLatest { it?.conversationsFlow ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedConversations: StateFlow<List<ConversationUi>> = conversations
        .map { list -> list.filter { it.isArchived } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedCount: StateFlow<Int> = archivedConversations
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val archivedUnreadCount: StateFlow<Int> = archivedConversations
        .map { list -> list.sumOf { it.unreadCount } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val filteredConversations: StateFlow<List<ConversationUi>> = combine(
        conversations,
        _selectedChatFilter,
        _chatSearchQuery,
        _showArchived
    ) { list, filter, query, viewingArchived ->
        val q = query.trim().lowercase()
        list.filter { conv ->
            val matchesArchive = if (viewingArchived) conv.isArchived else !conv.isArchived
            val matchesFilter = if (viewingArchived) true else when (filter) {
                ChatFilterChip.ALL -> true
                ChatFilterChip.UNREAD -> conv.unreadCount > 0
                ChatFilterChip.FAVORITES -> conv.isFavorite
                ChatFilterChip.GROUPS -> conv.isGroup
            }
            val matchesQuery = q.isEmpty() ||
                conv.title.lowercase().contains(q) ||
                conv.lastMessagePreview.lowercase().contains(q)
            matchesArchive && matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalUnreadCount: StateFlow<Int> = conversations
        .map { list -> list.filter { !it.isArchived }.sumOf { it.unreadCount } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val activeStatuses: StateFlow<List<StatusUi>> = _repository
        .flatMapLatest { it?.activeStatusesFlow ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val statusGroups: StateFlow<List<StatusGroupUi>> = activeStatuses
        .map { list ->
            list.groupBy { it.ownerKeyId }.values
                .map { groupItems ->
                    val first = groupItems.first()
                    StatusGroupUi(
                        ownerKeyId = first.ownerKeyId,
                        ownerName = first.ownerName,
                        isMine = first.isMine,
                        statuses = groupItems.sortedBy { it.timestamp },
                        hasUnviewed = groupItems.any { !it.isViewed }
                    )
                }
                .sortedWith(compareByDescending<StatusGroupUi> { it.isMine }.thenByDescending { it.hasUnviewed })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val callRecords: StateFlow<List<CallRecordUi>> = _repository
        .flatMapLatest { it?.callRecordsFlow ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = transport.discoveredPeers
    val localAddress: StateFlow<String> = transport.localAddress
    val isLanActive: StateFlow<Boolean> = transport.isLanActive
    val relayState: StateFlow<RelayConnectionState> = transport.relayState
    val relayError: StateFlow<String?> = transport.relayError
    val privateClientState: StateFlow<RelayConnectionState> = transport.privateClientState
    val privateServerStatus: StateFlow<PrivateServerStatus> = privateServer.status
    val trafficSnapshot: StateFlow<TrafficLedgerSnapshot> = MemoryTrafficLedger.snapshot
    val voiceRecordingState: StateFlow<VoiceRecordingState> = voiceHelper.recordingState
    val voicePlaybackState: StateFlow<VoicePlaybackState> = voiceHelper.playbackState
    val activeCall: StateFlow<ActiveCallSession?> = callEngine.session

    val isRelayActive: StateFlow<Boolean> = combine(relayState, privateClientState) { rs, pcs ->
        rs == RelayConnectionState.CONNECTED || pcs == RelayConnectionState.CONNECTED
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        viewModelScope.launch {
            val rawDek = prefs.getOrCreateDatabaseDek()
            val db = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(application, rawDek)
            }
            CryptoEngine.wipeBytes(rawDek)

            val migration = LegacyVaultMigrator.migrateIfNeeded(application, db)
            _migrationReport.value = migration

            val repo = VaultRepository(application, db, prefs, mediaVault)
            runCatching { repo.initializeSignalIdentity() }
            repo.purgeExpired()
            _repository.value = repo
            refreshStorageMetrics()

            prefs.profileFlow.collectLatest { user ->
                mediaVault.stripExifByDefault = user.stripExifByDefault
                if (!_isProfileLoaded.value) {
                    _isAppUnlocked.value = !user.isOnboarded || !user.isAppLockConfigured
                    _isProfileLoaded.value = true
                }
                if (!user.isOnboarded) {
                    privateServer.stop()
                    transport.stopAll()
                    return@collectLatest
                }
                val usePhoneHost = user.operatingMode == AppOperatingMode.STANDARD_LAN &&
                    user.serverKind == ServerKind.PHONE_HOST &&
                    user.hostPrivateServerEnabled
                if (usePhoneHost) {
                    privateServer.start(user.privateServerToken)
                } else {
                    privateServer.stop()
                }
                transport.start(user)
            }
        }
        viewModelScope.launch {
            discoveredPeers.collectLatest { peers ->
                val repo = _repository.value ?: return@collectLatest
                peers.forEach { peer ->
                    val existing = repo.getContact(peer.keyId)
                    if (existing != null) {
                        repo.updatePeerPresence(peer.keyId, true, peer.host, peer.port)
                    }
                }
            }
        }
    }

    fun isSqlCipherActive(): Boolean = AppDatabase.isSqlCipherActive()

    fun clearTrafficLedger() = MemoryTrafficLedger.clear()

    fun dismissCallPolicyNotice() {
        _callPolicyNotice.value = null
    }

    fun probeTorProxy(host: String = profile.value.torProxyHost, port: Int = profile.value.torProxyPort) {
        viewModelScope.launch(Dispatchers.IO) {
            _torProxyReachable.value = TorNetworkGuard.isTorProxyReachable(host, port)
        }
    }

    fun unlockWithSecret(secret: String) {
        val user = profile.value
        val now = System.currentTimeMillis()
        if (AppLockManager.remainingLockoutSeconds(user.lockoutUntilMs, now) > 0L) {
            _lockError.value = "Too many failed attempts. Please wait."
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) {
                AppLockManager.verifyCredential(
                    secret = secret,
                    saltBase64 = user.lockSaltBase64,
                    expectedHashBase64 = user.lockHashBase64,
                    iterations = user.lockIterations
                )
            }
            if (ok) {
                prefs.resetAppLockFailures()
                _lockError.value = null
                _isAppUnlocked.value = true
            } else {
                val until = prefs.recordAppLockFailure()
                _lockError.value = if (until > System.currentTimeMillis()) {
                    "Locked due to repeated failed attempts."
                } else {
                    "Incorrect PIN or passphrase."
                }
            }
        }
    }

    fun unlockWithBiometricSuccess() {
        viewModelScope.launch {
            prefs.resetAppLockFailures()
            _lockError.value = null
            _isAppUnlocked.value = true
        }
    }

    fun lockAppNow() {
        if (profile.value.isAppLockConfigured) {
            _isAppUnlocked.value = false
            _lockError.value = null
        }
    }

    fun updateAppLockCredential(
        secret: String,
        type: LockCredentialType,
        biometricEnabled: Boolean,
        onDone: (Boolean) -> Unit
    ) {
        if (!AppLockManager.validateCredential(secret, type)) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            val rec = withContext(Dispatchers.Default) {
                AppLockManager.createCredentialRecord(secret, type)
            }
            prefs.saveAppLockCredential(rec, biometricEnabled)
            onDone(true)
        }
    }

    fun setBiometricUnlockEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setBiometricUnlockEnabled(enabled) }
    }

    fun setTorConfig(enabled: Boolean, killSwitch: Boolean, host: String, port: Int) {
        viewModelScope.launch {
            prefs.setTorConfig(enabled, killSwitch, host, port)
            if (enabled) probeTorProxy(host, port)
        }
    }

    fun setRelayConfig(url: String, tlsPinSha256: String) {
        viewModelScope.launch { prefs.setRelayConfig(url, tlsPinSha256) }
    }

    fun setStripExifByDefault(enabled: Boolean) {
        mediaVault.stripExifByDefault = enabled
        viewModelScope.launch { prefs.setStripExifByDefault(enabled) }
    }

    fun setShowArchived(show: Boolean) { _showArchived.value = show }

    fun setServerKind(kind: ServerKind) {
        viewModelScope.launch {
            prefs.setServerKind(kind)
            if (kind != ServerKind.PHONE_HOST) prefs.setHostPrivateServer(false)
        }
    }

    fun setTypingTo(peerKeyId: String?) = Unit

    fun archiveConversations(ids: Collection<String>, archived: Boolean) {
        val repo = _repository.value ?: return
        viewModelScope.launch { ids.forEach { repo.setArchivedConversation(it, archived) } }
    }

    fun pinConversations(ids: Collection<String>, pinned: Boolean) {
        val repo = _repository.value ?: return
        viewModelScope.launch { ids.forEach { repo.togglePinConversation(it, pinned) } }
    }

    fun muteConversations(ids: Collection<String>, muted: Boolean) {
        val repo = _repository.value ?: return
        viewModelScope.launch { ids.forEach { repo.toggleMuteConversation(it, muted) } }
    }

    fun deleteConversations(ids: Collection<String>) {
        val repo = _repository.value ?: return
        viewModelScope.launch { ids.forEach { repo.deleteConversation(it) } }
    }

    fun setConversationWallpaper(conversationId: String, photoUri: Uri?, tintHex: Long) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val encPath = if (photoUri != null) mediaVault.importAndEncryptUri(photoUri, "jpg")?.encPath else null
            repo.setConversationWallpaper(conversationId, encPath, tintHex)
            refreshStorageMetrics()
        }
    }

    fun setGlobalWallpaper(photoUri: Uri?, tintHex: Long) {
        viewModelScope.launch {
            val encPath = if (photoUri != null) mediaVault.importAndEncryptUri(photoUri, "jpg")?.encPath else null
            prefs.setGlobalWallpaper(encPath, tintHex)
            refreshStorageMetrics()
        }
    }

    fun setSelectedFilter(filter: ChatFilterChip) { _selectedChatFilter.value = filter }
    fun setChatSearchQuery(query: String) { _chatSearchQuery.value = query }

    fun setActiveConversation(conversationId: String?) {
        _activeConversationId.value = conversationId
        val repo = _repository.value ?: return
        if (conversationId != null) {
            viewModelScope.launch { repo.markConversationRead(conversationId) }
        }
    }

    fun observeMessages(conversationId: String): Flow<List<MessageUi>> =
        _repository.value?.observeMessages(conversationId) ?: emptyFlow()

    fun observeMedia(conversationId: String): Flow<List<MessageUi>> =
        _repository.value?.observeMediaForConversation(conversationId) ?: emptyFlow()

    fun observeStarred(): Flow<List<MessageUi>> =
        _repository.value?.observeStarredMessages() ?: emptyFlow()

    fun observeContact(keyId: String): Flow<ContactUi?> =
        _repository.value?.observeContact(keyId) ?: emptyFlow()

    fun completeOnboarding(
        displayName: String,
        aboutText: String,
        avatarUri: Uri?,
        selfConversationTitle: String,
        operatingMode: AppOperatingMode,
        lockSecret: String,
        lockType: LockCredentialType,
        biometricEnabled: Boolean
    ) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val lockRecord = if (lockType != LockCredentialType.NONE && AppLockManager.validateCredential(lockSecret, lockType)) {
                withContext(Dispatchers.Default) {
                    AppLockManager.createCredentialRecord(lockSecret, lockType)
                }
            } else null
            val created = repo.completeOnboarding(
                displayName = displayName,
                aboutText = aboutText,
                avatarUri = avatarUri,
                selfConversationTitle = selfConversationTitle,
                operatingMode = operatingMode,
                lockRecord = lockRecord,
                biometricEnabled = biometricEnabled
            )
            _isAppUnlocked.value = true
            transport.start(created)
            refreshStorageMetrics()
        }
    }

    fun updateMyProfile(displayName: String, aboutText: String, avatarUri: Uri?) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            repo.updateMyProfile(displayName, aboutText, avatarUri)
            refreshStorageMetrics()
        }
    }

    fun setOperatingMode(mode: AppOperatingMode) {
        viewModelScope.launch {
            prefs.setOperatingMode(mode)
            if (mode == AppOperatingMode.STRICT_PRIVACY) {
                privateServer.stop()
            }
        }
    }

    fun setFlagSecure(enabled: Boolean) { viewModelScope.launch { prefs.setFlagSecure(enabled) } }
    fun setAutoPurgeCache(enabled: Boolean) { viewModelScope.launch { prefs.setAutoPurgeCache(enabled) } }

    fun toggleHostPrivateServer(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                prefs.setOperatingMode(AppOperatingMode.STANDARD_LAN)
                if (profile.value.privateServerToken.isBlank()) prefs.regeneratePrivateServerToken()
            }
            prefs.setHostPrivateServer(enabled)
        }
    }

    fun regenerateServerToken() {
        viewModelScope.launch {
            val fresh = prefs.regeneratePrivateServerToken()
            if (profile.value.hostPrivateServerEnabled) privateServer.start(fresh)
        }
    }

    fun connectToPrivateServer(host: String, port: Int, token: String) {
        viewModelScope.launch {
            prefs.setHostPrivateServer(false)
            prefs.setClientPrivateServer(host, port, token)
        }
    }

    fun disconnectClientPrivateServer() {
        viewModelScope.launch { prefs.setClientPrivateServer("", 0, "") }
    }

    fun sendTextMessage(conversationId: String, text: String, replyTo: MessageUi? = null) {
        val repo = _repository.value ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.TEXT,
                text = text.trim(),
                replyTo = replyTo,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.TEXT, text.trim(), null, null, null, 0L, emptyList(), msg.timestamp)
        }
    }

    fun sendMediaFromUri(
        conversationId: String,
        uri: Uri,
        forcedType: MessageType? = null,
        caption: String = ""
    ) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val stored = mediaVault.importAndEncryptUri(uri, if (forcedType == MessageType.VIDEO) "mp4" else "jpg")
                ?: return@launch
            val type = forcedType ?: when {
                stored.mimeType.startsWith("video/") -> MessageType.VIDEO
                stored.mimeType.startsWith("image/") -> MessageType.IMAGE
                else -> MessageType.DOCUMENT
            }
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = type,
                text = caption.trim(),
                mediaEncPath = stored.encPath,
                mediaMimeType = stored.mimeType,
                mediaDurationMs = stored.durationMs,
                mediaSizeBytes = stored.sizeBytes,
                mediaFileName = stored.fileName,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            val bytes = mediaVault.decryptToBytes(stored.encPath)
            dispatchMessageToTargets(
                conversationId, msg.messageId, type, caption.trim(), bytes,
                stored.mimeType, stored.fileName, stored.durationMs, emptyList(), msg.timestamp
            )
            refreshStorageMetrics()
        }
    }

    fun sendCapturedMediaFile(conversationId: String, file: File, isVideo: Boolean, caption: String = "") {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val mime = if (isVideo) "video/mp4" else "image/jpeg"
            val stored = mediaVault.encryptAndStoreFile(file, mime, deleteSource = true) ?: return@launch
            val type = if (isVideo) MessageType.VIDEO else MessageType.IMAGE
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = type,
                text = caption.trim(),
                mediaEncPath = stored.encPath,
                mediaMimeType = mime,
                mediaDurationMs = stored.durationMs,
                mediaSizeBytes = stored.sizeBytes,
                mediaFileName = stored.fileName,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            val bytes = mediaVault.decryptToBytes(stored.encPath)
            dispatchMessageToTargets(
                conversationId, msg.messageId, type, caption.trim(), bytes,
                mime, stored.fileName, stored.durationMs, emptyList(), msg.timestamp
            )
            refreshStorageMetrics()
        }
    }

    fun sendBuiltinSticker(conversationId: String, stickerId: String, replyTo: MessageUi? = null) {
        val repo = _repository.value ?: return
        if (stickerId.isBlank()) return
        viewModelScope.launch {
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.STICKER,
                text = stickerId,
                replyTo = replyTo,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.STICKER, stickerId, null, null, null, 0L, emptyList(), msg.timestamp)
        }
    }

    fun createAndSendCustomSticker(conversationId: String, pngBytes: ByteArray, replyTo: MessageUi? = null) {
        val repo = _repository.value ?: return
        if (pngBytes.isEmpty()) return
        viewModelScope.launch {
            val stored = mediaVault.encryptAndStoreBytes(pngBytes, "image/png", "sticker_${System.currentTimeMillis()}.png")
            prefs.addCustomStickerPath(stored.encPath)
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.STICKER,
                text = "",
                mediaEncPath = stored.encPath,
                mediaMimeType = "image/png",
                mediaSizeBytes = stored.sizeBytes,
                mediaFileName = stored.fileName,
                replyTo = replyTo,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.STICKER, "", pngBytes, "image/png", stored.fileName, 0L, emptyList(), msg.timestamp)
            refreshStorageMetrics()
        }
    }

    fun sendCustomSticker(conversationId: String, encPath: String, replyTo: MessageUi? = null) {
        val repo = _repository.value ?: return
        if (encPath.isBlank()) return
        viewModelScope.launch {
            val bytes = mediaVault.decryptToBytes(encPath)
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.STICKER,
                text = "",
                mediaEncPath = encPath,
                mediaMimeType = "image/png",
                mediaSizeBytes = bytes?.size?.toLong() ?: 0L,
                mediaFileName = "sticker.png",
                replyTo = replyTo,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.STICKER, "", bytes, "image/png", "sticker.png", 0L, emptyList(), msg.timestamp)
        }
    }

    fun resendExistingMediaMessage(conversationId: String, source: MessageUi) {
        val repo = _repository.value ?: return
        val encPath = source.mediaEncPath ?: return
        viewModelScope.launch {
            val bytes = mediaVault.decryptToBytes(encPath)
            val mime = source.mediaMimeType ?: "image/gif"
            val fileName = source.mediaFileName ?: "anim.gif"
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = source.type,
                text = "",
                mediaEncPath = encPath,
                mediaMimeType = mime,
                mediaDurationMs = source.mediaDurationMs,
                mediaSizeBytes = bytes?.size?.toLong() ?: source.mediaSizeBytes,
                mediaFileName = fileName,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, source.type, "", bytes, mime, fileName, source.mediaDurationMs, emptyList(), msg.timestamp)
        }
    }

    fun sendKeyCard(conversationId: String) {
        val repo = _repository.value ?: return
        val me = profile.value
        val pairing = repo.buildPairingCode(me, localAddress.value)
        val cardText = "${me.displayName}|${me.keyId}|$pairing"
        viewModelScope.launch {
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.CONTACT_KEY,
                text = cardText,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.CONTACT_KEY, cardText, null, null, null, 0L, emptyList(), msg.timestamp)
        }
    }

    fun startVoiceRecording() {
        voiceHelper.startRecording(mediaVault.createVoiceRecordingFile())
    }

    fun finishVoiceRecording(conversationId: String, cancel: Boolean) {
        val repo = _repository.value ?: return
        val result = voiceHelper.stopRecording(cancel) ?: return
        viewModelScope.launch {
            val stored = mediaVault.encryptAndStoreFile(result.file, "audio/mp4", result.durationMs, deleteSource = true)
                ?: return@launch
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.VOICE,
                text = "",
                mediaEncPath = stored.encPath,
                mediaMimeType = "audio/mp4",
                mediaDurationMs = result.durationMs,
                mediaSizeBytes = stored.sizeBytes,
                mediaFileName = stored.fileName,
                waveform = result.waveform,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            val bytes = mediaVault.decryptToBytes(stored.encPath)
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.VOICE, "", bytes, "audio/mp4", stored.fileName, result.durationMs, result.waveform, msg.timestamp)
            refreshStorageMetrics()
        }
    }

    fun toggleVoicePlayback(message: MessageUi) {
        val path = message.mediaEncPath ?: return
        viewModelScope.launch {
            val tempFile = mediaVault.decryptToTempFile(path, "m4a") ?: return@launch
            voiceHelper.togglePlay(message.messageId, tempFile)
        }
    }

    fun cyclePlaybackSpeed() = voiceHelper.cycleSpeed()
    fun seekVoice(messageId: String, fraction: Float) = voiceHelper.seekTo(messageId, fraction)

    fun saveDraft(conversationId: String, text: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.saveDraft(conversationId, text) }
    }

    fun toggleReaction(messageId: String, emoji: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.toggleReaction(messageId, emoji, profile.value.keyId) }
    }

    fun toggleStar(message: MessageUi) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.toggleStar(message.messageId, message.isStarred) }
    }

    fun deleteMessage(messageId: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            repo.deleteMessage(messageId)
            refreshStorageMetrics()
        }
    }

    fun togglePin(conv: ConversationUi) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.togglePinConversation(conv.conversationId, !conv.isPinned) }
    }

    fun toggleMute(conv: ConversationUi) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.toggleMuteConversation(conv.conversationId, !conv.isMuted) }
    }

    fun toggleFavorite(conv: ConversationUi) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.toggleFavoriteConversation(conv.conversationId, !conv.isFavorite) }
    }

    fun setDisappearingTimer(conversationId: String, seconds: Long) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.setDisappearingTimer(conversationId, seconds) }
    }

    fun clearConversation(conversationId: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.clearConversation(conversationId) }
    }

    fun deleteConversation(conversationId: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.deleteConversation(conversationId) }
    }

    fun setContactVerified(keyId: String, verified: Boolean) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.setContactVerified(keyId, verified) }
    }

    fun setContactBlocked(keyId: String, blocked: Boolean) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.setContactBlocked(keyId, blocked) }
    }

    fun pairDiscoveredPeer(peer: DiscoveredPeer, onReady: (String) -> Unit) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val conv = repo.addOrUpdatePeer(
                keyId = peer.keyId,
                displayName = peer.displayName,
                publicKeyBase64 = peer.publicKeyBase64,
                lanHost = peer.host,
                lanPort = peer.port,
                isOnline = true
            )
            onReady(conv.conversationId)
        }
    }

    fun addManualPeer(
        name: String,
        keyId: String,
        publicKeyBase64: String,
        hostPort: String,
        signalBundle: com.example.crypto.SignalPublicPreKeyBundle? = null,
        onReady: (String) -> Unit
    ) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val parts = hostPort.trim().split(":")
            val host = parts.getOrNull(0)?.takeIf { it.isNotBlank() }
            val port = parts.getOrNull(1)?.toIntOrNull() ?: 0
            if (signalBundle != null) {
                repo.signalManager.processPreKeyBundle(keyId, signalBundle)
            }
            val conv = repo.addOrUpdatePeer(
                keyId = keyId,
                displayName = name,
                publicKeyBase64 = publicKeyBase64,
                lanHost = host,
                lanPort = port,
                signalIdentityKeyBase64 = signalBundle?.identityKeyBase64
            )
            onReady(conv.conversationId)
        }
    }

    fun createGroup(title: String, memberKeyIds: List<String>, onReady: (String) -> Unit) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val conv = repo.createGroupConversation(title, memberKeyIds)
            onReady(conv.conversationId)
        }
    }

    fun postTextStatus(text: String, backgroundColorHex: Long) {
        val repo = _repository.value ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            val status = repo.postMyStatus(StatusType.TEXT, text.trim(), null, backgroundColorHex)
            broadcastStatusToPeers(status.statusId, StatusType.TEXT, text.trim(), null, backgroundColorHex, status.timestamp)
        }
    }

    fun postMediaStatus(uri: Uri, caption: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val stored = mediaVault.importAndEncryptUri(uri, "jpg") ?: return@launch
            val type = if (stored.mimeType.startsWith("video/")) StatusType.VIDEO else StatusType.IMAGE
            val status = repo.postMyStatus(type, caption.trim(), stored.encPath)
            val bytes = mediaVault.decryptToBytes(stored.encPath)
            broadcastStatusToPeers(status.statusId, type, caption.trim(), bytes, 0xFF008069L, status.timestamp)
            refreshStorageMetrics()
        }
    }

    fun markStatusViewed(statusId: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.markStatusViewed(statusId) }
    }

    fun deleteStatus(statusId: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch { repo.deleteStatus(statusId) }
    }

    fun startCall(peerKeyId: String, peerName: String, avatarEncPath: String?, isVideo: Boolean, isSelf: Boolean) {
        if (isSelf) {
            callEngine.startOutgoingCall(peerKeyId, peerName, avatarEncPath, isVideo, true)
            return
        }
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val peer = repo.getContact(peerKeyId)
            val decision = TorNetworkGuard.evaluateCallPolicy(profile.value, peer?.lanHost)
            if (!decision.allowed) {
                _callPolicyNotice.value = decision.reason
                return@launch
            }
            callEngine.startOutgoingCall(peerKeyId, peerName, avatarEncPath, isVideo, false)
            if (peer != null && peer.publicKeyBase64.isNotBlank()) {
                transport.sendCallSignal(
                    peerKeyId = peer.keyId,
                    peerPublicKeyBase64 = peer.publicKeyBase64,
                    lanHost = peer.lanHost,
                    lanPort = peer.lanPort,
                    signalType = "OFFER",
                    isVideo = isVideo
                )
            }
        }
    }

    fun acceptIncomingCall(hasMicPermission: Boolean) {
        val cur = callEngine.session.value ?: return
        val repo = _repository.value ?: return
        callEngine.markConnected()
        viewModelScope.launch {
            val peer = repo.getContact(cur.peerKeyId)
            if (peer != null) {
                val decision = TorNetworkGuard.evaluateCallPolicy(profile.value, peer.lanHost)
                if (!decision.allowed) {
                    callEngine.endCall()
                    _callPolicyNotice.value = decision.reason
                    return@launch
                }
                transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, peer.lanHost, peer.lanPort, "ANSWER", cur.isVideo)
                callEngine.startEncryptedAudioLoop(hasMicPermission) { pcm ->
                    transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, peer.lanHost, peer.lanPort, "AUDIO", cur.isVideo, pcm)
                }
            }
        }
    }

    fun endActiveCall() {
        val ended = callEngine.endCall() ?: return
        val repo = _repository.value ?: return
        viewModelScope.launch {
            repo.logCall(
                peerKeyId = ended.peerKeyId,
                peerName = ended.peerName,
                peerAvatarEncPath = ended.peerAvatarEncPath,
                direction = if (ended.status == ActiveCallStatus.INCOMING_RINGING) CallDirection.MISSED else CallDirection.OUTGOING,
                callType = if (ended.isVideo) CallType.VIDEO else CallType.VOICE,
                durationSeconds = ended.elapsedSeconds
            )
            if (!ended.isSelf) {
                val peer = repo.getContact(ended.peerKeyId)
                if (peer != null && peer.publicKeyBase64.isNotBlank()) {
                    transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, peer.lanHost, peer.lanPort, "END", ended.isVideo)
                }
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }

    fun setSelectedAppIcon(style: AppIconStyle) {
        viewModelScope.launch {
            prefs.setSelectedAppIcon(style)
            AppIconManager.applyIcon(getApplication(), style)
        }
    }

    fun setReadReceipts(enabled: Boolean) { viewModelScope.launch { prefs.setReadReceipts(enabled) } }
    fun setLanDiscovery(enabled: Boolean) { viewModelScope.launch { prefs.setLanDiscovery(enabled) } }
    fun setRelayUrl(url: String) { viewModelScope.launch { prefs.setRelayUrl(url) } }
    fun setDefaultDisappearing(seconds: Long) { viewModelScope.launch { prefs.setDefaultDisappearingSeconds(seconds) } }

    fun clearTempCache() {
        viewModelScope.launch {
            mediaVault.clearTempCache()
            refreshStorageMetrics()
        }
    }

    fun purgeCacheIfPrivateMode() {
        if (profile.value.autoPurgeCacheOnExit) {
            clearTempCache()
        }
    }

    fun exportEncryptedBackup(passphrase: String, onDone: (File) -> Unit) {
        val repo = _repository.value ?: return
        viewModelScope.launch { onDone(repo.exportEncryptedBackup(passphrase)) }
    }

    fun importEncryptedBackup(bytes: ByteArray, passphrase: String, onResult: (Int) -> Unit) {
        val repo = _repository.value ?: return
        viewModelScope.launch { onResult(repo.importEncryptedBackup(bytes, passphrase)) }
    }

    fun wipeAllDataAndReset() {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            voiceHelper.stopPlayback()
            callEngine.endCall()
            privateServer.stop()
            transport.stopAll()
            MemoryTrafficLedger.clear()
            repo.wipeEverything()
            val freshDek = prefs.getOrCreateDatabaseDek()
            val freshDb = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(getApplication(), freshDek)
            }
            CryptoEngine.wipeBytes(freshDek)
            _repository.value = VaultRepository(getApplication(), freshDb, prefs, mediaVault)
            _isAppUnlocked.value = true
            refreshStorageMetrics()
        }
    }

    fun refreshStorageMetrics() {
        viewModelScope.launch {
            _vaultSizeBytes.value = mediaVault.calculateVaultSizeBytes()
            _cacheSizeBytes.value = mediaVault.calculateCacheSizeBytes()
        }
    }

    fun safetyNumberFor(peerPublicKeyBase64: String, peerKeyId: String? = null): String {
        val repo = _repository.value
        val me = profile.value
        if (peerKeyId != null && repo != null) {
            val pinned = repo.signalManager.getPinnedIdentityBase64(peerKeyId)
            if (!pinned.isNullOrBlank()) {
                repo.signalManager.computeSafetyNumber(me.keyId, peerKeyId, pinned)?.let { return it }
            }
        }
        if (me.publicKeyBase64.isBlank() || peerPublicKeyBase64.isBlank()) return ""
        return CryptoEngine.computeSafetyNumber(me.publicKeyBase64, peerPublicKeyBase64)
    }

    private suspend fun dispatchMessageToTargets(
        conversationId: String,
        messageId: String,
        type: MessageType,
        plaintext: String,
        mediaBytes: ByteArray?,
        mediaMimeType: String?,
        mediaFileName: String?,
        mediaDurationMs: Long,
        waveform: List<Float>,
        timestamp: Long
    ) {
        val repo = _repository.value ?: return
        val conv = repo.getConversation(conversationId) ?: return
        if (conv.isSelf) {
            repo.updateMessageStatus(messageId, MessageDeliveryStatus.READ)
            return
        }
        val targetIds = if (conv.isGroup) {
            conv.memberKeyIdsCsv.split(",").filter { it.isNotBlank() && it != profile.value.keyId }
        } else {
            listOfNotNull(conv.peerKeyId)
        }
        var anySent = false
        for (targetId in targetIds) {
            val peer = repo.getContact(targetId) ?: continue
            if (peer.publicKeyBase64.isBlank()) continue
            val ok = transport.sendEncryptedMessage(
                peerKeyId = peer.keyId,
                peerPublicKeyBase64 = peer.publicKeyBase64,
                lanHost = peer.lanHost,
                lanPort = peer.lanPort,
                messageId = messageId,
                type = type,
                plaintext = plaintext,
                mediaBytes = mediaBytes,
                mediaMimeType = mediaMimeType,
                mediaFileName = mediaFileName,
                mediaDurationMs = mediaDurationMs,
                waveform = waveform,
                timestamp = timestamp
            )
            if (ok) anySent = true
        }
        repo.updateMessageStatus(
            messageId,
            if (anySent) MessageDeliveryStatus.SENT else MessageDeliveryStatus.PENDING
        )
    }

    private suspend fun broadcastStatusToPeers(
        statusId: String,
        type: StatusType,
        caption: String,
        mediaBytes: ByteArray?,
        bgHex: Long,
        timestamp: Long
    ) {
        contacts.value.filter { !it.isSelf && !it.isBlocked && it.publicKeyBase64.isNotBlank() }.forEach { peer ->
            transport.sendEncryptedStatus(
                peer.keyId, peer.publicKeyBase64, peer.lanHost, peer.lanPort,
                statusId, type, caption, mediaBytes, bgHex, timestamp
            )
        }
    }

    override suspend fun onIncomingEncryptedMessage(
        messageId: String,
        senderKeyId: String,
        senderName: String,
        senderPubKeyBase64: String,
        senderHost: String?,
        senderPort: Int,
        type: MessageType,
        plaintext: String,
        mediaBytes: ByteArray?,
        mediaMimeType: String?,
        mediaFileName: String?,
        mediaDurationMs: Long,
        waveform: List<Float>,
        timestamp: Long
    ) {
        val repo = _repository.value ?: return
        val convId = VaultRepository.peerConversationId(senderKeyId)
        val isActive = _activeConversationId.value == convId
        repo.saveIncomingMessage(
            messageId = messageId,
            senderKeyId = senderKeyId,
            senderName = senderName,
            senderPubKeyBase64 = senderPubKeyBase64,
            senderHost = senderHost,
            senderPort = senderPort,
            type = type,
            plaintext = plaintext,
            mediaBytes = mediaBytes,
            mediaMimeType = mediaMimeType,
            mediaFileName = mediaFileName,
            mediaDurationMs = mediaDurationMs,
            waveform = waveform,
            timestamp = timestamp,
            isActiveConversation = isActive
        )
        val peer = repo.getContact(senderKeyId)
        val ackStatus = if (isActive && profile.value.readReceiptsEnabled) "READ" else "DELIVERED"
        transport.sendAck(
            senderKeyId,
            senderHost ?: peer?.lanHost,
            if (senderPort > 0) senderPort else peer?.lanPort ?: 0,
            messageId,
            ackStatus
        )
        refreshStorageMetrics()
    }

    override suspend fun onIncomingAck(messageId: String, status: String) {
        val repo = _repository.value ?: return
        val mapped = runCatching { MessageDeliveryStatus.valueOf(status) }
            .getOrDefault(MessageDeliveryStatus.DELIVERED)
        repo.updateMessageStatus(messageId, mapped)
    }

    override suspend fun onIncomingStatus(
        statusId: String,
        ownerKeyId: String,
        ownerName: String,
        type: StatusType,
        caption: String,
        mediaBytes: ByteArray?,
        backgroundColorHex: Long,
        timestamp: Long
    ) {
        val repo = _repository.value ?: return
        repo.saveIncomingStatus(statusId, ownerKeyId, ownerName, type, caption, mediaBytes, backgroundColorHex, timestamp)
    }

    override suspend fun onIncomingCallSignal(
        signalType: String,
        senderKeyId: String,
        senderName: String,
        senderPubKeyBase64: String,
        isVideo: Boolean,
        payloadBytes: ByteArray?
    ) {
        val repo = _repository.value
        when (signalType) {
            "OFFER" -> {
                val peer = repo?.getContact(senderKeyId)
                val decision = TorNetworkGuard.evaluateCallPolicy(profile.value, peer?.lanHost)
                if (!decision.allowed) return
                callEngine.showIncomingCall(senderKeyId, peer?.displayName ?: senderName, peer?.avatarEncPath, isVideo)
            }
            "ANSWER" -> callEngine.markConnected()
            "AUDIO" -> if (payloadBytes != null) callEngine.playIncomingPcmFrame(payloadBytes)
            "END" -> callEngine.endCall()
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceHelper.stopPlayback()
        callEngine.endCall()
        privateServer.stop()
        transport.stopAll()
    }
}
