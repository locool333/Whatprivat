package com.example.network

import com.example.data.AppOperatingMode
import com.example.data.PrivacyProfile
import com.example.data.UserProfile
import okhttp3.CertificatePinner
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

sealed class RelayUrlValidationResult {
    data class Valid(
        val normalizedUrl: String,
        val host: String,
        val port: Int,
        val isOnion: Boolean
    ) : RelayUrlValidationResult()

    data class Invalid(val reason: String) : RelayUrlValidationResult()
}

data class CallPolicyDecision(
    val allowed: Boolean,
    val reason: String
)

object TorNetworkGuard {
    const val DEFAULT_ORBOT_HOST = "127.0.0.1"
    const val DEFAULT_ORBOT_PORT = 9050
    private val ONION_REGEX = Regex("^[a-z2-7]{16,56}\\.onion$", RegexOption.IGNORE_CASE)
    private val SHA256_PIN_REGEX = Regex("^sha256/[A-Za-z0-9+/=]{43,44}$")

    fun validateRelayUrl(
        rawUrl: String,
        torProxyEnabled: Boolean,
        torKillSwitchEnabled: Boolean
    ): RelayUrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return RelayUrlValidationResult.Invalid("Relay URL is empty")
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return RelayUrlValidationResult.Invalid("Malformed relay URI")
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank()) return RelayUrlValidationResult.Invalid("Relay host is missing")
        val isOnion = host.endsWith(".onion")
        if (isOnion && !ONION_REGEX.matches(host)) {
            return RelayUrlValidationResult.Invalid("Invalid .onion address format")
        }
        val port = when {
            uri.port in 1..65535 -> uri.port
            scheme == "wss" -> 443
            scheme == "ws" -> 80
            else -> return RelayUrlValidationResult.Invalid("Unsupported relay scheme: $scheme")
        }
        if (scheme == "ws" && !isOnion) {
            return RelayUrlValidationResult.Invalid("Cleartext ws:// is only allowed for Tor .onion addresses")
        }
        if (scheme != "wss" && scheme != "ws") {
            return RelayUrlValidationResult.Invalid("Only wss:// or Tor ws://dot-onion relays are allowed")
        }
        if (isOnion && !torProxyEnabled) {
            return RelayUrlValidationResult.Invalid("Tor SOCKS5 proxy must be enabled for .onion relays")
        }
        if (torKillSwitchEnabled && !torProxyEnabled && !isPrivateLanAddress(host)) {
            return RelayUrlValidationResult.Invalid("Blocked by Tor Kill Switch: enable Tor SOCKS5 or allow LAN-only mode")
        }
        val normalized = if (uri.path.isNullOrBlank()) "$scheme://$host:$port" else "$scheme://$host:$port${uri.path}"
        return RelayUrlValidationResult.Valid(
            normalizedUrl = normalized,
            host = host,
            port = port,
            isOnion = isOnion
        )
    }

    fun isPrivateLanAddress(host: String): Boolean {
        val clean = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (clean == "localhost" || clean == "127.0.0.1" || clean == "::1") return true
        val parts = clean.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        return when {
            octets[0] == 10 -> true
            octets[0] == 127 -> true
            octets[0] == 192 && octets[1] == 168 -> true
            octets[0] == 172 && octets[1] in 16..31 -> true
            octets[0] == 169 && octets[1] == 254 -> true
            else -> false
        }
    }

    fun isCarrierGradeNatAddress(host: String): Boolean {
        val clean = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        val parts = clean.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        // RFC 6598 CGNAT range 100.64.0.0/10
        return octets[0] == 100 && octets[1] in 64..127
    }

    fun isTorProxyReachable(host: String = DEFAULT_ORBOT_HOST, port: Int = DEFAULT_ORBOT_PORT, timeoutMs: Int = 1200): Boolean {
        if (host.isBlank() || port !in 1..65535) return false
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    fun evaluateCallPolicy(
        profile: UserProfile,
        peerHost: String?,
        hasRelayRoute: Boolean = false
    ): CallPolicyDecision {
        if (profile.torProxyEnabled ||
            profile.torKillSwitchEnabled ||
            profile.privacyProfile == PrivacyProfile.MAX_PRIVACY_TOR
        ) {
            return CallPolicyDecision(
                allowed = false,
                reason = "Sprach- und Videoanrufe sind bei aktivem Tor-Schutz oder Kill-Switch deaktiviert, um IP- und Echtzeit-Metadatenlecks zu verhindern."
            )
        }
        if (profile.operatingMode == AppOperatingMode.STRICT_PRIVACY) {
            return CallPolicyDecision(
                allowed = false,
                reason = "Anrufe sind im reinen Lokal-Modus deaktiviert. Wähle „Schnell & Privat“ oder „Eigener Server“ für verschlüsselte Anrufe."
            )
        }
        val isLanPeer = !peerHost.isNullOrBlank() && isPrivateLanAddress(peerHost)
        if (isLanPeer) {
            return CallPolicyDecision(allowed = true, reason = "Direct encrypted local Wi-Fi call allowed")
        }
        if (hasRelayRoute) {
            return CallPolicyDecision(allowed = true, reason = "Encrypted server-routed call allowed")
        }
        return CallPolicyDecision(
            allowed = false,
            reason = "Direktanrufe ohne eigenen Server sind auf das lokale WLAN beschränkt, um deine IP-Adresse nicht offenzulegen. Verbinde zuerst einen eigenen oder befreundeten Server."
        )
    }

    fun buildSafeOkHttpClient(
        relayHost: String,
        torProxyEnabled: Boolean,
        torKillSwitchEnabled: Boolean,
        torHost: String,
        torPort: Int,
        tlsPinSha256: String
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)

        if (torProxyEnabled) {
            builder.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return listOf(InetAddress.getByAddress(hostname, byteArrayOf(0, 0, 0, 0)))
                }
            })
            builder.socketFactory(Socks5RemoteDnsSocketFactory(torHost, torPort))
        } else if (torKillSwitchEnabled && !isPrivateLanAddress(relayHost)) {
            builder.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    throw IOException("Blocked by Tor Kill Switch: direct DNS lookup prohibited")
                }
            })
        }

        val pin = tlsPinSha256.trim()
        if (pin.isNotEmpty() && SHA256_PIN_REGEX.matches(pin) && !relayHost.endsWith(".onion")) {
            val pinner = CertificatePinner.Builder()
                .add(relayHost, pin)
                .build()
            builder.certificatePinner(pinner)
        }
        return builder.build()
    }

    fun openSocks5RemoteDnsSocket(
        proxyHost: String,
        proxyPort: Int,
        targetHost: String,
        targetPort: Int,
        timeoutMs: Int = 15_000
    ): Socket {
        val hostBytes = targetHost.toByteArray(Charsets.UTF_8)
        if (hostBytes.isEmpty() || hostBytes.size > 255) {
            throw IOException("Invalid target host length for SOCKS5 ATYP=0x03")
        }
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val input = DataInputStream(socket.getInputStream())

            out.write(byteArrayOf(0x05, 0x01, 0x00))
            out.flush()
            val version = input.readUnsignedByte()
            val method = input.readUnsignedByte()
            if (version != 0x05 || method != 0x00) {
                throw IOException("SOCKS5 proxy rejected no-auth greeting (v=$version, m=$method)")
            }

            val req = ByteArray(4 + 1 + hostBytes.size + 2)
            req[0] = 0x05
            req[1] = 0x01
            req[2] = 0x00
            req[3] = 0x03
            req[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
            req[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
            req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
            out.write(req)
            out.flush()

            val repVer = input.readUnsignedByte()
            val repCode = input.readUnsignedByte()
            input.readUnsignedByte()
            val repAtyp = input.readUnsignedByte()
            if (repVer != 0x05 || repCode != 0x00) {
                throw IOException("SOCKS5 CONNECT failed (rep=$repCode)")
            }
            when (repAtyp) {
                0x01 -> input.skipBytes(4)
                0x04 -> input.skipBytes(16)
                0x03 -> {
                    val domainLen = input.readUnsignedByte()
                    input.skipBytes(domainLen)
                }
                else -> throw IOException("SOCKS5 unknown reply ATYP=$repAtyp")
            }
            input.skipBytes(2)
            socket.soTimeout = 0
            return socket
        } catch (ex: Throwable) {
            runCatching { socket.close() }
            throw ex
        }
    }

    private class Socks5RemoteDnsSocketFactory(
        private val proxyHost: String,
        private val proxyPort: Int
    ) : SocketFactory() {
        override fun createSocket(): Socket = DeferredSocks5Socket(proxyHost, proxyPort)

        override fun createSocket(host: String, port: Int): Socket =
            openSocks5RemoteDnsSocket(proxyHost, proxyPort, host, port)

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            openSocks5RemoteDnsSocket(proxyHost, proxyPort, host, port)

        override fun createSocket(host: InetAddress, port: Int): Socket =
            openSocks5RemoteDnsSocket(proxyHost, proxyPort, host.hostName, port)

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            openSocks5RemoteDnsSocket(proxyHost, proxyPort, address.hostName, port)
    }

    private class DeferredSocks5Socket(
        private val proxyHost: String,
        private val proxyPort: Int
    ) : Socket() {
        @Volatile
        private var delegate: Socket? = null

        override fun connect(endpoint: SocketAddress) = connect(endpoint, 15_000)

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            val isa = endpoint as? InetSocketAddress
                ?: throw IOException("Unsupported SocketAddress for SOCKS5")
            val targetHost = isa.hostString?.takeIf { it.isNotBlank() }
                ?: throw IOException("Missing target hostname for SOCKS5 ATYP=0x03")
            val effectiveTimeout = if (timeout > 0) timeout else 15_000
            delegate = openSocks5RemoteDnsSocket(proxyHost, proxyPort, targetHost, isa.port, effectiveTimeout)
        }

        override fun getInputStream(): InputStream = delegate?.getInputStream() ?: throw IOException("Not connected")
        override fun getOutputStream(): OutputStream = delegate?.getOutputStream() ?: throw IOException("Not connected")
        override fun isConnected(): Boolean = delegate?.isConnected == true
        override fun isClosed(): Boolean = delegate?.isClosed == true
        override fun isInputShutdown(): Boolean = delegate?.isInputShutdown == true
        override fun isOutputShutdown(): Boolean = delegate?.isOutputShutdown == true
        override fun getInetAddress(): InetAddress? = delegate?.inetAddress
        override fun getLocalAddress(): InetAddress? = delegate?.localAddress
        override fun getPort(): Int = delegate?.port ?: 0
        override fun getLocalPort(): Int = delegate?.localPort ?: 0
        override fun setSoTimeout(timeout: Int) { delegate?.soTimeout = timeout }
        override fun getSoTimeout(): Int = delegate?.soTimeout ?: 0
        override fun setTcpNoDelay(on: Boolean) { delegate?.tcpNoDelay = on }
        override fun getTcpNoDelay(): Boolean = delegate?.tcpNoDelay ?: false
        override fun setKeepAlive(on: Boolean) { delegate?.keepAlive = on }
        override fun getKeepAlive(): Boolean = delegate?.keepAlive ?: false
        override fun close() { delegate?.close() }
    }
}
