package com.example.network

import android.util.Base64
import com.example.crypto.CryptoEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.KeyAgreement
import javax.crypto.SecretKey

data class ConnectedClientInfo(
    val keyId: String,
    val displayName: String,
    val remoteAddress: String,
    val connectedAt: Long,
    val transportEncrypted: Boolean
)

data class PendingPeerApproval(
    val keyId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val remoteAddress: String,
    val requestedAt: Long
)

data class PrivateServerStatus(
    val isRunning: Boolean = false,
    val serverName: String = "PrivChat Server",
    val host: String = "",
    val allInterfaces: List<String> = emptyList(),
    val isBehindCgnat: Boolean = false,
    val port: Int = 0,
    val accessToken: String = "",
    val maxClients: Int = 16,
    val maxQueueBytes: Long = 16L * 1024L * 1024L,
    val requirePeerApproval: Boolean = false,
    val reverseTunnelUrl: String = "",
    val reverseTunnelConnected: Boolean = false,
    val connectedPeersCount: Int = 0,
    val connectedClients: List<ConnectedClientInfo> = emptyList(),
    val pendingApprovals: List<PendingPeerApproval> = emptyList(),
    val queuedEnvelopesCount: Int = 0,
    val queuedBytesTotal: Long = 0L,
    val bytesTransferredTotal: Long = 0L,
    val forwardedPacketsCount: Long = 0L,
    val rejectedPacketsCount: Long = 0L
)

private data class QueuedEnvelope(
    val rawJson: String,
    val byteSize: Int,
    val enqueuedAt: Long = System.currentTimeMillis()
)

private data class ConnectedClientSession(
    val keyId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val remoteAddress: String,
    val output: DataOutputStream,
    val socket: Socket,
    val supportsPeers: Boolean,
    val transportKey: SecretKey? = null,
    val connectedAt: Long = System.currentTimeMillis()
)

private data class PendingSocketWaiter(
    val info: PendingPeerApproval,
    val lock: Object,
    @Volatile var decision: Boolean? = null
)

/**
 * Built-in Zero-Knowledge Private Relay Server.
 * Runs directly on the user's Android device with zero external/Google servers.
 * - Requires HMAC-verified access token + optional owner peer approval for unknown devices.
 * - Upgrades client channels with Ephemeral ECDH + AES-256-GCM transport encryption.
 * - Enforces max client limit, RAM queue cap, rate limits, and Key-ID verification.
 * - Supports optional WSS Reverse Tunnel bridge when carrier CGNAT blocks inbound mobile ports.
 */
class PrivateRelayServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var tunnelWebSocket: WebSocket? = null
    private val activeClients = ConcurrentHashMap<String, ConnectedClientSession>()
    private val approvedKeyIds = ConcurrentHashMap.newKeySet<String>()
    private val rejectedKeyIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingApprovals = ConcurrentHashMap<String, PendingSocketWaiter>()
    private val offlineQueues = ConcurrentHashMap<String, ConcurrentLinkedQueue<QueuedEnvelope>>()
    private val rateWindows = ConcurrentHashMap<String, Pair<Long, Int>>()
    private val forwardedCount = AtomicLong(0L)
    private val rejectedCount = AtomicLong(0L)
    private val totalBytesTransferred = AtomicLong(0L)
    private val totalQueuedBytes = AtomicLong(0L)

    private val _status = MutableStateFlow(PrivateServerStatus())
    val status: StateFlow<PrivateServerStatus> = _status.asStateFlow()

    @Volatile
    private var currentToken: String = ""

    @Volatile
    private var serverName: String = "PrivChat Server"

    @Volatile
    private var maxClients: Int = 16

    @Volatile
    private var maxQueueBytes: Long = 16L * 1024L * 1024L

    @Volatile
    private var requireApproval: Boolean = false

    @Volatile
    private var reverseTunnelUrl: String = ""

    @Volatile
    private var reverseTunnelConnected: Boolean = false

    fun configure(
        serverName: String = this.serverName,
        maxClients: Int = this.maxClients,
        maxQueueMb: Int = 16,
        requirePeerApproval: Boolean = this.requireApproval,
        reverseTunnelUrl: String = this.reverseTunnelUrl
    ) {
        this.serverName = serverName.trim().ifBlank { "PrivChat Server" }
        this.maxClients = maxClients.coerceIn(1, 64)
        this.maxQueueBytes = maxQueueMb.coerceIn(2, 64).toLong() * 1024L * 1024L
        this.requireApproval = requirePeerApproval
        val trimmedTunnel = reverseTunnelUrl.trim()
        if (this.reverseTunnelUrl != trimmedTunnel) {
            this.reverseTunnelUrl = trimmedTunnel
            if (_status.value.isRunning) {
                startReverseTunnelIfConfigured()
            }
        }
        refreshMetrics()
    }

    fun preApprovePeer(keyId: String) {
        val norm = keyId.trim().uppercase()
        if (norm.isNotBlank()) {
            rejectedKeyIds.remove(norm)
            approvedKeyIds.add(norm)
        }
    }

    fun approvePendingPeer(keyId: String) {
        val norm = keyId.trim().uppercase()
        rejectedKeyIds.remove(norm)
        approvedKeyIds.add(norm)
        pendingApprovals.remove(norm)?.let { waiter ->
            waiter.decision = true
            synchronized(waiter.lock) { waiter.lock.notifyAll() }
        }
        refreshMetrics()
    }

    fun rejectPendingPeer(keyId: String) {
        val norm = keyId.trim().uppercase()
        approvedKeyIds.remove(norm)
        rejectedKeyIds.add(norm)
        pendingApprovals.remove(norm)?.let { waiter ->
            waiter.decision = false
            synchronized(waiter.lock) { waiter.lock.notifyAll() }
        }
        activeClients.remove(norm)?.let { ses ->
            runCatching { ses.socket.close() }
            broadcastPeerListUpdate()
        }
        refreshMetrics()
    }

    fun kickClient(keyId: String) {
        val norm = keyId.trim().uppercase()
        approvedKeyIds.remove(norm)
        activeClients.remove(norm)?.let { ses ->
            runCatching { ses.socket.close() }
            broadcastPeerListUpdate()
        }
        refreshMetrics()
    }

    fun refreshNetworkState() {
        if (_status.value.isRunning) {
            refreshMetrics()
        }
    }

    fun start(accessToken: String, preferredPort: Int = DEFAULT_PORT): Boolean {
        val resolvedToken = accessToken.ifBlank { currentToken.ifBlank { CryptoEngine.generateRandomToken(8) } }
        if (_status.value.isRunning && currentToken == resolvedToken) {
            refreshMetrics()
            return true
        }
        stop()
        currentToken = resolvedToken
        return runCatching {
            val ss = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(preferredPort))
                }
            }.getOrElse {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0))
                }
            }
            serverSocket = ss
            val allIps = findAllLocalIpv4()
            val host = findLocalIpv4().orEmpty()
            val behindCgnat = allIps.any { TorNetworkGuard.isCarrierGradeNatAddress(it) } ||
                (host.isNotBlank() && !TorNetworkGuard.isPrivateLanAddress(host) && allIps.none { TorNetworkGuard.isPrivateLanAddress(it) })
            _status.value = PrivateServerStatus(
                isRunning = true,
                serverName = serverName,
                host = host,
                allInterfaces = allIps,
                isBehindCgnat = behindCgnat,
                port = ss.localPort,
                accessToken = currentToken,
                maxClients = maxClients,
                maxQueueBytes = maxQueueBytes,
                requirePeerApproval = requireApproval,
                reverseTunnelUrl = reverseTunnelUrl
            )
            startReverseTunnelIfConfigured()
            scope.launch {
                while (isActive && !ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    scope.launch { handleClientConnection(client) }
                }
            }
            true
        }.getOrElse {
            stop()
            false
        }
    }

    fun stop() {
        runCatching { tunnelWebSocket?.close(1000, "Server stopped") }
        tunnelWebSocket = null
        reverseTunnelConnected = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        pendingApprovals.values.forEach {
            it.decision = false
            synchronized(it.lock) { it.lock.notifyAll() }
        }
        pendingApprovals.clear()
        activeClients.values.forEach { runCatching { it.socket.close() } }
        activeClients.clear()
        offlineQueues.clear()
        rateWindows.clear()
        totalQueuedBytes.set(0L)
        _status.value = PrivateServerStatus(
            isRunning = false,
            serverName = serverName,
            accessToken = currentToken,
            maxClients = maxClients,
            maxQueueBytes = maxQueueBytes,
            requirePeerApproval = requireApproval,
            reverseTunnelUrl = reverseTunnelUrl
        )
    }

    private fun startReverseTunnelIfConfigured() {
        runCatching { tunnelWebSocket?.close(1000, "Tunnel reconfigured") }
        tunnelWebSocket = null
        reverseTunnelConnected = false
        val url = reverseTunnelUrl
        if (url.isBlank()) {
            refreshMetrics()
            return
        }
        val validation = TorNetworkGuard.validateRelayUrl(url, torProxyEnabled = url.contains(".onion"), torKillSwitchEnabled = false)
        if (validation !is RelayUrlValidationResult.Valid) {
            refreshMetrics()
            return
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder().url(validation.normalizedUrl).build()
        tunnelWebSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reverseTunnelConnected = true
                val reg = JSONObject()
                    .put("cmd", "TUNNEL_HOST")
                    .put("serverName", serverName)
                    .put("tokenHash", CryptoEngine.sha256Hex(currentToken))
                    .toString()
                webSocket.send(reg)
                refreshMetrics()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    val target = obj.optString("to").trim().uppercase()
                    if (KEY_ID_REGEX.matches(target)) {
                        routeEnvelope(target, text)
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                reverseTunnelConnected = false
                refreshMetrics()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                reverseTunnelConnected = false
                refreshMetrics()
            }
        })
    }

    fun buildInviteCode(): String {
        val st = _status.value
        val host = st.host.ifBlank { findLocalIpv4().orEmpty() }
        if (!st.isRunning || (host.isBlank() && st.reverseTunnelUrl.isBlank()) || st.port <= 0) return ""
        val obj = JSONObject().apply {
            put("v", 3)
            put("n", serverName)
            put("h", host)
            put("p", st.port)
            put("t", st.accessToken)
            if (st.reverseTunnelUrl.isNotBlank()) put("rt", st.reverseTunnelUrl)
        }
        return "privchat-srv://" + Base64.encodeToString(
            obj.toString().toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP
        )
    }

    private fun handleClientConnection(socket: Socket) {
        var registeredKeyId: String? = null
        var registeredSession: ConnectedClientSession? = null
        val remoteIp = socket.inetAddress?.hostAddress ?: "unknown"
        runCatching {
            socket.use { s ->
                s.soTimeout = 120_000
                s.tcpNoDelay = true
                val input = DataInputStream(s.getInputStream())
                val output = DataOutputStream(s.getOutputStream())

                val firstLen = input.readInt()
                if (firstLen <= 0 || firstLen > MAX_CONTROL_BYTES) {
                    rejectedCount.incrementAndGet()
                    refreshMetrics()
                    return
                }
                val firstBuf = ByteArray(firstLen)
                input.readFully(firstBuf)
                val authObj = JSONObject(String(firstBuf, Charsets.UTF_8))
                val keyId = authObj.optString("keyId").trim().uppercase()
                val proof = authObj.optString("tokenProof")
                val expectedProof = CryptoEngine.hmacSha256Hex(currentToken, keyId)

                if (authObj.optString("cmd") != "SRV_AUTH" ||
                    !KEY_ID_REGEX.matches(keyId) ||
                    !CryptoEngine.constantTimeEquals(proof, expectedProof)
                ) {
                    rejectedCount.incrementAndGet()
                    writeRawFrame(output, JSONObject().put("cmd", "SRV_DENY").put("reason", "AUTH_FAILED").toString())
                    refreshMetrics()
                    return
                }

                if (rejectedKeyIds.contains(keyId)) {
                    rejectedCount.incrementAndGet()
                    writeRawFrame(output, JSONObject().put("cmd", "SRV_DENY").put("reason", "BLOCKED_BY_HOST").toString())
                    refreshMetrics()
                    return
                }

                if (activeClients.size >= maxClients && !activeClients.containsKey(keyId)) {
                    rejectedCount.incrementAndGet()
                    writeRawFrame(output, JSONObject().put("cmd", "SRV_DENY").put("reason", "SERVER_FULL").toString())
                    refreshMetrics()
                    return
                }

                val peerName = authObj.optString("name", "").trim().take(48)
                val rawPk = authObj.optString("pk", "").trim()
                val verifiedPk = if (rawPk.isNotBlank() && CryptoEngine.verifyKeyIdBinding(keyId, rawPk)) rawPk else ""
                val supportsPeers = authObj.optBoolean("supportsPeers", false)
                val isLocalLoopback = remoteIp == "127.0.0.1" || remoteIp == "::1"

                if (requireApproval && !isLocalLoopback && !approvedKeyIds.contains(keyId)) {
                    val waiter = PendingSocketWaiter(
                        info = PendingPeerApproval(
                            keyId = keyId,
                            displayName = peerName.ifBlank { keyId },
                            publicKeyBase64 = verifiedPk,
                            remoteAddress = remoteIp,
                            requestedAt = System.currentTimeMillis()
                        ),
                        lock = Object()
                    )
                    pendingApprovals[keyId] = waiter
                    refreshMetrics()
                    synchronized(waiter.lock) {
                        val deadline = System.currentTimeMillis() + 60_000L
                        while (waiter.decision == null && System.currentTimeMillis() < deadline && !s.isClosed) {
                            val remain = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                            waiter.lock.wait(remain)
                        }
                    }
                    pendingApprovals.remove(keyId, waiter)
                    if (waiter.decision != true) {
                        rejectedCount.incrementAndGet()
                        writeRawFrame(output, JSONObject().put("cmd", "SRV_DENY").put("reason", "APPROVAL_REQUIRED").toString())
                        refreshMetrics()
                        return
                    }
                }

                // Negotiate Ephemeral ECDH + AES-256-GCM transport session when client sends ephPk
                val clientEphPkB64 = authObj.optString("ephPk", "").trim()
                var serverEphPkB64 = ""
                var transportKey: SecretKey? = null
                if (clientEphPkB64.isNotBlank()) {
                    runCatching {
                        val kpg = KeyPairGenerator.getInstance("EC").apply {
                            initialize(ECGenParameterSpec("secp256r1"))
                        }
                        val kp = kpg.generateKeyPair()
                        serverEphPkB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
                        val peerEph = KeyFactory.getInstance("EC")
                            .generatePublic(X509EncodedKeySpec(Base64.decode(clientEphPkB64, Base64.NO_WRAP)))
                        val ka = KeyAgreement.getInstance("ECDH").apply {
                            init(kp.private)
                            doPhase(peerEph, true)
                        }
                        val secret = ka.generateSecret()
                        transportKey = CryptoEngine.deriveEphemeralTransportKey(secret, "PrivChat-Relay-Session")
                        CryptoEngine.wipeBytes(secret)
                    }
                }

                val session = ConnectedClientSession(
                    keyId = keyId,
                    displayName = peerName.ifBlank { keyId },
                    publicKeyBase64 = verifiedPk,
                    remoteAddress = remoteIp,
                    output = output,
                    socket = s,
                    supportsPeers = supportsPeers,
                    transportKey = transportKey
                )
                registeredKeyId = keyId
                registeredSession = session
                activeClients[keyId] = session

                val okJson = JSONObject()
                    .put("cmd", "SRV_OK")
                    .put("serverName", serverName)
                    .put("peers", activeClients.size)
                    .put("peerList", buildPeerListArray())
                    .apply {
                        if (serverEphPkB64.isNotBlank() && transportKey != null) {
                            put("ephPk", serverEphPkB64)
                        }
                    }
                synchronized(output) {
                    writeRawFrame(output, okJson.toString())
                }
                flushOfflineQueue(session)
                broadcastPeerListUpdate()
                refreshMetrics()

                while (!s.isClosed) {
                    val len = input.readInt()
                    if (len <= 0 || len > MAX_ENVELOPE_BYTES) {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        break
                    }
                    totalBytesTransferred.addAndGet(len.toLong())
                    if (!allowRate(keyId)) {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        continue
                    }
                    val buf = ByteArray(len)
                    input.readFully(buf)
                    val raw = unwrapClientFrame(buf, transportKey) ?: run {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        continue
                    }
                    val env = JSONObject(raw)
                    val cmd = env.optString("cmd")
                    if (cmd == "PING") {
                        sendSessionFrame(session, """{"cmd":"PONG"}""")
                        continue
                    }
                    val target = env.optString("to").trim().uppercase()
                    val from = env.optString("from").trim().uppercase()
                    if (!KEY_ID_REGEX.matches(target) || (from.isNotEmpty() && from != keyId)) {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        continue
                    }
                    routeEnvelope(target, raw)
                }
            }
        }
        val sesRef = registeredSession
        if (registeredKeyId != null && sesRef != null) {
            if (activeClients.remove(registeredKeyId, sesRef)) {
                broadcastPeerListUpdate()
            }
        }
        refreshMetrics()
    }

    private fun unwrapClientFrame(bytes: ByteArray, transportKey: SecretKey?): String? {
        if (transportKey != null) {
            val plain = CryptoEngine.decryptBytesWithKey(transportKey, bytes) ?: return null
            return String(plain, Charsets.UTF_8)
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun sendSessionFrame(session: ConnectedClientSession, json: String) {
        val plainBytes = json.toByteArray(Charsets.UTF_8)
        val outBytes = if (session.transportKey != null) {
            CryptoEngine.encryptBytesWithKey(session.transportKey, plainBytes)
        } else {
            plainBytes
        }
        totalBytesTransferred.addAndGet(outBytes.size.toLong())
        synchronized(session.output) {
            session.output.writeInt(outBytes.size)
            session.output.write(outBytes)
            session.output.flush()
        }
    }

    private fun buildPeerListArray(): JSONArray {
        val arr = JSONArray()
        activeClients.values.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("keyId", c.keyId)
                    put("name", c.displayName)
                    if (c.publicKeyBase64.isNotBlank()) put("pk", c.publicKeyBase64)
                }
            )
        }
        return arr
    }

    private fun broadcastPeerListUpdate() {
        val payload = JSONObject()
            .put("cmd", "SRV_PEERS")
            .put("peers", buildPeerListArray())
            .toString()
        activeClients.values.forEach { client ->
            if (client.supportsPeers) {
                runCatching { sendSessionFrame(client, payload) }
            }
        }
    }

    private fun routeEnvelope(targetKeyId: String, rawJson: String) {
        val onlineClient = activeClients[targetKeyId]
        val delivered = if (onlineClient != null) {
            runCatching {
                sendSessionFrame(onlineClient, rawJson)
                true
            }.getOrElse {
                activeClients.remove(targetKeyId, onlineClient)
                false
            }
        } else false

        if (!delivered) {
            val tunnel = tunnelWebSocket
            val tunneled = if (tunnel != null && reverseTunnelConnected) {
                tunnel.send(rawJson)
            } else false
            if (tunneled) {
                forwardedCount.incrementAndGet()
            } else {
                enqueueOffline(targetKeyId, rawJson)
            }
        } else {
            forwardedCount.incrementAndGet()
        }
        refreshMetrics()
    }

    private fun enqueueOffline(targetKeyId: String, rawJson: String) {
        val byteLen = rawJson.toByteArray(Charsets.UTF_8).size
        val queue = offlineQueues.computeIfAbsent(targetKeyId) { ConcurrentLinkedQueue() }
        purgeExpiredFromQueue(queue)
        // Enforce global RAM cap so low-RAM phones never OOM
        while (totalQueuedBytes.get() + byteLen > maxQueueBytes) {
            val evicted = evictOldestQueuedEnvelope() ?: break
            totalQueuedBytes.addAndGet(-evicted.byteSize.toLong())
        }
        if (queue.size >= MAX_QUEUE_PER_PEER) {
            queue.poll()?.let { totalQueuedBytes.addAndGet(-it.byteSize.toLong()) }
        }
        queue.add(QueuedEnvelope(rawJson, byteLen))
        totalQueuedBytes.addAndGet(byteLen.toLong())
    }

    private fun evictOldestQueuedEnvelope(): QueuedEnvelope? {
        var oldestQueue: ConcurrentLinkedQueue<QueuedEnvelope>? = null
        var oldestTime = Long.MAX_VALUE
        for (q in offlineQueues.values) {
            val head = q.peek() ?: continue
            if (head.enqueuedAt < oldestTime) {
                oldestTime = head.enqueuedAt
                oldestQueue = q
            }
        }
        return oldestQueue?.poll()
    }

    private fun flushOfflineQueue(session: ConnectedClientSession) {
        val queue = offlineQueues[session.keyId] ?: return
        purgeExpiredFromQueue(queue)
        while (true) {
            val item = queue.poll() ?: break
            totalQueuedBytes.addAndGet(-item.byteSize.toLong())
            val ok = runCatching {
                sendSessionFrame(session, item.rawJson)
                true
            }.getOrDefault(false)
            if (ok) {
                forwardedCount.incrementAndGet()
            } else {
                queue.add(item)
                totalQueuedBytes.addAndGet(item.byteSize.toLong())
                break
            }
        }
        if (queue.isEmpty()) offlineQueues.remove(session.keyId)
    }

    private fun purgeExpiredFromQueue(queue: ConcurrentLinkedQueue<QueuedEnvelope>) {
        val cutoff = System.currentTimeMillis() - QUEUE_TTL_MS
        while (true) {
            val head = queue.peek() ?: break
            if (head.enqueuedAt < cutoff) {
                val polled = queue.poll() ?: break
                totalQueuedBytes.addAndGet(-polled.byteSize.toLong())
            } else break
        }
    }

    private fun allowRate(rateKey: String): Boolean {
        val now = System.currentTimeMillis()
        if (rateWindows.size > 512) {
            val cutoff = now - 10_000L
            rateWindows.entries.removeIf { it.value.first < cutoff }
        }
        val current = rateWindows[rateKey]
        if (current == null || now - current.first > 10_000L) {
            rateWindows[rateKey] = now to 1
            return true
        }
        if (current.second >= MAX_PACKETS_PER_10S) return false
        rateWindows[rateKey] = current.first to (current.second + 1)
        return true
    }

    private fun writeRawFrame(out: DataOutputStream, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        totalBytesTransferred.addAndGet(bytes.size.toLong())
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private fun refreshMetrics() {
        val queued = offlineQueues.values.sumOf { it.size }
        val allIps = findAllLocalIpv4()
        val freshHost = findLocalIpv4().orEmpty()
        val behindCgnat = allIps.any { TorNetworkGuard.isCarrierGradeNatAddress(it) } ||
            (freshHost.isNotBlank() && !TorNetworkGuard.isPrivateLanAddress(freshHost) && allIps.none { TorNetworkGuard.isPrivateLanAddress(it) })
        _status.value = _status.value.copy(
            serverName = serverName,
            host = freshHost.ifBlank { _status.value.host },
            allInterfaces = allIps,
            isBehindCgnat = behindCgnat,
            maxClients = maxClients,
            maxQueueBytes = maxQueueBytes,
            requirePeerApproval = requireApproval,
            reverseTunnelUrl = reverseTunnelUrl,
            reverseTunnelConnected = reverseTunnelConnected,
            connectedPeersCount = activeClients.size,
            connectedClients = activeClients.values.map {
                ConnectedClientInfo(
                    keyId = it.keyId,
                    displayName = it.displayName,
                    remoteAddress = it.remoteAddress,
                    connectedAt = it.connectedAt,
                    transportEncrypted = it.transportKey != null
                )
            }.sortedBy { it.connectedAt },
            pendingApprovals = pendingApprovals.values.map { it.info }.sortedBy { it.requestedAt },
            queuedEnvelopesCount = queued,
            queuedBytesTotal = totalQueuedBytes.get().coerceAtLeast(0L),
            bytesTransferredTotal = totalBytesTransferred.get(),
            forwardedPacketsCount = forwardedCount.get(),
            rejectedPacketsCount = rejectedCount.get()
        )
    }

    companion object {
        const val DEFAULT_PORT = 47222
        private const val MAX_CONTROL_BYTES = 16_384
        private const val MAX_ENVELOPE_BYTES = 6_000_000
        private const val MAX_QUEUE_PER_PEER = 128
        private const val MAX_PACKETS_PER_10S = 3000
        private const val QUEUE_TTL_MS = 86_400_000L
        private val KEY_ID_REGEX = Regex("^PV-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}$")

        fun findAllLocalIpv4(): List<String> {
            return runCatching {
                val list = mutableListOf<Pair<Int, String>>()
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching emptyList()
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val name = nif.name.lowercase()
                    val ifScore = when {
                        name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan") -> 100
                        name.startsWith("eth") -> 80
                        name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") -> 10
                        else -> 40
                    }
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress ?: continue
                            val lanBonus = if (TorNetworkGuard.isPrivateLanAddress(ip)) 50 else 0
                            list += (ifScore + lanBonus) to ip
                        }
                    }
                }
                list.sortedByDescending { it.first }.map { it.second }.distinct()
            }.getOrDefault(emptyList())
        }

        fun findLocalIpv4(): String? = findAllLocalIpv4().firstOrNull()

        data class ServerInvite(
            val host: String,
            val port: Int,
            val token: String,
            val name: String = "",
            val reverseTunnelUrl: String = ""
        )

        fun parseInviteCode(raw: String): ServerInvite? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("privchat-srv://")) return null
            return runCatching {
                val b64 = trimmed.removePrefix("privchat-srv://")
                val json = JSONObject(String(Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8))
                val host = json.optString("h").trim()
                val port = json.optInt("p")
                val token = json.optString("t").trim()
                val name = json.optString("n").trim()
                val rt = json.optString("rt").trim()
                if ((host.isEmpty() && rt.isEmpty()) || port !in 1..65535 || token.isEmpty()) null
                else ServerInvite(host, port, token, name, rt)
            }.getOrNull()
        }
    }
}
