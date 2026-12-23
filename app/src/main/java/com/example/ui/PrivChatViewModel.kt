package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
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
import com.example.data.PrivacyProfile
import com.example.data.SavedServerConfig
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
import com.example.network.PrivateServerForegroundService
import com.example.network.PrivateServerStatus
import com.example.network.RelayConnectionState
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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

    private val initMutex = Mutex()
    private val flushMutex = Mutex()
    private val lastSeenByPacketMs = ConcurrentHashMap<String, Long>()
    private val videoFrameSending = AtomicBoolean(false)
    @Volatile
    private var latestCallHasMicPerm: Boolean = false

    private val _repository = MutableStateFlow<VaultRepository?>(null)
    val repository: VaultRepository? get() = _repository.value

    private val _isProfileLoaded = MutableStateFlow(false)
    val isProfileLoaded: StateFlow<Boolean> = _isProfileLoaded.asStateFlow()

    private val _isAppUnlocked = MutableStateFlow(false)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private val _lockError = MutableStateFlow<String?>(null)
    val lockError: StateFlow<String?> = _lockError.asStateFlow()

    private val _onboardingInProgress = MutableStateFlow(false)
    val onboardingInProgress: StateFlow<Boolean> = _onboardingInProgress.asStateFlow()

    private val _onboardingError = MutableStateFlow<String?>(null)
    val onboardingError: StateFlow<String?> = _onboardingError.asStateFlow()

    private val _migrationReport = MutableStateFlow<LegacyMigrationReport?>(null)
    val migrationReport: StateFlow<LegacyMigrationReport?> = _migrationReport.asStateFlow()

    private val _callPolicyNotice = MutableStateFlow<String?>(null)
    val callPolicyNotice: StateFlow<String?> = _callPolicyNotice.asStateFlow()

    private val _uiNotice = MutableStateFlow<String?>(null)
    val uiNotice: StateFlow<String?> = _uiNotice.asStateFlow()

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
    val serverPeers: StateFlow<List<DiscoveredPeer>> = transport.serverPeers
    val localAddress: StateFlow<String> = transport.localAddress
    val isLanActive: StateFlow<Boolean> = transport.isLanActive
    val relayState: StateFlow<RelayConnectionState> = transport.relayState
    val relayError: StateFlow<String?> = transport.relayError
    val privateClientState: StateFlow<RelayConnectionState> = transport.privateClientState
    val privateServerStatus: StateFlow<PrivateServerStatus> = privateServer.status
    val trafficSnapshot: StateFlow<TrafficLedgerSnapshot> = MemoryTrafficLedger.snapshot
    val voiceRecordingState: StateFlow<VoiceRecordingState> = voiceHelper.recordingState
    val voicePlaybackState: StateFlow<VoicePlaybackState> = voiceHelper.playbackState
    val voiceError: StateFlow<String?> = voiceHelper.voiceError
    val activeCall: StateFlow<ActiveCallSession?> = callEngine.session
    val remoteVideoFrame: StateFlow<Bitmap?> = callEngine.remoteVideoFrame

    val isRelayActive: StateFlow<Boolean> = combine(relayState, privateClientState) { rs, pcs ->
        rs == RelayConnectionState.CONNECTED || pcs == RelayConnectionState.CONNECTED
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        viewModelScope.launch {
            runCatching {
                prefs.migrateLegacyDefaultsIfNeeded()
                ensureRepositoryInitialized()
            }.onFailure { err ->
                _onboardingError.value = err.localizedMessage ?: err.javaClass.simpleName
            }

            prefs.profileFlow.collectLatest { user ->
                mediaVault.stripExifByDefault = user.stripExifByDefault
                if (!_isProfileLoaded.value) {
                    _isAppUnlocked.value = !user.isOnboarded || !user.isAppLockConfigured
                    _isProfileLoaded.value = true
                }
                if (!user.isOnboarded) {
                    PrivateServerForegroundService.stopService(getApplication())
                    privateServer.stop()
                    transport.stopAll()
                    return@collectLatest
                }
                val usePhoneHost = user.serverKind == ServerKind.PHONE_HOST &&
                    user.hostPrivateServerEnabled &&
                    !user.torProxyEnabled
                val srvPort = if (usePhoneHost) {
                    privateServer.start(user.privateServerToken)
                    PrivateServerForegroundService.startService(getApplication(), privateServer)
                    privateServer.status.value.port
                } else {
                    PrivateServerForegroundService.stopService(getApplication())
                    privateServer.stop()
                    PrivateRelayServer.DEFAULT_PORT
                }
                transport.start(user, srvPort)
            }
        }
        viewModelScope.launch {
            combine(discoveredPeers, serverPeers, isRelayActive) { lanPeers, srvPeers, relayOn ->
                Triple(lanPeers, srvPeers, relayOn)
            }.collectLatest { (lanPeers, srvPeers, relayOn) ->
                val repo = _repository.value ?: return@collectLatest
                val lanByKey = lanPeers.associateBy { it.keyId.uppercase() }
                val srvByKey = srvPeers.associateBy { it.keyId.uppercase() }
                val activeKeys = lanByKey.keys + srvByKey.keys
                val now = System.currentTimeMillis()
                val snapshot = withContext(Dispatchers.IO) { repo.getAllContactsSnapshot() }
                for (contact in snapshot) {
                    val kid = contact.keyId.uppercase()
                    val lanPeer = lanByKey[kid]
                    val srvPeer = srvByKey[kid]
                    val bestPeer = lanPeer ?: srvPeer
                    if (bestPeer != null) {
                        val learnedPk = if (contact.publicKeyBase64.isBlank() &&
                            bestPeer.publicKeyBase64.isNotBlank() &&
                            CryptoEngine.verifyKeyIdBinding(kid, bestPeer.publicKeyBase64)
                        ) {
                            bestPeer.publicKeyBase64
                        } else {
                            contact.publicKeyBase64
                        }
                        if (learnedPk != contact.publicKeyBase64 && learnedPk.isNotBlank()) {
                            repo.addOrUpdatePeer(
                                keyId = kid,
                                displayName = contact.displayName.ifBlank { bestPeer.displayName },
                                publicKeyBase64 = learnedPk,
                                lanHost = lanPeer?.host?.takeIf { it.isNotBlank() } ?: contact.lanHost,
                                lanPort = lanPeer?.port?.takeIf { it > 0 } ?: contact.lanPort,
                                isOnline = true
                            )
                        } else {
                            repo.updatePeerPresence(
                                keyId = kid,
                                online = true,
                                host = lanPeer?.host?.takeIf { it.isNotBlank() },
                                port = lanPeer?.port?.takeIf { it > 0 } ?: 0
                            )
                        }
                    } else if (contact.isOnline) {
                        val seenRecently = now - (lastSeenByPacketMs[kid] ?: 0L) <= 45_000L
                        if (!seenRecently) {
                            repo.updatePeerPresence(kid, false, null, 0)
                        }
                    }
                }
                if (activeKeys.isNotEmpty() || relayOn) {
                    flushPendingMessages()
                }
            }
        }
    }

    private suspend fun ensureRepositoryInitialized(): VaultRepository = initMutex.withLock {
        _repository.value?.let { return@withLock it }
        val app = getApplication<Application>()
        val repo = withContext(Dispatchers.IO) {
            val rawDek = prefs.getOrCreateDatabaseDek()
            val db = try {
                AppDatabase.openVerifiedDatabase(app, rawDek)
            } finally {
                CryptoEngine.wipeBytes(rawDek)
            }
            val migration = runCatching { LegacyVaultMigrator.migrateIfNeeded(app, db) }.getOrNull()
            if (migration != null) {
                _migrationReport.value = migration
            }
            VaultRepository(app, db, prefs, mediaVault).also { createdRepo ->
                createdRepo.initializeSignalIdentity()
                runCatching { createdRepo.clearAllPeerOnlineFlags() }
                runCatching { createdRepo.purgeExpired() }
                transport.setSignalProtocolManager(createdRepo.signalManager)
            }
        }
        _repository.value = repo
        refreshStorageMetrics()
        repo
    }

    fun isSqlCipherActive(): Boolean = AppDatabase.isSqlCipherActive()

    fun clearTrafficLedger() = MemoryTrafficLedger.clear()

    fun clearOnboardingError() {
        _onboardingError.value = null
    }

    fun dismissCallPolicyNotice() {
        _callPolicyNotice.value = null
    }

    fun clearUiNotice() {
        _uiNotice.value = null
    }

    fun updateCallMicPermission(granted: Boolean) {
        val wasGranted = latestCallHasMicPerm
        latestCallHasMicPerm = granted
        val cur = callEngine.session.value ?: return
        if (granted && !wasGranted &&
            (cur.status == ActiveCallStatus.CONNECTED || cur.status == ActiveCallStatus.SELF_TEST_ACTIVE)
        ) {
            startCallAudioPipeline(cur.peerKeyId, cur.isVideo, cur.isSelf)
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

    fun observeLatestMessages(conversationId: String, limit: Int = 60): Flow<List<MessageUi>> =
        _repository.value?.observeLatestMessages(conversationId, limit) ?: emptyFlow()

    suspend fun loadOlderMessages(conversationId: String, beforeTimestamp: Long, limit: Int = 40): List<MessageUi> =
        _repository.value?.loadOlderMessages(conversationId, beforeTimestamp, limit) ?: emptyList()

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
        if (_onboardingInProgress.value) return
        viewModelScope.launch {
            _onboardingInProgress.value = true
            _onboardingError.value = null
            try {
                val repo = ensureRepositoryInitialized()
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
            } catch (t: Throwable) {
                _onboardingError.value = t.localizedMessage ?: t.javaClass.simpleName
            } finally {
                _onboardingInProgress.value = false
            }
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
        }
    }

    fun setFlagSecure(enabled: Boolean) { viewModelScope.launch { prefs.setFlagSecure(enabled) } }
    fun setAutoPurgeCache(enabled: Boolean) { viewModelScope.launch { prefs.setAutoPurgeCache(enabled) } }

    fun toggleHostPrivateServer(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                prefs.setServerKind(ServerKind.PHONE_HOST)
                prefs.setOperatingMode(AppOperatingMode.STANDARD_LAN)
                if (profile.value.privateServerToken.isBlank()) prefs.regeneratePrivateServerToken()
            }
            prefs.setHostPrivateServer(enabled)
        }
    }

    fun regenerateServerToken() {
        viewModelScope.launch {
            val fresh = prefs.regeneratePrivateServerToken()
            val cur = profile.value
            if (cur.hostPrivateServerEnabled) {
                privateServer.start(fresh)
                transport.start(cur.copy(privateServerToken = fresh), privateServer.status.value.port)
            }
        }
    }

    fun connectToPrivateServer(host: String, port: Int, token: String) {
        viewModelScope.launch {
            prefs.setServerKind(ServerKind.NONE_LOCAL)
            prefs.setHostPrivateServer(false)
            prefs.setClientPrivateServer(host, port, token)
        }
    }

    fun disconnectClientPrivateServer() {
        viewModelScope.launch { prefs.setClientPrivateServer("", 0, "") }
    }

    fun setPrivacyProfile(newProfile: PrivacyProfile) {
        viewModelScope.launch {
            prefs.setPrivacyProfile(newProfile)
        }
    }

    fun saveServerConfig(server: SavedServerConfig) {
        viewModelScope.launch {
            prefs.upsertSavedServer(server)
        }
    }

    fun removeServerConfig(serverId: String) {
        viewModelScope.launch {
            prefs.removeSavedServer(serverId)
        }
    }

    fun probeSavedServer(server: SavedServerConfig) {
        viewModelScope.launch {
            val result = transport.probeServerConnection(
                host = server.host,
                port = server.port,
                token = server.token,
                url = server.url,
                tlsPin = server.tlsPinSha256,
                profile = profile.value
            )
            val updated = server.copy(
                lastRttMs = if (result.reachable) result.rttMs else null,
                lastReachable = result.reachable,
                lastCheckedAt = System.currentTimeMillis(),
                lastError = if (result.reachable) "" else result.error.ifBlank { "Nicht erreichbar" }
            )
            prefs.upsertSavedServer(updated)
        }
    }

    fun approvePendingServerPeer(keyId: String) {
        privateServer.approvePendingPeer(keyId)
    }

    fun rejectPendingServerPeer(keyId: String) {
        privateServer.rejectPendingPeer(keyId)
    }

    fun editMessage(messageId: String, newText: String) {
        val repo = _repository.value ?: return
        if (newText.isBlank()) return
        viewModelScope.launch {
            val edited = repo.editMessage(messageId, newText.trim()) ?: return@launch
            val conv = repo.getConversation(edited.conversationId) ?: return@launch
            val targetIds = if (conv.isGroup) {
                conv.memberKeyIdsCsv.split(",").filter { it.isNotBlank() && it != profile.value.keyId }
            } else {
                listOfNotNull(conv.peerKeyId)
            }
            for (targetId in targetIds) {
                val peer = repo.getContact(targetId) ?: continue
                val (liveHost, livePort) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
                transport.sendMessageEdit(
                    peerKeyId = peer.keyId,
                    peerPublicKeyBase64 = peer.publicKeyBase64,
                    lanHost = liveHost,
                    lanPort = livePort,
                    messageId = messageId,
                    newText = newText.trim(),
                    editedAt = edited.editedAt ?: System.currentTimeMillis()
                )
            }
        }
    }

    fun forwardMessage(message: MessageUi, targetConversationId: String) {
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val forwarded = repo.forwardMessage(message, targetConversationId)
            val mediaBytes = forwarded.mediaEncPath?.let { mediaVault.decryptToBytes(it) }
            dispatchMessageToTargets(
                conversationId = targetConversationId,
                messageId = forwarded.messageId,
                type = message.type,
                plaintext = message.text,
                mediaBytes = mediaBytes,
                mediaMimeType = forwarded.mediaMimeType,
                mediaFileName = forwarded.mediaFileName,
                mediaDurationMs = forwarded.mediaDurationMs,
                waveform = message.waveform,
                timestamp = forwarded.timestamp
            )
        }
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
        val addr = localAddress.value
        viewModelScope.launch {
            val pairing = repo.buildPairingCodeAsync(me, addr)
            val cardText = "${me.displayName}|${me.keyId}|$pairing"
            val msg = repo.sendMessage(
                conversationId = conversationId,
                type = MessageType.CONTACT_KEY,
                text = cardText,
                initialStatus = MessageDeliveryStatus.PENDING
            )
            dispatchMessageToTargets(conversationId, msg.messageId, MessageType.CONTACT_KEY, cardText, null, null, null, 0L, emptyList(), msg.timestamp)
        }
    }

    fun clearVoiceError() = voiceHelper.clearVoiceError()

    fun startVoiceRecording() {
        voiceHelper.clearVoiceError()
        voiceHelper.startRecording(mediaVault.createVoiceRecordingFile())
    }

    fun finishVoiceRecording(conversationId: String, cancel: Boolean) {
        val repo = _repository.value ?: return
        val result = voiceHelper.stopRecording(cancel) ?: return
        viewModelScope.launch {
            val stored = mediaVault.encryptAndStoreFile(result.file, "audio/mp4", result.durationMs, deleteSource = true)
            if (stored == null) {
                voiceHelper.reportError(getApplication<Application>().getString(R.string.voice_record_error))
                return@launch
            }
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
        val path = message.mediaEncPath
        if (path.isNullOrBlank()) {
            voiceHelper.reportError(getApplication<Application>().getString(R.string.voice_file_unavailable))
            return
        }
        val ext = when {
            message.mediaMimeType.equals("audio/ogg", ignoreCase = true) -> "ogg"
            message.mediaMimeType.equals("audio/mpeg", ignoreCase = true) -> "mp3"
            message.mediaMimeType.equals("audio/wav", ignoreCase = true) -> "wav"
            message.mediaMimeType.equals("audio/3gpp", ignoreCase = true) -> "3gp"
            message.mediaMimeType.equals("audio/aac", ignoreCase = true) -> "aac"
            else -> "m4a"
        }
        viewModelScope.launch {
            val tempFile = mediaVault.decryptToTempFile(path, ext)
            if (tempFile == null) {
                voiceHelper.reportError(getApplication<Application>().getString(R.string.voice_file_unavailable))
                return@launch
            }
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
                lanHost = peer.host.takeIf { it.isNotBlank() },
                lanPort = peer.port,
                isOnline = true
            )
            transport.sendKeyHello(peer.keyId, peer.host.takeIf { it.isNotBlank() }, peer.port)
            flushPendingMessages(peer.keyId)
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
            val normalizedId = keyId.trim().uppercase()
            val parts = hostPort.trim().split(":")
            val liveLan = discoveredPeers.value.find { it.keyId.equals(normalizedId, ignoreCase = true) }
            val liveSrv = serverPeers.value.find { it.keyId.equals(normalizedId, ignoreCase = true) }
            val host = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: liveLan?.host?.takeIf { it.isNotBlank() }
            val port = parts.getOrNull(1)?.toIntOrNull() ?: (liveLan?.port ?: 0)
            val resolvedPk = publicKeyBase64.trim().ifBlank {
                liveLan?.publicKeyBase64?.takeIf { it.isNotBlank() }
                    ?: liveSrv?.publicKeyBase64.orEmpty()
            }
            val resolvedOnline = liveLan != null || liveSrv != null
            if (signalBundle != null) {
                withContext(Dispatchers.IO) {
                    repo.signalManager.processPreKeyBundle(normalizedId, signalBundle)
                }
            }
            val conv = repo.addOrUpdatePeer(
                keyId = normalizedId,
                displayName = name,
                publicKeyBase64 = resolvedPk,
                lanHost = host,
                lanPort = port,
                isOnline = resolvedOnline,
                signalIdentityKeyBase64 = signalBundle?.identityKeyBase64
            )
            launch {
                transport.sendKeyHello(normalizedId, host, port)
                if (resolvedPk.isNotBlank()) flushPendingMessages(normalizedId)
            }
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

    private fun resolveLiveEndpoint(peerKeyId: String, storedHost: String?, storedPort: Int): Pair<String?, Int> {
        val live = discoveredPeers.value.find { it.keyId.equals(peerKeyId, ignoreCase = true) }
        val h = live?.host?.takeIf { it.isNotBlank() } ?: storedHost
        val p = live?.port?.takeIf { it > 0 } ?: storedPort
        return h to p
    }

    private fun startCallAudioPipeline(peerKeyId: String, isVideo: Boolean, isSelf: Boolean) {
        if (isSelf) {
            callEngine.startEncryptedAudioLoop(latestCallHasMicPerm) { pcm ->
                callEngine.playIncomingPcmFrame(pcm)
            }
            return
        }
        val repo = _repository.value ?: return
        callEngine.startEncryptedAudioLoop(latestCallHasMicPerm) { pcm ->
            val peer = repo.getContact(peerKeyId) ?: return@startEncryptedAudioLoop
            if (peer.publicKeyBase64.isBlank()) return@startEncryptedAudioLoop
            val (h, p) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
            transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, h, p, "AUDIO", isVideo, pcm)
        }
    }

    fun startCall(peerKeyId: String, peerName: String, avatarEncPath: String?, isVideo: Boolean, isSelf: Boolean) {
        if (isSelf) {
            callEngine.startOutgoingCall(peerKeyId, peerName, avatarEncPath, isVideo, true)
            startCallAudioPipeline(peerKeyId, isVideo, true)
            return
        }
        val repo = _repository.value ?: return
        viewModelScope.launch {
            val peer = repo.getContact(peerKeyId)
            val (host, port) = resolveLiveEndpoint(peerKeyId, peer?.lanHost, peer?.lanPort ?: 0)
            if (peer == null || peer.publicKeyBase64.isBlank()) {
                transport.sendKeyHello(peerKeyId, host, port)
                _uiNotice.value = getApplication<Application>().getString(R.string.notice_peer_key_missing)
                return@launch
            }
            callEngine.startOutgoingCall(peerKeyId, peerName, avatarEncPath, isVideo, false)
            val sent = transport.sendCallSignal(
                peerKeyId = peer.keyId,
                peerPublicKeyBase64 = peer.publicKeyBase64,
                lanHost = host,
                lanPort = port,
                signalType = "OFFER",
                isVideo = isVideo
            )
            if (!sent) {
                callEngine.endCall()
                _uiNotice.value = getApplication<Application>().getString(R.string.notice_peer_unreachable)
            }
        }
    }

    fun acceptIncomingCall(hasMicPermission: Boolean) {
        latestCallHasMicPerm = hasMicPermission
        val cur = callEngine.session.value ?: return
        val repo = _repository.value ?: return
        callEngine.markConnected()
        viewModelScope.launch {
            val peer = repo.getContact(cur.peerKeyId)
            if (peer != null && peer.publicKeyBase64.isNotBlank()) {
                val (host, port) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
                transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, host, port, "ANSWER", cur.isVideo)
                startCallAudioPipeline(peer.keyId, cur.isVideo, cur.isSelf)
            }
        }
    }

    fun sendCallVideoFrame(jpegBytes: ByteArray) {
        val cur = callEngine.session.value ?: return
        if (!cur.isVideo || !cur.isCameraEnabled || jpegBytes.isEmpty()) return
        if (cur.isSelf) {
            callEngine.updateRemoteVideoFrame(jpegBytes)
            return
        }
        if (cur.status != ActiveCallStatus.CONNECTED) return
        if (!videoFrameSending.compareAndSet(false, true)) return
        val repo = _repository.value ?: run {
            videoFrameSending.set(false)
            return
        }
        viewModelScope.launch {
            try {
                val peer = repo.getContact(cur.peerKeyId) ?: return@launch
                if (peer.publicKeyBase64.isBlank()) return@launch
                val (host, port) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
                transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, host, port, "VIDEO", true, jpegBytes)
            } finally {
                videoFrameSending.set(false)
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
                    val (host, port) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
                    transport.sendCallSignal(peer.keyId, peer.publicKeyBase64, host, port, "END", ended.isVideo)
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
            val freshRepo = withContext(Dispatchers.IO) {
                val freshDek = prefs.getOrCreateDatabaseDek()
                val freshDb = try {
                    AppDatabase.openVerifiedDatabase(getApplication(), freshDek)
                } finally {
                    CryptoEngine.wipeBytes(freshDek)
                }
                VaultRepository(getApplication(), freshDb, prefs, mediaVault).also { created ->
                    runCatching { created.initializeSignalIdentity() }
                }
            }
            _repository.value = freshRepo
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

    suspend fun buildPairingCodeAsync(profile: UserProfile, localAddress: String): String =
        _repository.value?.buildPairingCodeAsync(profile, localAddress).orEmpty()

    suspend fun loadSafetyNumber(peerPublicKeyBase64: String, peerKeyId: String? = null): String =
        withContext(Dispatchers.IO) {
            val repo = _repository.value
            val me = profile.value
            if (peerKeyId != null && repo != null) {
                val pinned = runCatching { repo.signalManager.getPinnedIdentityBase64(peerKeyId) }.getOrNull()
                if (!pinned.isNullOrBlank()) {
                    repo.signalManager.computeSafetyNumber(me.keyId, peerKeyId, pinned)?.let { return@withContext it }
                }
            }
            if (me.publicKeyBase64.isBlank() || peerPublicKeyBase64.isBlank()) return@withContext ""
            CryptoEngine.computeSafetyNumber(me.publicKeyBase64, peerPublicKeyBase64)
        }

    fun safetyNumberFor(peerPublicKeyBase64: String, peerKeyId: String? = null): String {
        val me = profile.value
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
        var missingKey = false
        for (targetId in targetIds) {
            val peer = repo.getContact(targetId) ?: continue
            val (liveHost, livePort) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
            if (peer.publicKeyBase64.isBlank()) {
                missingKey = true
                transport.sendKeyHello(peer.keyId, liveHost, livePort)
                continue
            }
            val ok = transport.sendEncryptedMessage(
                peerKeyId = peer.keyId,
                peerPublicKeyBase64 = peer.publicKeyBase64,
                lanHost = liveHost,
                lanPort = livePort,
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
            if (ok) {
                anySent = true
            } else {
                val liveElsewhere = discoveredPeers.value.any { it.keyId.equals(peer.keyId, true) } ||
                    serverPeers.value.any { it.keyId.equals(peer.keyId, true) }
                if (!liveElsewhere) {
                    repo.updatePeerPresence(peer.keyId, false, null, 0)
                }
            }
        }
        repo.updateMessageStatus(
            messageId,
            if (anySent) MessageDeliveryStatus.SENT else MessageDeliveryStatus.PENDING
        )
        if (!anySent) {
            _uiNotice.value = getApplication<Application>().getString(
                if (missingKey) R.string.notice_peer_key_missing else R.string.notice_message_queued_offline
            )
        }
    }

    private suspend fun flushPendingMessages(onlyPeerKeyId: String? = null) = flushMutex.withLock {
        val repo = _repository.value ?: return@withLock
        val pending = withContext(Dispatchers.IO) { repo.getPendingOutgoingMessages() }
        if (pending.isEmpty()) return@withLock
        for (msg in pending) {
            val conv = repo.getConversation(msg.conversationId) ?: continue
            if (conv.isSelf) {
                repo.updateMessageStatus(msg.messageId, MessageDeliveryStatus.READ)
                continue
            }
            if (onlyPeerKeyId != null && !conv.isGroup && !conv.peerKeyId.equals(onlyPeerKeyId, ignoreCase = true)) {
                continue
            }
            val mediaBytes = msg.mediaEncPath?.let { path ->
                runCatching { mediaVault.decryptToBytes(path) }.getOrNull()
            }
            val wf = msg.waveformCsv.split(",").mapNotNull { it.toFloatOrNull() }
            val targetIds = if (conv.isGroup) {
                conv.memberKeyIdsCsv.split(",").filter { it.isNotBlank() && it != profile.value.keyId }
            } else {
                listOfNotNull(conv.peerKeyId)
            }
            var anySent = false
            for (targetId in targetIds) {
                val peer = repo.getContact(targetId) ?: continue
                if (peer.publicKeyBase64.isBlank()) continue
                val (liveHost, livePort) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
                val isReachable = (liveHost != null && livePort > 0 &&
                    discoveredPeers.value.any { it.keyId.equals(peer.keyId, true) }) || isRelayActive.value
                if (!isReachable) continue
                val plainText = CryptoEngine.decryptLocalString(msg.contentCipher, msg.contentIv)
                val ok = transport.sendEncryptedMessage(
                    peerKeyId = peer.keyId,
                    peerPublicKeyBase64 = peer.publicKeyBase64,
                    lanHost = liveHost,
                    lanPort = livePort,
                    messageId = msg.messageId,
                    type = runCatching { MessageType.valueOf(msg.type) }.getOrDefault(MessageType.TEXT),
                    plaintext = plainText,
                    mediaBytes = mediaBytes,
                    mediaMimeType = msg.mediaMimeType,
                    mediaFileName = msg.mediaFileName,
                    mediaDurationMs = msg.mediaDurationMs,
                    waveform = wf,
                    timestamp = msg.timestamp
                )
                if (ok) anySent = true
            }
            if (anySent) {
                repo.updateMessageStatus(msg.messageId, MessageDeliveryStatus.SENT)
            }
        }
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
            val (liveHost, livePort) = resolveLiveEndpoint(peer.keyId, peer.lanHost, peer.lanPort)
            transport.sendEncryptedStatus(
                peer.keyId, peer.publicKeyBase64, liveHost, livePort,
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
        lastSeenByPacketMs[senderKeyId.uppercase()] = System.currentTimeMillis()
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

    override suspend fun onIncomingMessageEdit(
        messageId: String,
        senderKeyId: String,
        newText: String,
        editedAt: Long
    ) {
        val repo = _repository.value ?: return
        lastSeenByPacketMs[senderKeyId.uppercase()] = System.currentTimeMillis()
        repo.applyRemoteEdit(messageId, newText, editedAt)
    }

    override suspend fun onPeerSignalIdentityChanged(
        peerKeyId: String,
        expectedIdentityKeyBase64: String,
        receivedIdentityKeyBase64: String
    ) {
        _uiNotice.value = "Sicherheitscode geändert: Der Schlüssel von $peerKeyId wurde aktualisiert."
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
        lastSeenByPacketMs[ownerKeyId.uppercase()] = System.currentTimeMillis()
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
        lastSeenByPacketMs[senderKeyId.uppercase()] = System.currentTimeMillis()
        when (signalType) {
            "OFFER" -> {
                var peer = repo?.getContact(senderKeyId)
                if (repo != null && (peer == null || peer.publicKeyBase64.isBlank()) &&
                    CryptoEngine.verifyKeyIdBinding(senderKeyId, senderPubKeyBase64)
                ) {
                    repo.addOrUpdatePeer(
                        keyId = senderKeyId,
                        displayName = senderName,
                        publicKeyBase64 = senderPubKeyBase64,
                        isOnline = true
                    )
                    peer = repo.getContact(senderKeyId)
                }
                callEngine.showIncomingCall(senderKeyId, peer?.displayName ?: senderName, peer?.avatarEncPath, isVideo)
            }
            "ANSWER" -> {
                callEngine.markConnected()
                startCallAudioPipeline(senderKeyId, isVideo, false)
            }
            "AUDIO" -> if (payloadBytes != null) callEngine.playIncomingPcmFrame(payloadBytes)
            "VIDEO" -> if (payloadBytes != null) callEngine.updateRemoteVideoFrame(payloadBytes)
            "END" -> callEngine.endCall()
        }
    }

    override suspend fun onIncomingKeyHello(
        senderKeyId: String,
        senderName: String,
        senderPubKeyBase64: String,
        senderHost: String?,
        senderPort: Int
    ) {
        val repo = _repository.value ?: return
        if (!CryptoEngine.verifyKeyIdBinding(senderKeyId, senderPubKeyBase64)) return
        val normalized = senderKeyId.trim().uppercase()
        lastSeenByPacketMs[normalized] = System.currentTimeMillis()
        val existing = repo.getContact(normalized)
        val shouldReply = existing == null || existing.publicKeyBase64.isBlank() ||
            (senderHost != null && senderHost != existing.lanHost)
        repo.addOrUpdatePeer(
            keyId = normalized,
            displayName = senderName.ifBlank { existing?.displayName ?: normalized },
            publicKeyBase64 = senderPubKeyBase64,
            lanHost = senderHost ?: existing?.lanHost,
            lanPort = if (senderPort > 0) senderPort else (existing?.lanPort ?: 0),
            isOnline = true
        )
        if (shouldReply) {
            transport.sendKeyHello(normalized, senderHost ?: existing?.lanHost, if (senderPort > 0) senderPort else (existing?.lanPort ?: 0))
        }
        flushPendingMessages(normalized)
    }

    override fun onCleared() {
        super.onCleared()
        voiceHelper.stopPlayback()
        callEngine.endCall()
        PrivateServerForegroundService.stopService(getApplication())
        privateServer.stop()
        transport.stopAll()
    }
}
