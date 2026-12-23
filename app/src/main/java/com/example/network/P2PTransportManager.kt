package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Base64
import com.example.crypto.CryptoEngine
import com.example.data.AppOperatingMode
import com.example.data.DiscoveredPeer
import com.example.data.MessageType
import com.example.data.StatusType
import com.example.data.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.LinkedHashMap

enum class RelayConnectionState {
    DISCONNECTED, CONNECTING, CONNECTED, BLOCKED_BY_KILL_SWITCH, ERROR
}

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
}

class P2PTransportManager(
    private val context: Context,
    private val listener: TransportEventListener
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val seenEnvelopeIds: MutableSet<String> = Collections.newSetFromMap(
        object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 512
        }
    )

    private var serverSocket: ServerSocket? = null
    private var localPort: Int = 0
    private var activeProfile: UserProfile? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var webSocket: WebSocket? = null
    private var currentRelayConfigKey: String = ""

    private var privateClientSocket: Socket? = null
    private var privateClientOut: DataOutputStream? = null
    private var privateClientKey: String = ""

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = _discoveredPeers.asStateFlow()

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

    fun start(profile: UserProfile) {
        activeProfile = profile
        if (profile.operatingMode == AppOperatingMode.STANDARD_LAN && profile.lanDiscoveryEnabled) {
            startLanServerAndNsd(profile)
        } else {
            stopLanDiscovery()
        }

        val relay = profile.relayUrl.trim()
        if (relay.isBlank()) {
            disconnectRelay()
        } else {
            val validation = TorNetworkGuard.validateRelayUrl(
                rawUrl = relay,
                torProxyEnabled = profile.torProxyEnabled,
                torKillSwitchEnabled = profile.torKillSwitchEnabled
            )
            when (validation) {
                is RelayUrlValidationResult.Invalid -> {
                    disconnectRelay()
                    _relayState.value = RelayConnectionState.BLOCKED_BY_KILL_SWITCH
                    _relayError.value = validation.reason
                    MemoryTrafficLedger.record(
                        direction = TrafficDirection.BLOCKED,
                        protocol = "KILL_SWITCH",
                        destinationLabel = relay,
                        note = validation.reason
                    )
                }
                is RelayUrlValidationResult.Valid -> {
                    val cfgKey = "${validation.normalizedUrl}|${profile.torProxyEnabled}|${profile.torKillSwitchEnabled}|${profile.torProxyHost}:${profile.torProxyPort}|${profile.relayTlsPinSha256}"
                    if (cfgKey != currentRelayConfigKey || _relayState.value == RelayConnectionState.DISCONNECTED) {
                        connectRelay(validation, cfgKey, profile)
                    }
                }
            }
        }

        val targetHost = if (profile.hostPrivateServerEnabled) "127.0.0.1" else profile.clientServerHost.trim()
        val targetPort = if (profile.hostPrivateServerEnabled) PrivateRelayServer.DEFAULT_PORT else profile.clientServerPort
        val targetToken = if (profile.hostPrivateServerEnabled) profile.privateServerToken else profile.clientServerToken
        val desiredKey = "$targetHost:$targetPort:$targetToken"
        if (targetHost.isNotBlank() && targetPort in 1..65535 && targetToken.isNotBlank()) {
            if (!TorNetworkGuard.isPrivateLanAddress(targetHost) && profile.torKillSwitchEnabled && !profile.torProxyEnabled) {
                disconnectPrivateServerClient()
                _privateClientState.value = RelayConnectionState.BLOCKED_BY_KILL_SWITCH
                MemoryTrafficLedger.record(
                    direction = TrafficDirection.BLOCKED,
                    protocol = "PRIVATE_TCP",
                    destinationLabel = "$targetHost:$targetPort",
                    note = "Blocked by Tor Kill Switch"
                )
            } else if (desiredKey != privateClientKey || _privateClientState.value == RelayConnectionState.DISCONNECTED) {
                connectPrivateServerClient(targetHost, targetPort, targetToken, profile)
            }
        } else {
            disconnectPrivateServerClient()
        }
    }

    fun stopAll() {
        stopLanDiscovery()
        disconnectRelay()
        disconnectPrivateServerClient()
    }

    fun refreshLocalAddress() {
        val ip = findLocalIpv4Address()
        _localAddress.value = if (ip != null && localPort > 0) "$ip:$localPort" else ip.orEmpty()
    }

    private fun startLanServerAndNsd(profile: UserProfile) {
        if (serverSocket == null || serverSocket?.isClosed == true) {
            scope.launch {
                runCatching {
                    val ss = ServerSocket(0)
                    serverSocket = ss
                    localPort = ss.localPort
                    refreshLocalAddress()
                    registerNsdService(profile, localPort)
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
            registerNsdService(profile, localPort)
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

    private fun registerNsdService(profile: UserProfile, port: Int) {
        val mgr = nsdManager ?: return
        runCatching { registrationListener?.let { mgr.unregisterService(it) } }
        val info = NsdServiceInfo().apply {
            serviceName = "PrivChat-${profile.keyId.takeLast(4)}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("kid", profile.keyId)
            setAttribute("name", profile.displayName.take(24))
            if (profile.publicKeyBase64.length <= 200) {
                setAttribute("pk", profile.publicKeyBase64)
            }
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
                            val attrs = serviceInfo.attributes
                            val kid = attrs["kid"]?.let { String(it, Charsets.UTF_8) } ?: return
                            if (kid == myKeyId) return
                            val name = attrs["name"]?.let { String(it, Charsets.UTF_8) } ?: kid
                            val pk = attrs["pk"]?.let { String(it, Charsets.UTF_8) }.orEmpty()
                            if (pk.isNotBlank() && !CryptoEngine.verifyKeyIdBinding(kid, pk)) return
                            val host = serviceInfo.host?.hostAddress ?: return
                            if (!TorNetworkGuard.isPrivateLanAddress(host)) return
                            val peer = DiscoveredPeer(
                                keyId = kid,
                                displayName = name,
                                publicKeyBase64 = pk,
                                host = host,
                                port = serviceInfo.port,
                                serviceName = serviceInfo.serviceName
                            )
                            _discoveredPeers.update { list ->
                                (list.filterNot { it.keyId == kid } + peer)
                                    .sortedByDescending { it.discoveredAt }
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

    private fun connectPrivateServerClient(host: String, port: Int, token: String, profile: UserProfile) {
        disconnectPrivateServerClient()
        privateClientKey = "$host:$port:$token"
        _privateClientState.value = RelayConnectionState.CONNECTING
        var activeSocket: Socket? = null
        scope.launch {
            runCatching {
                val socket = if (profile.torProxyEnabled && !TorNetworkGuard.isPrivateLanAddress(host)) {
                    TorNetworkGuard.openSocks5RemoteDnsSocket(
                        proxyHost = profile.torProxyHost,
                        proxyPort = profile.torProxyPort,
                        targetHost = host,
                        targetPort = port
                    )
                } else {
                    Socket(host, port)
                }
                activeSocket = socket
                socket.soTimeout = 0
                privateClientSocket = socket
                val out = DataOutputStream(socket.getOutputStream())
                val input = DataInputStream(socket.getInputStream())
                privateClientOut = out

                val authFrame = JSONObject().apply {
                    put("cmd", "SRV_AUTH")
                    put("keyId", profile.keyId)
                    put("tokenProof", CryptoEngine.hmacSha256Hex(token, profile.keyId))
                }.toString()
                synchronized(out) { writeFrame(out, authFrame) }
                MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "PRIVATE_TCP", "$host:$port", authFrame.length, "SRV_AUTH")

                val respLen = input.readInt()
                if (respLen <= 0 || respLen > 8192) throw IllegalStateException("Bad auth response")
                val respBuf = ByteArray(respLen)
                input.readFully(respBuf)
                val resp = JSONObject(String(respBuf, Charsets.UTF_8))
                if (resp.optString("cmd") != "SRV_OK") {
                    _privateClientState.value = RelayConnectionState.ERROR
                    socket.close()
                    return@launch
                }
                _privateClientState.value = RelayConnectionState.CONNECTED

                launch {
                    while (isActive && !socket.isClosed) {
                        delay(30_000L)
                        runCatching {
                            synchronized(out) { writeFrame(out, """{"cmd":"PING"}""") }
                        }
                    }
                }

                while (isActive && !socket.isClosed) {
                    val len = input.readInt()
                    if (len <= 0 || len > 6_000_000) break
                    val buf = ByteArray(len)
                    input.readFully(buf)
                    val raw = String(buf, Charsets.UTF_8)
                    if (raw.contains(""""cmd":"PONG"""")) continue
                    MemoryTrafficLedger.record(TrafficDirection.INBOUND, "PRIVATE_TCP", "$host:$port", len, "envelope")
                    processRawEnvelope(raw, remoteHost = null)
                }
            }.onFailure {
                if (activeSocket == null || privateClientSocket === activeSocket) {
                    _privateClientState.value = RelayConnectionState.ERROR
                }
            }
            if (activeSocket != null && privateClientSocket === activeSocket &&
                _privateClientState.value == RelayConnectionState.CONNECTED
            ) {
                _privateClientState.value = RelayConnectionState.DISCONNECTED
            }
        }
    }

    private fun disconnectPrivateServerClient() {
        privateClientKey = ""
        runCatching { privateClientSocket?.close() }
        privateClientSocket = null
        privateClientOut = null
        _privateClientState.value = RelayConnectionState.DISCONNECTED
    }

    private fun connectRelay(valid: RelayUrlValidationResult.Valid, cfgKey: String, profile: UserProfile) {
        disconnectRelay()
        currentRelayConfigKey = cfgKey
        _relayState.value = RelayConnectionState.CONNECTING
        _relayError.value = null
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
                val reg = JSONObject().apply {
                    put("envelopeType", "REGISTER")
                    put("keyId", profile.keyId)
                    put("name", profile.displayName)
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
        val innerJson = JSONObject().apply {
            put("msgId", messageId)
            put("type", type.name)
            put("text", plaintext)
            put("ts", timestamp)
            if (localPort > 0) put("replyPort", localPort)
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
            envelopeType = "MESSAGE",
            targetKeyId = peerKeyId,
            peerPublicKeyBase64 = peerPublicKeyBase64,
            innerJson = innerJson
        ) ?: return false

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
            put("statusId", statusId)
            put("type", type.name)
            put("caption", caption)
            put("bg", backgroundColorHex)
            put("ts", timestamp)
            if (mediaBytes != null && mediaBytes.isNotEmpty() && mediaBytes.size <= 2_500_000) {
                put("mediaB64", Base64.encodeToString(mediaBytes, Base64.NO_WRAP))
            }
        }.toString()
        val envelope = wrapEncryptedEnvelope(profile, "STATUS", peerKeyId, peerPublicKeyBase64, innerJson) ?: return false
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
        val decision = TorNetworkGuard.evaluateCallPolicy(profile, lanHost)
        if (!decision.allowed) {
            MemoryTrafficLedger.record(
                TrafficDirection.BLOCKED,
                "CALL_POLICY",
                lanHost ?: peerKeyId,
                0,
                decision.reason
            )
            return false
        }
        val innerJson = JSONObject().apply {
            put("sig", signalType)
            put("video", isVideo)
            if (payloadBytes != null) {
                put("data", Base64.encodeToString(payloadBytes, Base64.NO_WRAP))
            }
        }.toString()
        val envelope = wrapEncryptedEnvelope(profile, "CALL", peerKeyId, peerPublicKeyBase64, innerJson) ?: return false
        return dispatchEnvelope(envelope, lanHost, lanPort)
    }

    suspend fun sendAck(
        peerKeyId: String,
        lanHost: String?,
        lanPort: Int,
        messageId: String,
        status: String
    ) {
        val profile = activeProfile ?: return
        val envelope = JSONObject().apply {
            put("envelopeType", "ACK")
            put("from", profile.keyId)
            put("to", peerKeyId)
            put("msgId", messageId)
            put("status", status)
        }.toString()
        dispatchEnvelope(envelope, lanHost, lanPort)
    }

    private fun wrapEncryptedEnvelope(
        profile: UserProfile,
        envelopeType: String,
        targetKeyId: String,
        peerPublicKeyBase64: String,
        innerJson: String
    ): String? {
        if (peerPublicKeyBase64.isBlank() || profile.privateKeyBase64.isBlank()) return null
        return runCatching {
            val sharedKey = CryptoEngine.deriveSharedAesKey(profile.privateKeyBase64, peerPublicKeyBase64)
            val encrypted = CryptoEngine.encryptWithKey(sharedKey, innerJson.toByteArray(Charsets.UTF_8))
            JSONObject().apply {
                put("envelopeType", envelopeType)
                put("from", profile.keyId)
                put("fromName", profile.displayName)
                put("fromPk", profile.publicKeyBase64)
                put("to", targetKeyId)
                put("ct", encrypted.ciphertextBase64)
                put("iv", encrypted.ivBase64)
            }.toString()
        }.getOrNull()
    }

    private fun dispatchEnvelope(envelope: String, lanHost: String?, lanPort: Int): Boolean {
        val profile = activeProfile ?: return false
        var sent = false
        if (profile.operatingMode == AppOperatingMode.STANDARD_LAN &&
            !lanHost.isNullOrBlank() && lanPort in 1..65535 &&
            TorNetworkGuard.isPrivateLanAddress(lanHost)
        ) {
            sent = runCatching {
                Socket(lanHost, lanPort).use { socket ->
                    socket.soTimeout = 4000
                    writeFrame(DataOutputStream(socket.getOutputStream()), envelope)
                }
                MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "LAN_TCP", "$lanHost:$lanPort", envelope.length, "E2EE")
                true
            }.getOrDefault(false)
        }
        if (!sent) {
            val pOut = privateClientOut
            if (pOut != null && _privateClientState.value == RelayConnectionState.CONNECTED) {
                sent = runCatching {
                    synchronized(pOut) { writeFrame(pOut, envelope) }
                    MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "PRIVATE_TCP", "relay", envelope.length, "E2EE")
                    true
                }.getOrDefault(false)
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
        return sent
    }

    private fun writeFrame(out: DataOutputStream, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private suspend fun handleIncomingSocket(socket: Socket) {
        val remoteIp = socket.inetAddress?.hostAddress
        runCatching {
            socket.use {
                it.soTimeout = 8000
                val input = DataInputStream(it.getInputStream())
                val len = input.readInt()
                if (len <= 0 || len > 6_000_000) return
                val buf = ByteArray(len)
                input.readFully(buf)
                MemoryTrafficLedger.record(TrafficDirection.INBOUND, "LAN_TCP", remoteIp ?: "lan", len, "E2EE")
                processRawEnvelope(String(buf, Charsets.UTF_8), remoteHost = remoteIp)
            }
        }
    }

    private suspend fun processRawEnvelope(raw: String, remoteHost: String?) {
        val profile = activeProfile ?: return
        runCatching {
            val env = JSONObject(raw)
            val envType = env.optString("envelopeType")
            val fromId = env.optString("from").trim().uppercase()
            val fromName = env.optString("fromName", fromId)
            val fromPk = env.optString("fromPk")

            when (envType) {
                "ACK" -> {
                    val msgId = env.optString("msgId")
                    if (msgId.isNotBlank()) {
                        listener.onIncomingAck(msgId, env.optString("status", "DELIVERED"))
                    }
                }
                "MESSAGE", "STATUS", "CALL" -> {
                    if (!CryptoEngine.verifyKeyIdBinding(fromId, fromPk)) return
                    val plain = decryptEnvelope(profile, fromPk, env) ?: return
                    val obj = JSONObject(plain)
                    when (envType) {
                        "MESSAGE" -> {
                            val msgId = obj.getString("msgId")
                            if (!seenEnvelopeIds.add(msgId)) return
                            val type = runCatching { MessageType.valueOf(obj.optString("type", "TEXT")) }
                                .getOrDefault(MessageType.TEXT)
                            val mediaBytes = obj.optString("mediaB64").takeIf { it.isNotEmpty() }
                                ?.let { Base64.decode(it, Base64.NO_WRAP) }
                            val wf = obj.optString("wf").split(",").mapNotNull { it.toFloatOrNull() }
                            val replyPort = obj.optInt("replyPort", 0)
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
            }
        }
    }

    private fun decryptEnvelope(profile: UserProfile, senderPk: String, env: JSONObject): String? {
        if (senderPk.isBlank() || profile.privateKeyBase64.isBlank()) return null
        return runCatching {
            val key = CryptoEngine.deriveSharedAesKey(profile.privateKeyBase64, senderPk)
            val bytes = CryptoEngine.decryptWithKey(key, env.getString("ct"), env.getString("iv"))
            String(bytes, Charsets.UTF_8)
        }.getOrNull()
    }

    private fun findLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return@runCatching addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    companion object {
        const val SERVICE_TYPE = "_privchat._tcp."
    }
}
