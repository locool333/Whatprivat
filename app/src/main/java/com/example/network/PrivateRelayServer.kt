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
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

data class PrivateServerStatus(
    val isRunning: Boolean = false,
    val host: String = "",
    val port: Int = 0,
    val accessToken: String = "",
    val connectedPeersCount: Int = 0,
    val queuedEnvelopesCount: Int = 0,
    val forwardedPacketsCount: Long = 0L,
    val rejectedPacketsCount: Long = 0L
)

private data class QueuedEnvelope(
    val rawJson: String,
    val enqueuedAt: Long = System.currentTimeMillis()
)

/**
 * Built-in Zero-Knowledge Private Relay Server.
 * Runs directly on the user's Android device with zero external/Google servers.
 * - Requires a shared HMAC-verified access token (blocks unauthorized strangers).
 * - Routes ONLY opaque end-to-end encrypted envelopes by target Key-ID.
 * - Never inspects or persists plaintext messages (in-memory store-and-forward queue with 24h TTL).
 * - Rate-limits packets and enforces strict payload size + Key-ID validation.
 */
class PrivateRelayServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private val activeClients = ConcurrentHashMap<String, DataOutputStream>()
    private val offlineQueues = ConcurrentHashMap<String, ConcurrentLinkedQueue<QueuedEnvelope>>()
    private val rateWindows = ConcurrentHashMap<String, Pair<Long, Int>>()
    private val forwardedCount = AtomicLong(0L)
    private val rejectedCount = AtomicLong(0L)

    private val _status = MutableStateFlow(PrivateServerStatus())
    val status: StateFlow<PrivateServerStatus> = _status.asStateFlow()

    @Volatile
    private var currentToken: String = ""

    fun start(accessToken: String, preferredPort: Int = DEFAULT_PORT): Boolean {
        if (_status.value.isRunning && currentToken == accessToken) return true
        stop()
        currentToken = accessToken.ifBlank { CryptoEngine.generateRandomToken(8) }
        return runCatching {
            val ss = runCatching { ServerSocket(preferredPort) }.getOrElse { ServerSocket(0) }
            serverSocket = ss
            val host = findLocalIpv4().orEmpty()
            _status.value = PrivateServerStatus(
                isRunning = true,
                host = host,
                port = ss.localPort,
                accessToken = currentToken
            )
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
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeClients.values.forEach { runCatching { it.close() } }
        activeClients.clear()
        offlineQueues.clear()
        rateWindows.clear()
        _status.value = PrivateServerStatus(isRunning = false, accessToken = currentToken)
    }

    fun buildInviteCode(): String {
        val st = _status.value
        if (!st.isRunning || st.host.isBlank() || st.port <= 0) return ""
        val obj = JSONObject().apply {
            put("v", 2)
            put("h", st.host)
            put("p", st.port)
            put("t", st.accessToken)
        }
        return "privchat-srv://" + Base64.encodeToString(
            obj.toString().toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP
        )
    }

    private fun handleClientConnection(socket: Socket) {
        var registeredKeyId: String? = null
        var registeredOutput: DataOutputStream? = null
        val remoteIp = socket.inetAddress?.hostAddress ?: "unknown"
        runCatching {
            socket.use { s ->
                s.soTimeout = 120_000
                val input = DataInputStream(s.getInputStream())
                val output = DataOutputStream(s.getOutputStream())
                registeredOutput = output

                // 1) Require authenticated HELLO frame with HMAC proof of access token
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
                    writeFrame(output, JSONObject().put("cmd", "SRV_DENY").toString())
                    refreshMetrics()
                    return
                }

                registeredKeyId = keyId
                activeClients[keyId] = output
                writeFrame(output, JSONObject().put("cmd", "SRV_OK").put("peers", activeClients.size).toString())
                flushOfflineQueue(keyId, output)
                refreshMetrics()

                // 2) Zero-knowledge packet relay loop
                while (!s.isClosed) {
                    val len = input.readInt()
                    if (len <= 0 || len > MAX_ENVELOPE_BYTES) {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        break
                    }
                    if (!allowRate(remoteIp)) {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        continue
                    }
                    val buf = ByteArray(len)
                    input.readFully(buf)
                    val raw = String(buf, Charsets.UTF_8)
                    val env = JSONObject(raw)
                    val cmd = env.optString("cmd")
                    if (cmd == "PING") {
                        writeFrame(output, """{"cmd":"PONG"}""")
                        continue
                    }
                    val target = env.optString("to").trim().uppercase()
                    val from = env.optString("from").trim().uppercase()
                    if (!KEY_ID_REGEX.matches(target) || from != keyId) {
                        rejectedCount.incrementAndGet()
                        refreshMetrics()
                        continue
                    }
                    routeEnvelope(target, raw)
                }
            }
        }
        val outRef = registeredOutput
        if (registeredKeyId != null && outRef != null) {
            activeClients.remove(registeredKeyId, outRef)
        }
        refreshMetrics()
    }

    private fun routeEnvelope(targetKeyId: String, rawJson: String) {
        val onlineStream = activeClients[targetKeyId]
        val delivered = if (onlineStream != null) {
            runCatching {
                synchronized(onlineStream) {
                    writeFrame(onlineStream, rawJson)
                }
                true
            }.getOrElse {
                activeClients.remove(targetKeyId)
                false
            }
        } else false

        if (!delivered) {
            val queue = offlineQueues.computeIfAbsent(targetKeyId) { ConcurrentLinkedQueue() }
            purgeExpiredFromQueue(queue)
            if (queue.size < MAX_QUEUE_PER_PEER) {
                queue.add(QueuedEnvelope(rawJson))
            } else {
                queue.poll()
                queue.add(QueuedEnvelope(rawJson))
            }
        } else {
            forwardedCount.incrementAndGet()
        }
        refreshMetrics()
    }

    private fun flushOfflineQueue(keyId: String, out: DataOutputStream) {
        val queue = offlineQueues[keyId] ?: return
        purgeExpiredFromQueue(queue)
        while (true) {
            val item = queue.poll() ?: break
            val ok = runCatching {
                synchronized(out) { writeFrame(out, item.rawJson) }
                true
            }.getOrDefault(false)
            if (ok) {
                forwardedCount.incrementAndGet()
            } else {
                queue.add(item)
                break
            }
        }
        if (queue.isEmpty()) offlineQueues.remove(keyId)
    }

    private fun purgeExpiredFromQueue(queue: ConcurrentLinkedQueue<QueuedEnvelope>) {
        val cutoff = System.currentTimeMillis() - QUEUE_TTL_MS
        while (true) {
            val head = queue.peek() ?: break
            if (head.enqueuedAt < cutoff) queue.poll() else break
        }
    }

    private fun allowRate(remoteIp: String): Boolean {
        val now = System.currentTimeMillis()
        if (rateWindows.size > 512) {
            val cutoff = now - 10_000L
            rateWindows.entries.removeIf { it.value.first < cutoff }
        }
        val current = rateWindows[remoteIp]
        if (current == null || now - current.first > 10_000L) {
            rateWindows[remoteIp] = now to 1
            return true
        }
        if (current.second >= MAX_PACKETS_PER_10S) return false
        rateWindows[remoteIp] = current.first to (current.second + 1)
        return true
    }

    private fun writeFrame(out: DataOutputStream, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private fun refreshMetrics() {
        val queued = offlineQueues.values.sumOf { it.size }
        _status.value = _status.value.copy(
            connectedPeersCount = activeClients.size,
            queuedEnvelopesCount = queued,
            forwardedPacketsCount = forwardedCount.get(),
            rejectedPacketsCount = rejectedCount.get()
        )
    }

    private fun findLocalIpv4(): String? {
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
        const val DEFAULT_PORT = 47222
        private const val MAX_CONTROL_BYTES = 16_384
        private const val MAX_ENVELOPE_BYTES = 6_000_000
        private const val MAX_QUEUE_PER_PEER = 64
        private const val MAX_PACKETS_PER_10S = 120
        private const val QUEUE_TTL_MS = 86_400_000L
        private val KEY_ID_REGEX = Regex("^PV-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}$")

        data class ServerInvite(val host: String, val port: Int, val token: String)

        fun parseInviteCode(raw: String): ServerInvite? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("privchat-srv://")) return null
            return runCatching {
                val b64 = trimmed.removePrefix("privchat-srv://")
                val json = JSONObject(String(Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8))
                val host = json.getString("h").trim()
                val port = json.getInt("p")
                val token = json.getString("t").trim()
                if (host.isEmpty() || port !in 1..65535 || token.isEmpty()) null
                else ServerInvite(host, port, token)
            }.getOrNull()
        }
    }
}
