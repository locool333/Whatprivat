package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Base64
import com.example.crypto.CryptoEngine
import com.example.crypto.SignalCipherEnvelope
import com.example.crypto.SignalDecryptResult
import com.example.crypto.SignalProtocolManager
import com.example.crypto.SignalPublicPreKeyBundle
import com.example.data.DiscoveredPeer
import com.example.data.MessageType
import com.example.data.StatusType
import com.example.data.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyAgreement
import javax.crypto.SecretKey

enum class RelayConnectionState {
    DISCONNECTED, CONNECTING, CONNECTED, BLOCKED_BY_KILL_SWITCH, ERROR
}

data class ServerProbeResult(
    val reachable: Boolean,
    val rttMs: Long,
    val transportEncrypted: Boolean = false,
    val error: String = ""
)

interface TransportEventListener {
    suspend fun onIncomingEncryptedMessage(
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
    )

    suspend fun onIncomingAck(messageId: String, status: String)

    suspend fun onIncomingMessageEdit(
        messageId: String,
        senderKeyId: String,
        newText: String,
        editedAt: Long
    ) = Unit

    suspend fun onIncomingStatus(
        statusId: String,
        ownerKeyId: String,
        ownerName: String,
        type: StatusType,
        caption: String,
        mediaBytes: ByteArray?,
        backgroundColorHex: Long,
        timestamp: Long
    )

    suspend fun onIncomingCallSignal(
        signalType: String,
        senderKeyId: String,
        senderName: String,
        senderPubKeyBase64: String,
        isVideo: Boolean,
        payloadBytes: ByteArray?
    )

    suspend fun onIncomingKeyHello(
        senderKeyId: String,
        senderName: String,
        senderPubKeyBase64: String,
        senderHost: String?,
        senderPort: Int
    ) = Unit

    suspend fun onPeerSignalIdentityChanged(
        peerKeyId: String,
        expectedIdentityKeyBase64: String,
        receivedIdentityKeyBase64: String
    ) = Unit
}

private class PersistentLanConnection(
    val endpointKey: String,
    val socket: Socket,
    val output: DataOutputStream
)

class P2PTransportManager(
    private val context: Context,
    private val listener: TransportEventListener,
    private var signalManager: SignalProtocolManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val seenEnvelopeIds: MutableSet<String> = Collections.synchronizedSet(
        Collections.newSetFromMap(
            object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 1024
            }
        )
    )
    private val failedLanUntilMs = ConcurrentHashMap<String, Long>()
    private val lanConnectionPool = ConcurrentHashMap<String, PersistentLanConnection>()
    private val peerPreKeyBundles = ConcurrentHashMap<String, SignalPublicPreKeyBundle>()
    private val peerPublicKeys = ConcurrentHashMap<String, String>()
    private val activeCallMediaKeys = ConcurrentHashMap<String, SecretKey>()

    private var serverSocket: ServerSocket? = null
    private var localPort: Int = 0
    private var activeProfile: UserProfile? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var webSocket: WebSocket? = null
    private var currentRelayConfigKey: String = ""

    private var privateClientSocket: Socket? = null
    private var privateClientOut: DataOutputStream? = null
    private var privateClientTransportKey: SecretKey? = null
    private var privateClientJob: Job? = null
    private var privateClientKey: String = ""
    private var lastServerRttMs: Long? = null

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = _discoveredPeers.asStateFlow()

    private val _serverPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val serverPeers: StateFlow<List<DiscoveredPeer>> = _serverPeers.asStateFlow()

    private val _localAddress = MutableStateFlow("")
    val localAddress: StateFlow<String> = _localAddress.asStateFlow()

    private val _isLanActive = MutableStateFlow(false)
    val isLanActive: StateFlow<Boolean> = _isLanActive.asStateFlow()

    private val _relayState = MutableStateFlow(RelayConnectionState.DISCONNECTED)
    val relayState: StateFlow<RelayConnectionState> = _relayState.asStateFlow()

    private val _relayError = MutableStateFlow<String?>(null)
    val relayError: StateFlow<String?> = _relayError.asStateFlow()

    private val _privateClientState = MutableStateFlow(RelayConnectionState.DISCONNECTED)
    val privateClientState: StateFlow<RelayConnectionState> = _privateClientState.asStateFlow()

    private val _serverLatencyMs = MutableStateFlow<Long?>(null)
    val serverLatencyMs: StateFlow<Long?> = _serverLatencyMs.asStateFlow()

    fun setSignalProtocolManager(mgr: SignalProtocolManager?) {
        this.signalManager = mgr
        if (mgr != null) {
            peerPreKeyBundles.forEach { (peerKeyId, bundle) ->
                if (!mgr.hasSession(peerKeyId)) {
                    mgr.processPreKeyBundle(peerKeyId, bundle)
                }
            }
        }
    }

    fun registerPeerSignalBundle(peerKeyId: String, bundle: SignalPublicPreKeyBundle) {
        val norm = peerKeyId.trim().uppercase()
        if (norm.isNotBlank()) {
            peerPreKeyBundles[norm] = bundle
            signalManager?.let { mgr ->
                if (!mgr.hasSession(norm)) {
                    mgr.processPreKeyBundle(norm, bundle)
                }
            }
        }
    }

    fun setActiveCallMediaKey(peerKeyId: String, key: SecretKey?) {
        val norm = peerKeyId.trim().uppercase()
        if (key == null) activeCallMediaKeys.remove(norm)
        else activeCallMediaKeys[norm] = key
    }

    fun hasActiveRelayRoute(): Boolean {
        return _privateClientState.value == RelayConnectionState.CONNECTED ||
            _relayState.value == RelayConnectionState.CONNECTED
    }

    fun start(profile: UserProfile, privateServerPort: Int = PrivateRelayServer.DEFAULT_PORT) {
        activeProfile = profile
        if (profile.lanDiscoveryEnabled && !profile.torProxyEnabled) {
            startLanServerAndNsd(profile)
        } else {
            stopLanDiscovery()
        }

        val relay = profile.relayUrl.trim()
        if (relay.isBlank() || (profile.torKillSwitchEnabled && !profile.torProxyEnabled)) {
            if (profile.torKillSwitchEnabled && !profile.torProxyEnabled && relay.isNotBlank()) {
                disconnectRelay()
                _relayState.value = RelayConnectionState.BLOCKED_BY_KILL_SWITCH
                _relayError.value = "Durch Tor Kill-Switch blockiert"
            } else {
                disconnectRelay()
            }
        } else {
            val validation = TorNetworkGuard.validateRelayUrl(
                rawUrl = relay,
                torProxyEnabled = profile.torProxyEnabled,
                torKillSwitchEnabled = profile.torKillSwitchEnabled
            )
            when (validation) {
                is RelayUrlValidationResult.Invalid -> {
                    disconnectRelay()
                    _relayState.value = RelayConnectionState.ERROR
                    _relayError.value = validation.reason
                    MemoryTrafficLedger.record(
                        direction = TrafficDirection.BLOCKED,
                        protocol = "RELAY",
                        destinationLabel = relay,
                        note = validation.reason
                    )
                }
                is RelayUrlValidationResult.Valid -> {
                    val cfgKey = "${validation.normalizedUrl}|${profile.torProxyEnabled}|${profile.torProxyHost}:${profile.torProxyPort}|${profile.relayTlsPinSha256}"
                    if (cfgKey != currentRelayConfigKey || _relayState.value == RelayConnectionState.DISCONNECTED) {
                        connectRelay(validation, cfgKey, profile)
                    }
                }
            }
        }

        val targetHost = if (profile.hostPrivateServerEnabled) "127.0.0.1" else profile.clientServerHost.trim()
        val targetPort = if (profile.hostPrivateServerEnabled) privateServerPort else profile.clientServerPort
        val targetToken = if (profile.hostPrivateServerEnabled) profile.privateServerToken else profile.clientServerToken
        val desiredKey = "$targetHost:$targetPort:$targetToken:${profile.keyId}:${profile.torProxyEnabled}"
        if (targetHost.isNotBlank() && targetPort in 1..65535 && targetToken.isNotBlank()) {
            if (profile.torKillSwitchEnabled && !profile.torProxyEnabled && !TorNetworkGuard.isPrivateLanAddress(targetHost)) {
                disconnectPrivateServerClient()
                _privateClientState.value = RelayConnectionState.BLOCKED_BY_KILL_SWITCH
            } else if (desiredKey != privateClientKey || privateClientJob?.isActive != true) {
                connectPrivateServerClient(targetHost, targetPort, targetToken, profile)
            }
        } else {
            disconnectPrivateServerClient()
        }
    }

    fun stopAll() {
        stopLanDiscovery()
        closeAllLanPoolConnections()
        disconnectRelay()
        disconnectPrivateServerClient()
        activeCallMediaKeys.clear()
    }

    private fun closeAllLanPoolConnections() {
        lanConnectionPool.values.forEach { runCatching { it.socket.close() } }
        lanConnectionPool.clear()
    }

    fun refreshLocalAddress() {
        val ip = findLocalIpv4Address()
        _localAddress.value = if (ip != null && localPort > 0) "$ip:$localPort" else ip.orEmpty()
    }

    suspend fun probeServerConnection(
        host: String,
        port: Int,
        token: String,
        url: String,
        tlsPin: String,
        profile: UserProfile
    ): ServerProbeResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (url.isNotBlank()) {
            val validation = TorNetworkGuard.validateRelayUrl(url, profile.torProxyEnabled, profile.torKillSwitchEnabled)
            if (validation is RelayUrlValidationResult.Invalid) {
                return@withContext ServerProbeResult(false, 0L, error = validation.reason)
            }
            val valid = validation as RelayUrlValidationResult.Valid
            return@withContext runCatching {
                val socket = if (profile.torProxyEnabled) {
                    TorNetworkGuard.openSocks5RemoteDnsSocket(
                        profile.torProxyHost,
                        profile.torProxyPort,
                        valid.host,
                        valid.port,
                        5000
                    )
                } else {
                    Socket().apply { connect(InetSocketAddress(valid.host, valid.port), 4000) }
                }
                socket.close()
                val rtt = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                ServerProbeResult(true, rtt, transportEncrypted = true)
            }.getOrElse {
                ServerProbeResult(false, 0L, error = it.localizedMessage ?: "Unreachable")
            }
        }
        if (host.isBlank() || port !in 1..65535) {
            return@withContext ServerProbeResult(false, 0L, error = "Invalid host/port")
        }
        if (profile.torKillSwitchEnabled && !profile.torProxyEnabled && !TorNetworkGuard.isPrivateLanAddress(host)) {
            return@withContext ServerProbeResult(false, 0L, error = "Blocked by Tor Kill-Switch")
        }
        runCatching {
            val socket = if (profile.torProxyEnabled && !TorNetworkGuard.isPrivateLanAddress(host)) {
                TorNetworkGuard.openSocks5RemoteDnsSocket(profile.torProxyHost, profile.torProxyPort, host, port, 5000)
            } else {
                Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(host, port), 3500)
                }
            }
            socket.use { s ->
                s.soTimeout = 3500
                if (token.isNotBlank()) {
                    val out = DataOutputStream(s.getOutputStream())
                    val inp = DataInputStream(s.getInputStream())
                    val ephKp = generateEphemeralEcKeyPair()
                    val auth = JSONObject().apply {
                        put("cmd", "SRV_AUTH")
                        put("keyId", profile.keyId)
                        put("name", profile.displayName)
                        put("pk", profile.publicKeyBase64)
                        put("supportsPeers", false)
                        put("tokenProof", CryptoEngine.hmacSha256Hex(token, profile.keyId))
                        put("ephPk", Base64.encodeToString(ephKp.public.encoded, Base64.NO_WRAP))
                    }.toString()
                    writeRawFrame(out, auth)
                    val len = inp.readInt()
                    if (len in 1..262_144) {
                        val buf = ByteArray(len)
                        inp.readFully(buf)
                        val resp = JSONObject(String(buf, Charsets.UTF_8))
                        val rtt = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        if (resp.optString("cmd") == "SRV_OK") {
                            return@use ServerProbeResult(true, rtt, transportEncrypted = resp.has("ephPk"))
                        }
                        return@use ServerProbeResult(false, rtt, error = resp.optString("reason", "AUTH_DENIED"))
                    }
                }
                val rtt = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                ServerProbeResult(true, rtt, transportEncrypted = false)
            }
        }.getOrElse {
            ServerProbeResult(false, 0L, error = it.localizedMessage ?: "Connection failed")
        }
    }

    private fun startLanServerAndNsd(profile: UserProfile) {
        if (serverSocket == null || serverSocket?.isClosed == true) {
            scope.launch {
                runCatching {
                    val ss = ServerSocket(0)
                    serverSocket = ss
                    localPort = ss.localPort
                    refreshLocalAddress()
                    registerNsdService(localPort)
                    startNsdDiscovery(profile.keyId)
                    _isLanActive.value = true
                    while (!ss.isClosed) {
                        val client = ss.accept()
                        scope.launch { handleIncomingSocket(client) }
                    }
                }.onFailure {
                    _isLanActive.value = false
                }
            }
        } else if (discoveryListener == null && localPort > 0) {
            registerNsdService(localPort)
            startNsdDiscovery(profile.keyId)
            _isLanActive.value = true
        }
    }

    private fun stopLanDiscovery() {
        runCatching { registrationListener?.let { nsdManager?.unregisterService(it) } }
        runCatching { discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) } }
        registrationListener = null
        discoveryListener = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        localPort = 0
        _isLanActive.value = false
        _discoveredPeers.value = emptyList()
        refreshLocalAddress()
    }

    /**
     * Broadcasts ONLY a rotating ephemeral tag and port over mDNS/DNS-SD.
     * Never exposes permanent Key-ID, displayName, or publicKey in cleartext LAN broadcasts.
     */
    private fun registerNsdService(port: Int) {
        val mgr = nsdManager ?: return
        runCatching { registrationListener?.let { mgr.unregisterService(it) } }
        val ephemeralTag = CryptoEngine.generateRandomBytes(4).joinToString("") { "%02x".format(it) }
        val info = NsdServiceInfo().apply {
            serviceName = "PrivChat-${ephemeralTag.take(6)}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("ver", "3")
            setAttribute("tag", ephemeralTag)
        }
        val regListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = regListener
        runCatching { mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener) }
    }

    private fun startNsdDiscovery(myKeyId: String) {
        val mgr = nsdManager ?: return
        runCatching { discoveryListener?.let { mgr.stopServiceDiscovery(it) } }
        val discListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != SERVICE_TYPE && !service.serviceType.contains("privchat")) return
                runCatching {
                    mgr.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val host = serviceInfo.host?.hostAddress ?: return
                            val port = serviceInfo.port
                            if (!TorNetworkGuard.isPrivateLanAddress(host) || port !in 1..65535) return
                            if (host == findLocalIpv4Address() && port == localPort) return
                            failedLanUntilMs.remove("$host:$port")
                            // Perform direct unicast authenticated KEY_HELLO instead of trusting cleartext mDNS attributes
                            val profile = activeProfile ?: return
                            if (profile.keyId == myKeyId && localPort > 0) {
                                scope.launch {
                                    sendDirectLanHelloProbe(host, port, serviceInfo.serviceName, profile)
                                }
                            }
                        }
                    })
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                _discoveredPeers.update { list ->
                    list.filterNot { it.serviceName == service.serviceName }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discoveryListener = discListener
        runCatching { mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener) }
    }

    private suspend fun sendDirectLanHelloProbe(
        host: String,
        port: Int,
        serviceName: String,
        profile: UserProfile
    ) {
        val hello = buildKeyHelloJson(profile, targetKeyId = "")
        val sent = sendOverLanPool(host, port, hello)
        if (sent) {
            // Peer will reply via KEY_HELLO on replyPort with verified Key-ID + Signal bundle
            val placeholder = _discoveredPeers.value.find { it.host == host && it.port == port }
            if (placeholder != null && placeholder.serviceName != serviceName) {
                _discoveredPeers.update { list ->
                    list.map { if (it.host == host && it.port == port) it.copy(serviceName = serviceName) else it }
                }
            }
        }
    }

    private fun connectPrivateServerClient(host: String, port: Int, token: String, profile: UserProfile) {
        disconnectPrivateServerClient()
        val connKey = "$host:$port:$token:${profile.keyId}:${profile.torProxyEnabled}"
        privateClientKey = connKey
        _privateClientState.value = RelayConnectionState.CONNECTING
        privateClientJob = scope.launch {
            var backoffMs = 1500L
            while (isActive && privateClientKey == connKey) {
                var activeSocket: Socket? = null
                _privateClientState.value = RelayConnectionState.CONNECTING
                val shouldKeepRetrying = runCatching {
                    val authStartMs = System.currentTimeMillis()
                    val socket = if (profile.torProxyEnabled && !TorNetworkGuard.isPrivateLanAddress(host)) {
                        TorNetworkGuard.openSocks5RemoteDnsSocket(
                            proxyHost = profile.torProxyHost,
                            proxyPort = profile.torProxyPort,
                            targetHost = host,
                            targetPort = port
                        )
                    } else {
                        Socket().apply {
                            tcpNoDelay = true
                            connect(InetSocketAddress(host, port), 5000)
                        }
                    }
                    activeSocket = socket
                    socket.soTimeout = 0
                    privateClientSocket = socket
                    val out = DataOutputStream(socket.getOutputStream())
                    val input = DataInputStream(socket.getInputStream())
                    privateClientOut = out

                    val ephKp = generateEphemeralEcKeyPair()
                    val authFrame = JSONObject().apply {
                        put("cmd", "SRV_AUTH")
                        put("keyId", profile.keyId)
                        put("name", profile.displayName)
                        put("pk", profile.publicKeyBase64)
                        put("supportsPeers", true)
                        put("tokenProof", CryptoEngine.hmacSha256Hex(token, profile.keyId))
                        put("ephPk", Base64.encodeToString(ephKp.public.encoded, Base64.NO_WRAP))
                    }.toString()
                    synchronized(out) { writeRawFrame(out, authFrame) }
                    MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "PRIVATE_TCP", "$host:$port", authFrame.length, "SRV_AUTH")

                    val respLen = input.readInt()
                    if (respLen <= 0 || respLen > 262_144) throw IllegalStateException("Bad auth response")
                    val respBuf = ByteArray(respLen)
                    input.readFully(respBuf)
                    val resp = JSONObject(String(respBuf, Charsets.UTF_8))
                    if (resp.optString("cmd") != "SRV_OK") {
                        _privateClientState.value = RelayConnectionState.ERROR
                        _relayError.value = resp.optString("reason", "AUTH_DENIED")
                        runCatching { socket.close() }
                        return@runCatching false
                    }

                    val rtt = (System.currentTimeMillis() - authStartMs).coerceAtLeast(1L)
                    lastServerRttMs = rtt
                    _serverLatencyMs.value = rtt

                    val serverEphB64 = resp.optString("ephPk", "").trim()
                    privateClientTransportKey = if (serverEphB64.isNotBlank()) {
                        deriveSessionTransportKey(ephKp, serverEphB64)
                    } else null

                    backoffMs = 1500L
                    _privateClientState.value = RelayConnectionState.CONNECTED
                    _relayError.value = null
                    updateServerPeersFromJson(resp.optJSONArray("peerList"), profile.keyId)

                    val pingJob = launch {
                        while (isActive && !socket.isClosed) {
                            delay(25_000L)
                            val pingStart = System.currentTimeMillis()
                            runCatching {
                                sendPrivateClientFrame(out, """{"cmd":"PING"}""")
                                lastServerRttMs = pingStart
                            }
                        }
                    }

                    try {
                        while (isActive && !socket.isClosed) {
                            val len = input.readInt()
                            if (len <= 0 || len > 6_000_000) break
                            val buf = ByteArray(len)
                            input.readFully(buf)
                            val tKey = privateClientTransportKey
                            val raw = if (tKey != null) {
                                val plain = CryptoEngine.decryptBytesWithKey(tKey, buf) ?: continue
                                String(plain, Charsets.UTF_8)
                            } else {
                                String(buf, Charsets.UTF_8)
                            }
                            if (raw.contains(""""cmd":"PONG"""")) {
                                val started = lastServerRttMs
                                if (started != null && started > 0L) {
                                    _serverLatencyMs.value = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                                }
                                continue
                            }
                            if (raw.contains(""""cmd":"SRV_PEERS"""")) {
                                runCatching {
                                    val arr = JSONObject(raw).optJSONArray("peers")
                                    updateServerPeersFromJson(arr, profile.keyId)
                                }
                                continue
                            }
                            MemoryTrafficLedger.record(TrafficDirection.INBOUND, "PRIVATE_TCP", "$host:$port", len, "envelope")
                            processRawEnvelope(raw, remoteHost = null)
                        }
                    } finally {
                        pingJob.cancel()
                    }
                    true
                }.getOrElse {
                    if (activeSocket == null || privateClientSocket === activeSocket) {
                        _privateClientState.value = RelayConnectionState.ERROR
                    }
                    true
                }

                runCatching { activeSocket?.close() }
                if (privateClientSocket === activeSocket) {
                    privateClientSocket = null
                    privateClientOut = null
                    privateClientTransportKey = null
                }
                _serverPeers.value = emptyList()
                if (!shouldKeepRetrying || !isActive || privateClientKey != connKey) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(8000L)
            }
        }
    }

    private fun sendPrivateClientFrame(out: DataOutputStream, json: String) {
        val plain = json.toByteArray(Charsets.UTF_8)
        val tKey = privateClientTransportKey
        val payload = if (tKey != null) CryptoEngine.encryptBytesWithKey(tKey, plain) else plain
        synchronized(out) {
            out.writeInt(payload.size)
            out.write(payload)
            out.flush()
        }
    }

    private fun updateServerPeersFromJson(arr: JSONArray?, myKeyId: String) {
        if (arr == null) return
        val list = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val kid = obj.optString("keyId").trim().uppercase()
                if (kid.isBlank() || kid == myKeyId.uppercase()) continue
                val pk = obj.optString("pk")
                if (pk.isNotBlank() && !CryptoEngine.verifyKeyIdBinding(kid, pk)) continue
                if (pk.isNotBlank()) peerPublicKeys[kid] = pk
                val name = obj.optString("name").ifBlank { kid }
                add(
                    DiscoveredPeer(
                        keyId = kid,
                        displayName = name,
                        publicKeyBase64 = pk,
                        host = "",
                        port = 0,
                        serviceName = "PrivateServer"
                    )
                )
            }
        }
        _serverPeers.value = list
    }

    private fun disconnectPrivateServerClient() {
        privateClientKey = ""
        privateClientJob?.cancel()
        privateClientJob = null
        runCatching { privateClientSocket?.close() }
        privateClientSocket = null
        privateClientOut = null
        privateClientTransportKey = null
        _serverPeers.value = emptyList()
        _privateClientState.value = RelayConnectionState.DISCONNECTED
    }

    private fun connectRelay(valid: RelayUrlValidationResult.Valid, cfgKey: String, profile: UserProfile) {
        disconnectRelay()
        currentRelayConfigKey = cfgKey
        _relayState.value = RelayConnectionState.CONNECTING
        _relayError.value = null
        val connectStart = System.currentTimeMillis()
        val client = TorNetworkGuard.buildSafeOkHttpClient(
            relayHost = valid.host,
            torProxyEnabled = profile.torProxyEnabled,
            torKillSwitchEnabled = profile.torKillSwitchEnabled,
            torHost = profile.torProxyHost,
            torPort = profile.torProxyPort,
            tlsPinSha256 = profile.relayTlsPinSha256
        )
        val req = Request.Builder().url(valid.normalizedUrl).build()
        webSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _relayState.value = RelayConnectionState.CONNECTED
                _relayError.value = null
                _serverLatencyMs.value = (System.currentTimeMillis() - connectStart).coerceAtLeast(1L)
                // Minimize registration metadata on external WSS relays (Key-ID + publicKey only)
                val reg = JSONObject().apply {
                    put("envelopeType", "REGISTER")
                    put("keyId", profile.keyId)
                    put("publicKey", profile.publicKeyBase64)
                }.toString()
                webSocket.send(reg)
                MemoryTrafficLedger.record(
                    TrafficDirection.OUTBOUND,
                    if (profile.torProxyEnabled) "WSS/TOR" else "WSS",
                    valid.host,
                    reg.length,
                    "REGISTER"
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                MemoryTrafficLedger.record(
                    TrafficDirection.INBOUND,
                    if (profile.torProxyEnabled) "WSS/TOR" else "WSS",
                    valid.host,
                    text.length,
                    "envelope"
                )
                scope.launch { processRawEnvelope(text, remoteHost = null) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _relayState.value = RelayConnectionState.DISCONNECTED
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _relayState.value = RelayConnectionState.ERROR
                _relayError.value = t.localizedMessage ?: "Relay connection failed"
                MemoryTrafficLedger.record(
                    TrafficDirection.BLOCKED,
                    if (profile.torProxyEnabled) "WSS/TOR" else "WSS",
                    valid.host,
                    0,
                    t.javaClass.simpleName
                )
            }
        })
    }

    private fun disconnectRelay() {
        currentRelayConfigKey = ""
        runCatching { webSocket?.close(1000, "Mode switched") }
        webSocket = null
        _relayState.value = RelayConnectionState.DISCONNECTED
        _relayError.value = null
    }

    suspend fun sendEncryptedMessage(
        peerKeyId: String,
        peerPublicKeyBase64: String,
        lanHost: String?,
        lanPort: Int,
        messageId: String,
        type: MessageType,
        plaintext: String,
        mediaBytes: ByteArray? = null,
        mediaMimeType: String? = null,
        mediaFileName: String? = null,
        mediaDurationMs: Long = 0L,
        waveform: List<Float> = emptyList(),
        timestamp: Long = System.currentTimeMillis()
    ): Boolean {
        val profile = activeProfile ?: return false
        if (peerPublicKeyBase64.isNotBlank()) peerPublicKeys[peerKeyId.trim().uppercase()] = peerPublicKeyBase64
        val innerJson = JSONObject().apply {
            put("et", "MESSAGE")
            put("from", profile.keyId)
            put("fromName", profile.displayName)
            put("fromPk", profile.publicKeyBase64)
            put("msgId", messageId)
            put("type", type.name)
            put("text", plaintext)
            put("ts", timestamp)
            if (localPort > 0) put("replyPort", localPort)
            attachMySignalBundleIfAvailable(this)
            if (mediaBytes != null && mediaBytes.isNotEmpty() && mediaBytes.size <= 3_500_000) {
                put("mediaB64", Base64.encodeToString(mediaBytes, Base64.NO_WRAP))
                put("mediaMime", mediaMimeType ?: "application/octet-stream")
                put("mediaName", mediaFileName ?: "media")
                put("mediaDur", mediaDurationMs)
            }
            if (waveform.isNotEmpty()) {
                put("wf", waveform.joinToString(",") { "%.2f".format(it) })
            }
        }.toString()

        val envelope = wrapEncryptedEnvelope(
            profile = profile,
            targetKeyId = peerKeyId,
            peerPublicKeyBase64 = peerPublicKeyBase64,
            innerJson = innerJson
        ) ?: return false

        return dispatchEnvelope(envelope, lanHost, lanPort)
    }

    suspend fun sendMessageEdit(
        peerKeyId: String,
        peerPublicKeyBase64: String,
        lanHost: String?,
        lanPort: Int,
        messageId: String,
        newText: String,
        editedAt: Long
    ): Boolean {
        val profile = activeProfile ?: return false
        val innerJson = JSONObject().apply {
            put("et", "EDIT")
            put("from", profile.keyId)
            put("fromName", profile.displayName)
            put("fromPk", profile.publicKeyBase64)
            put("msgId", messageId)
            put("newText", newText)
            put("editedAt", editedAt)
        }.toString()
        val envelope = wrapEncryptedEnvelope(profile, peerKeyId, peerPublicKeyBase64, innerJson) ?: return false
        return dispatchEnvelope(envelope, lanHost, lanPort)
    }

    suspend fun sendEncryptedStatus(
        peerKeyId: String,
        peerPublicKeyBase64: String,
        lanHost: String?,
        lanPort: Int,
        statusId: String,
        type: StatusType,
        caption: String,
        mediaBytes: ByteArray?,
        backgroundColorHex: Long,
        timestamp: Long
    ): Boolean {
        val profile = activeProfile ?: return false
        val innerJson = JSONObject().apply {
            put("et", "STATUS")
            put("from", profile.keyId)
            put("fromName", profile.displayName)
            put("fromPk", profile.publicKeyBase64)
            put("statusId", statusId)
            put("type", type.name)
            put("caption", caption)
            put("bg", backgroundColorHex)
            put("ts", timestamp)
            attachMySignalBundleIfAvailable(this)
            if (mediaBytes != null && mediaBytes.isNotEmpty() && mediaBytes.size <= 2_500_000) {
                put("mediaB64", Base64.encodeToString(mediaBytes, Base64.NO_WRAP))
            }
        }.toString()
        val envelope = wrapEncryptedEnvelope(profile, peerKeyId, peerPublicKeyBase64, innerJson) ?: return false
        return dispatchEnvelope(envelope, lanHost, lanPort)
    }

    suspend fun sendCallSignal(
        peerKeyId: String,
        peerPublicKeyBase64: String,
        lanHost: String?,
        lanPort: Int,
        signalType: String,
        isVideo: Boolean,
        payloadBytes: ByteArray? = null
    ): Boolean {
        val profile = activeProfile ?: return false
        val normPeer = peerKeyId.trim().uppercase()

        // Fast zero-DB-overhead path for real-time call AUDIO / VIDEO when per-call AEAD key is active
        val callKey = activeCallMediaKeys[normPeer]
        if (callKey != null && (signalType == "AUDIO" || signalType == "VIDEO") && payloadBytes != null) {
            val innerJson = JSONObject().apply {
                put("et", "CALL")
                put("from", profile.keyId)
                put("fromName", profile.displayName)
                put("fromPk", profile.publicKeyBase64)
                put("sig", signalType)
                put("video", isVideo)
                put("data", Base64.encodeToString(payloadBytes, Base64.NO_WRAP))
            }.toString()
            val enc = CryptoEngine.encryptWithKey(callKey, innerJson.toByteArray(Charsets.UTF_8))
            val envelope = JSONObject().apply {
                put("v", 3)
                put("to", normPeer)
                put("from", profile.keyId)
                put("scheme", "CALL_MEDIA_AEAD")
                put("ct", enc.ciphertextBase64)
                put("iv", enc.ivBase64)
            }.toString()
            return dispatchEnvelope(envelope, lanHost, lanPort)
        }

        val innerJson = JSONObject().apply {
            put("et", "CALL")
            put("from", profile.keyId)
            put("fromName", profile.displayName)
            put("fromPk", profile.publicKeyBase64)
            put("sig", signalType)
            put("video", isVideo)
            if (signalType == "OFFER" || signalType == "ANSWER") {
                attachMySignalBundleIfAvailable(this)
            }
            if (payloadBytes != null) {
                put("data", Base64.encodeToString(payloadBytes, Base64.NO_WRAP))
            }
        }.toString()
        val envelope = wrapEncryptedEnvelope(profile, peerKeyId, peerPublicKeyBase64, innerJson) ?: return false
        return dispatchEnvelope(envelope, lanHost, lanPort)
    }

    suspend fun sendKeyHello(
        peerKeyId: String,
        lanHost: String?,
        lanPort: Int
    ): Boolean {
        val profile = activeProfile ?: return false
        if (profile.publicKeyBase64.isBlank()) return false
        val envelope = buildKeyHelloJson(profile, peerKeyId.trim().uppercase())
        return dispatchEnvelope(envelope, lanHost, lanPort)
    }

    private fun buildKeyHelloJson(profile: UserProfile, targetKeyId: String): String {
        return JSONObject().apply {
            put("v", 3)
            put("envelopeType", "KEY_HELLO")
            put("from", profile.keyId)
            put("fromName", profile.displayName)
            put("fromPk", profile.publicKeyBase64)
            if (targetKeyId.isNotBlank()) put("to", targetKeyId)
            if (localPort > 0) put("replyPort", localPort)
            attachMySignalBundleIfAvailable(this)
        }.toString()
    }

    suspend fun sendAck(
        peerKeyId: String,
        lanHost: String?,
        lanPort: Int,
        messageId: String,
        status: String
    ) {
        val profile = activeProfile ?: return
        val peerPk = peerPublicKeys[peerKeyId.trim().uppercase()].orEmpty()
        val innerJson = JSONObject().apply {
            put("et", "ACK")
            put("from", profile.keyId)
            put("msgId", messageId)
            put("status", status)
        }.toString()
        val encrypted = if (peerPk.isNotBlank() || signalManager?.hasSession(peerKeyId) == true) {
            wrapEncryptedEnvelope(profile, peerKeyId, peerPk, innerJson)
        } else null
        val envelope = encrypted ?: JSONObject().apply {
            put("envelopeType", "ACK")
            put("from", profile.keyId)
            put("to", peerKeyId)
            put("msgId", messageId)
            put("status", status)
        }.toString()
        dispatchEnvelope(envelope, lanHost, lanPort)
    }

    private fun attachMySignalBundleIfAvailable(obj: JSONObject) {
        val mgr = signalManager ?: return
        val bundle = runCatching { mgr.getCachedPublicPreKeyBundle() ?: mgr.getPublicPreKeyBundle() }.getOrNull() ?: return
        obj.put("sigBundle", encodeSignalBundleJson(bundle))
    }

    private fun wrapEncryptedEnvelope(
        profile: UserProfile,
        targetKeyId: String,
        peerPublicKeyBase64: String,
        innerJson: String
    ): String? {
        val normTarget = targetKeyId.trim().uppercase()
        val plainBytes = innerJson.toByteArray(Charsets.UTF_8)

        // 1) Prefer Signal Protocol PQXDH + Double Ratchet when session or PreKey bundle is available
        val sigMgr = signalManager
        if (sigMgr != null && normTarget.isNotBlank()) {
            if (!sigMgr.hasSession(normTarget)) {
                peerPreKeyBundles[normTarget]?.let { bundle ->
                    sigMgr.processPreKeyBundle(normTarget, bundle)
                }
            }
            if (sigMgr.hasSession(normTarget)) {
                val sigResult = sigMgr.encrypt(normTarget, plainBytes)
                if (sigResult.isSuccess) {
                    val env: SignalCipherEnvelope = sigResult.getOrThrow()
                    // Metadata-minimized outer frame: NO envelopeType, NO fromName, NO fromPk in plaintext!
                    return JSONObject().apply {
                        put("v", 3)
                        put("to", normTarget)
                        put("from", profile.keyId)
                        put("scheme", "SIGNAL_PQXDH")
                        put("sigMt", env.messageType)
                        put("sigId", env.senderIdentityKeyBase64)
                        put("ct", env.bodyBase64)
                    }.toString()
                }
            }
        }

        // 2) Authenticated ECDH + AES-256-GCM bootstrap (exchanges Signal bundle inside ciphertext)
        if (peerPublicKeyBase64.isBlank() || profile.privateKeyBase64.isBlank()) return null
        return runCatching {
            val sharedKey = CryptoEngine.deriveSharedAesKey(profile.privateKeyBase64, peerPublicKeyBase64)
            val encrypted = CryptoEngine.encryptWithKey(sharedKey, plainBytes)
            JSONObject().apply {
                put("v", 3)
                put("to", normTarget)
                put("from", profile.keyId)
                put("scheme", "ECDH_V3")
                put("ct", encrypted.ciphertextBase64)
                put("iv", encrypted.ivBase64)
            }.toString()
        }.getOrNull()
    }

    private suspend fun dispatchEnvelope(envelope: String, lanHost: String?, lanPort: Int): Boolean =
        withContext(Dispatchers.IO) {
            val profile = activeProfile ?: return@withContext false
            var sent = false
            if (!profile.torProxyEnabled &&
                !lanHost.isNullOrBlank() &&
                lanPort in 1..65535 &&
                TorNetworkGuard.isPrivateLanAddress(lanHost)
            ) {
                sent = sendOverLanPool(lanHost, lanPort, envelope)
            }
            if (!sent) {
                val pOut = privateClientOut
                if (pOut != null && _privateClientState.value == RelayConnectionState.CONNECTED) {
                    sent = runCatching {
                        sendPrivateClientFrame(pOut, envelope)
                        MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "PRIVATE_TCP", "relay", envelope.length, "E2EE")
                        true
                    }.getOrElse {
                        runCatching { privateClientSocket?.close() }
                        false
                    }
                }
                if (!sent) {
                    val ws = webSocket
                    if (ws != null && _relayState.value == RelayConnectionState.CONNECTED) {
                        sent = ws.send(envelope)
                        if (sent) {
                            MemoryTrafficLedger.record(
                                TrafficDirection.OUTBOUND,
                                if (profile.torProxyEnabled) "WSS/TOR" else "WSS",
                                "relay",
                                envelope.length,
                                "E2EE"
                            )
                        }
                    }
                }
            }
            sent
        }

    private fun sendOverLanPool(lanHost: String, lanPort: Int, envelope: String): Boolean {
        val epKey = "$lanHost:$lanPort"
        val now = System.currentTimeMillis()
        val cooldownUntil = failedLanUntilMs[epKey] ?: 0L
        if (now < cooldownUntil) return false

        val existing = lanConnectionPool[epKey]
        if (existing != null && !existing.socket.isClosed && existing.socket.isConnected) {
            val ok = runCatching {
                synchronized(existing.output) {
                    writeRawFrame(existing.output, envelope)
                }
                MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "LAN_TCP", epKey, envelope.length, "E2EE")
                true
            }.getOrDefault(false)
            if (ok) return true
            lanConnectionPool.remove(epKey, existing)
            runCatching { existing.socket.close() }
        }

        return runCatching {
            val socket = Socket().apply {
                tcpNoDelay = true
                soTimeout = 0
                connect(InetSocketAddress(lanHost, lanPort), 1200)
            }
            val out = DataOutputStream(socket.getOutputStream())
            val conn = PersistentLanConnection(epKey, socket, out)
            lanConnectionPool[epKey] = conn
            synchronized(out) { writeRawFrame(out, envelope) }
            failedLanUntilMs.remove(epKey)
            MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "LAN_TCP", epKey, envelope.length, "E2EE")
            true
        }.getOrElse {
            failedLanUntilMs[epKey] = now + 8_000L
            false
        }
    }

    private fun writeRawFrame(out: DataOutputStream, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private suspend fun handleIncomingSocket(socket: Socket) {
        val remoteIp = socket.inetAddress?.hostAddress
        runCatching {
            socket.use { s ->
                s.tcpNoDelay = true
                s.soTimeout = 120_000
                val input = DataInputStream(s.getInputStream())
                while (!s.isClosed) {
                    val len = input.readInt()
                    if (len <= 0 || len > 6_000_000) break
                    val buf = ByteArray(len)
                    input.readFully(buf)
                    MemoryTrafficLedger.record(TrafficDirection.INBOUND, "LAN_TCP", remoteIp ?: "lan", len, "E2EE")
                    processRawEnvelope(String(buf, Charsets.UTF_8), remoteHost = remoteIp)
                }
            }
        }
    }

    private suspend fun processRawEnvelope(raw: String, remoteHost: String?) {
        val profile = activeProfile ?: return
        runCatching {
            val env = JSONObject(raw)
            val scheme = env.optString("scheme", "")
            val legacyEnvType = env.optString("envelopeType", "")

            if (legacyEnvType == "KEY_HELLO") {
                handleKeyHello(env, remoteHost)
                return
            }
            if (legacyEnvType == "ACK") {
                val msgId = env.optString("msgId")
                if (msgId.isNotBlank()) {
                    listener.onIncomingAck(msgId, env.optString("status", "DELIVERED"))
                }
                return
            }

            // V3 metadata-minimized encrypted envelopes
            if (scheme == "SIGNAL_PQXDH" || scheme == "ECDH_V3" || scheme == "CALL_MEDIA_AEAD") {
                val fromId = env.optString("from").trim().uppercase()
                val plainJson = when (scheme) {
                    "SIGNAL_PQXDH" -> {
                        val mgr = signalManager ?: return
                        val ct = env.getString("ct")
                        val sigMt = env.getInt("sigMt")
                        val sigId = env.getString("sigId")
                        when (val res = mgr.decrypt(fromId, SignalCipherEnvelope(sigMt, ct, sigId))) {
                            is SignalDecryptResult.Success -> String(res.plaintext, Charsets.UTF_8)
                            is SignalDecryptResult.IdentityChanged -> {
                                listener.onPeerSignalIdentityChanged(
                                    peerKeyId = res.peerKeyId,
                                    expectedIdentityKeyBase64 = res.expectedIdentityKeyBase64,
                                    receivedIdentityKeyBase64 = res.receivedIdentityKeyBase64
                                )
                                return
                            }
                            else -> return
                        }
                    }
                    "CALL_MEDIA_AEAD" -> {
                        val callKey = activeCallMediaKeys[fromId] ?: return
                        val bytes = CryptoEngine.decryptWithKey(callKey, env.getString("ct"), env.getString("iv"))
                        String(bytes, Charsets.UTF_8)
                    }
                    else -> {
                        val senderPk = peerPublicKeys[fromId].orEmpty()
                        if (senderPk.isBlank()) return
                        val sharedKey = CryptoEngine.deriveSharedAesKey(profile.privateKeyBase64, senderPk)
                        val bytes = CryptoEngine.decryptWithKey(sharedKey, env.getString("ct"), env.getString("iv"))
                        String(bytes, Charsets.UTF_8)
                    }
                }
                val inner = JSONObject(plainJson)
                val innerFrom = inner.optString("from", fromId).trim().uppercase()
                val innerPk = inner.optString("fromPk", peerPublicKeys[innerFrom].orEmpty())
                val innerName = inner.optString("fromName", innerFrom)
                if (innerPk.isNotBlank() && !CryptoEngine.verifyKeyIdBinding(innerFrom, innerPk)) return
                if (innerPk.isNotBlank()) peerPublicKeys[innerFrom] = innerPk
                extractAndStorePeerSignalBundle(innerFrom, inner)
                dispatchInnerDecryptedPayload(
                    envType = inner.optString("et"),
                    fromId = innerFrom,
                    fromName = innerName,
                    fromPk = innerPk,
                    remoteHost = remoteHost,
                    obj = inner
                )
                return
            }

            // Legacy v1/v2 fallback
            val fromId = env.optString("from").trim().uppercase()
            val fromName = env.optString("fromName", fromId)
            val fromPk = env.optString("fromPk")
            if (legacyEnvType in listOf("MESSAGE", "STATUS", "CALL")) {
                if (!CryptoEngine.verifyKeyIdBinding(fromId, fromPk)) return
                peerPublicKeys[fromId] = fromPk
                val plain = decryptLegacyEnvelope(profile, fromPk, env) ?: return
                val obj = JSONObject(plain)
                extractAndStorePeerSignalBundle(fromId, obj)
                dispatchInnerDecryptedPayload(legacyEnvType, fromId, fromName, fromPk, remoteHost, obj)
            }
        }
    }

    private suspend fun handleKeyHello(env: JSONObject, remoteHost: String?) {
        val fromId = env.optString("from").trim().uppercase()
        val fromName = env.optString("fromName", fromId)
        val fromPk = env.optString("fromPk")
        if (!CryptoEngine.verifyKeyIdBinding(fromId, fromPk)) return
        peerPublicKeys[fromId] = fromPk
        extractAndStorePeerSignalBundle(fromId, env)
        val replyPort = env.optInt("replyPort", 0)
        if (remoteHost != null && replyPort > 0) {
            failedLanUntilMs.remove("$remoteHost:$replyPort")
            val discovered = DiscoveredPeer(
                keyId = fromId,
                displayName = fromName,
                publicKeyBase64 = fromPk,
                host = remoteHost,
                port = replyPort,
                serviceName = "LAN-${fromId.takeLast(4)}"
            )
            _discoveredPeers.update { list ->
                (list.filterNot { it.keyId == fromId } + discovered)
                    .sortedByDescending { it.discoveredAt }
            }
        }
        listener.onIncomingKeyHello(
            senderKeyId = fromId,
            senderName = fromName,
            senderPubKeyBase64 = fromPk,
            senderHost = remoteHost,
            senderPort = replyPort
        )
    }

    private suspend fun dispatchInnerDecryptedPayload(
        envType: String,
        fromId: String,
        fromName: String,
        fromPk: String,
        remoteHost: String?,
        obj: JSONObject
    ) {
        when (envType) {
            "ACK" -> {
                val msgId = obj.optString("msgId")
                if (msgId.isNotBlank()) {
                    listener.onIncomingAck(msgId, obj.optString("status", "DELIVERED"))
                }
            }
            "EDIT" -> {
                val msgId = obj.optString("msgId")
                val newText = obj.optString("newText")
                val editedAt = obj.optLong("editedAt", System.currentTimeMillis())
                if (msgId.isNotBlank() && newText.isNotBlank()) {
                    listener.onIncomingMessageEdit(msgId, fromId, newText, editedAt)
                }
            }
            "MESSAGE" -> {
                val msgId = obj.getString("msgId")
                if (!seenEnvelopeIds.add(msgId)) return
                val type = runCatching { MessageType.valueOf(obj.optString("type", "TEXT")) }
                    .getOrDefault(MessageType.TEXT)
                val mediaBytes = obj.optString("mediaB64").takeIf { it.isNotEmpty() }
                    ?.let { Base64.decode(it, Base64.NO_WRAP) }
                val wf = obj.optString("wf").split(",").mapNotNull { it.toFloatOrNull() }
                val replyPort = obj.optInt("replyPort", 0)
                if (remoteHost != null && replyPort > 0) {
                    failedLanUntilMs.remove("$remoteHost:$replyPort")
                }
                listener.onIncomingEncryptedMessage(
                    messageId = msgId,
                    senderKeyId = fromId,
                    senderName = fromName,
                    senderPubKeyBase64 = fromPk,
                    senderHost = remoteHost,
                    senderPort = replyPort,
                    type = type,
                    plaintext = obj.optString("text"),
                    mediaBytes = mediaBytes,
                    mediaMimeType = obj.optString("mediaMime").takeIf { it.isNotEmpty() },
                    mediaFileName = obj.optString("mediaName").takeIf { it.isNotEmpty() },
                    mediaDurationMs = obj.optLong("mediaDur", 0L),
                    waveform = wf,
                    timestamp = obj.optLong("ts", System.currentTimeMillis())
                )
            }
            "STATUS" -> {
                val statusId = obj.getString("statusId")
                if (!seenEnvelopeIds.add("st_$statusId")) return
                val type = runCatching { StatusType.valueOf(obj.optString("type", "TEXT")) }
                    .getOrDefault(StatusType.TEXT)
                val mediaBytes = obj.optString("mediaB64").takeIf { it.isNotEmpty() }
                    ?.let { Base64.decode(it, Base64.NO_WRAP) }
                listener.onIncomingStatus(
                    statusId = statusId,
                    ownerKeyId = fromId,
                    ownerName = fromName,
                    type = type,
                    caption = obj.optString("caption"),
                    mediaBytes = mediaBytes,
                    backgroundColorHex = obj.optLong("bg", 0xFF008069L),
                    timestamp = obj.optLong("ts", System.currentTimeMillis())
                )
            }
            "CALL" -> {
                val payload = obj.optString("data").takeIf { it.isNotEmpty() }
                    ?.let { Base64.decode(it, Base64.NO_WRAP) }
                listener.onIncomingCallSignal(
                    signalType = obj.optString("sig"),
                    senderKeyId = fromId,
                    senderName = fromName,
                    senderPubKeyBase64 = fromPk,
                    isVideo = obj.optBoolean("video", false),
                    payloadBytes = payload
                )
            }
        }
    }

    private fun extractAndStorePeerSignalBundle(peerKeyId: String, obj: JSONObject) {
        val sb = obj.optJSONObject("sigBundle") ?: return
        val bundle = decodeSignalBundleJson(sb) ?: return
        registerPeerSignalBundle(peerKeyId, bundle)
    }

    private fun encodeSignalBundleJson(b: SignalPublicPreKeyBundle): JSONObject {
        return JSONObject().apply {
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
        }
    }

    private fun decodeSignalBundleJson(s: JSONObject): SignalPublicPreKeyBundle? {
        return runCatching {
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

    private fun decryptLegacyEnvelope(profile: UserProfile, senderPk: String, env: JSONObject): String? {
        if (senderPk.isBlank() || profile.privateKeyBase64.isBlank()) return null
        return runCatching {
            val key = CryptoEngine.deriveSharedAesKey(profile.privateKeyBase64, senderPk)
            val bytes = CryptoEngine.decryptWithKey(key, env.getString("ct"), env.getString("iv"))
            String(bytes, Charsets.UTF_8)
        }.getOrNull()
    }

    private fun generateEphemeralEcKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    private fun deriveSessionTransportKey(localKp: KeyPair, peerEphPubB64: String): SecretKey {
        val peerPub = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.decode(peerEphPubB64, Base64.NO_WRAP)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(localKp.private)
        ka.doPhase(peerPub, true)
        val raw = ka.generateSecret()
        val key = CryptoEngine.deriveEphemeralTransportKey(raw, "PrivChat-Relay-Session")
        CryptoEngine.wipeBytes(raw)
        return key
    }

    private fun findLocalIpv4Address(): String? = PrivateRelayServer.findLocalIpv4()

    companion object {
        const val SERVICE_TYPE = "_privchat._tcp."
    }
}
