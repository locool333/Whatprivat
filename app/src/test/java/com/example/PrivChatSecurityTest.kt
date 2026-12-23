package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.AppLockManager
import com.example.crypto.CryptoEngine
import com.example.crypto.InMemorySignalPersistenceBridge
import com.example.crypto.LockCredentialType
import com.example.crypto.QrCodeGenerator
import com.example.crypto.SignalDecryptResult
import com.example.crypto.SignalProtocolManager
import com.example.data.AppDatabase
import com.example.data.AppOperatingMode
import com.example.data.LegacyVaultMigrator
import com.example.data.MediaVaultManager
import com.example.data.MessageType
import com.example.data.StatusType
import com.example.data.UserProfile
import com.example.network.MemoryTrafficLedger
import com.example.network.P2PTransportManager
import com.example.network.PrivateRelayServer
import com.example.network.RelayConnectionState
import com.example.network.RelayUrlValidationResult
import com.example.network.TorNetworkGuard
import com.example.network.TrafficDirection
import com.example.network.TransportEventListener
import com.example.ui.components.FormatUtils
import com.example.ui.components.StickerCatalog
import com.example.util.AppIconStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrivChatSecurityTest {

    @Test
    fun `ecdh session encryption and key id binding work end to end`() {
        val alice = CryptoEngine.generateIdentityKeyMaterial()
        val bob = CryptoEngine.generateIdentityKeyMaterial()

        assertTrue(CryptoEngine.verifyKeyIdBinding(alice.keyId, alice.publicKeyBase64))
        assertTrue(CryptoEngine.verifyKeyIdBinding(bob.keyId, bob.publicKeyBase64))
        assertFalse("Spoofed Key-ID must be rejected", CryptoEngine.verifyKeyIdBinding(alice.keyId, bob.publicKeyBase64))

        val aliceShared = CryptoEngine.deriveSharedAesKey(alice.privateKeyBase64, bob.publicKeyBase64)
        val bobShared = CryptoEngine.deriveSharedAesKey(bob.privateKeyBase64, alice.publicKeyBase64)

        val secret = "Zero-knowledge message €✓🔒".toByteArray(Charsets.UTF_8)
        val enc = CryptoEngine.encryptWithKey(aliceShared, secret)
        val dec = CryptoEngine.decryptWithKey(bobShared, enc.ciphertextBase64, enc.ivBase64)
        assertArrayEquals(secret, dec)

        val s1 = CryptoEngine.computeSafetyNumber(alice.publicKeyBase64, bob.publicKeyBase64)
        val s2 = CryptoEngine.computeSafetyNumber(bob.publicKeyBase64, alice.publicKeyBase64)
        assertEquals(s1, s2)
        assertEquals(60, s1.replace(" ", "").length)
    }

    @Test
    fun `pbkdf2 backup round trips and rejects wrong passphrase`() {
        val payload = """{"app":"PrivChat","version":2,"messages":[{"text":"hello"}]}""".toByteArray(Charsets.UTF_8)
        val encrypted = CryptoEngine.encryptWithPassphrase(payload, "CorrectHorseBattery!")
        val decrypted = CryptoEngine.decryptWithPassphrase(encrypted, "CorrectHorseBattery!")
        assertNotNull(decrypted)
        assertArrayEquals(payload, decrypted)

        val wrong = CryptoEngine.decryptWithPassphrase(encrypted, "WrongPassphrase")
        assertNull(wrong)
    }

    @Test
    fun `qr code generator handles long pairing payload without truncating`() {
        val alice = CryptoEngine.generateIdentityKeyMaterial()
        val payload = "privchat://" + "A".repeat(220) + alice.keyId
        val matrix = QrCodeGenerator.encode(payload)
        assertTrue("Matrix should be non-empty", matrix.isNotEmpty())
        assertEquals("Matrix must be square", matrix.size, matrix[0].size)
        assertTrue("Top-left finder corner must be dark", matrix[0][0])
        assertTrue("Top-left finder center must be dark", matrix[3][3])
    }

    @Test
    fun `private relay server enforces hmac auth and queues offline envelopes`() {
        val server = PrivateRelayServer()
        val token = "TEST-TOKEN-9999"
        val aliceId = "PV-AAAA-BBBB-CCCC"
        val bobId = "PV-1111-2222-3333"
        assertTrue(server.start(token, preferredPort = 0))
        val port = server.status.value.port
        try {
            Socket("127.0.0.1", port).use { s ->
                val out = DataOutputStream(s.getOutputStream())
                val inp = DataInputStream(s.getInputStream())
                val badAuth = JSONObject()
                    .put("cmd", "SRV_AUTH")
                    .put("keyId", aliceId)
                    .put("tokenProof", CryptoEngine.hmacSha256Hex("WRONG-TOKEN", aliceId))
                    .toString()
                writeFrame(out, badAuth)
                val resp = JSONObject(readFrame(inp))
                assertEquals("SRV_DENY", resp.optString("cmd"))
            }

            Socket("127.0.0.1", port).use { s ->
                val out = DataOutputStream(s.getOutputStream())
                val inp = DataInputStream(s.getInputStream())
                val goodAuth = JSONObject()
                    .put("cmd", "SRV_AUTH")
                    .put("keyId", aliceId)
                    .put("tokenProof", CryptoEngine.hmacSha256Hex(token, aliceId))
                    .toString()
                writeFrame(out, goodAuth)
                assertEquals("SRV_OK", JSONObject(readFrame(inp)).optString("cmd"))

                val env = JSONObject()
                    .put("envelopeType", "MESSAGE")
                    .put("from", aliceId)
                    .put("to", bobId)
                    .put("payload", "opaque-ciphertext")
                    .toString()
                writeFrame(out, env)
                Thread.sleep(150)
            }

            Socket("127.0.0.1", port).use { s ->
                val out = DataOutputStream(s.getOutputStream())
                val inp = DataInputStream(s.getInputStream())
                val bobAuth = JSONObject()
                    .put("cmd", "SRV_AUTH")
                    .put("keyId", bobId)
                    .put("tokenProof", CryptoEngine.hmacSha256Hex(token, bobId))
                    .toString()
                writeFrame(out, bobAuth)
                assertEquals("SRV_OK", JSONObject(readFrame(inp)).optString("cmd"))
                val delivered = JSONObject(readFrame(inp))
                assertEquals(aliceId, delivered.optString("from"))
                assertEquals("opaque-ciphertext", delivered.optString("payload"))
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `whatsapp formatting parses bold italic strike monospace cleanly`() {
        val formatted = FormatUtils.parseWhatsAppFormattedText("Hello *Oma* _stay_ ~old~ `secret` *unmatched")
        assertEquals("Hello Oma stay old secret *unmatched", formatted.text)
        assertTrue(formatted.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(formatted.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(formatted.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
        assertTrue(formatted.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `offline sticker catalog and six app icons are configured cleanly`() {
        assertEquals(4, StickerCatalog.packs.size)
        val allIds = StickerCatalog.packs.flatMap { it.stickers.map { s -> s.id } }
        assertTrue(allIds.all { it.startsWith(StickerCatalog.PREFIX) })
        assertEquals(allIds.size, allIds.toSet().size)
        assertNotNull(StickerCatalog.findById("builtin:privacy:shield"))
        assertEquals("STICKER", MessageType.STICKER.name)

        assertEquals(6, AppIconStyle.entries.size)
        assertEquals(6, AppIconStyle.entries.map { it.aliasClassName }.toSet().size)
    }

    @Test
    fun `signal pqxdh double ratchet encrypts rejects replay and enforces tofu identity pin`() {
        val aliceMgr = SignalProtocolManager(InMemorySignalPersistenceBridge())
        val bobMgr = SignalProtocolManager(InMemorySignalPersistenceBridge())
        val aliceId = "PV-ALICE-0001-0001"
        val bobId = "PV-BOB00-0002-0002"

        aliceMgr.initialize()
        val bobBundle = bobMgr.initialize()

        assertTrue(aliceMgr.processPreKeyBundle(bobId, bobBundle).isSuccess)
        val msg1 = "Hello via PQXDH + Kyber-1024".toByteArray(Charsets.UTF_8)
        val env1 = aliceMgr.encrypt(bobId, msg1).getOrThrow()
        assertNotEquals(String(msg1), env1.bodyBase64)

        val dec1 = bobMgr.decrypt(aliceId, env1)
        assertTrue("Expected decrypt success, got $dec1", dec1 is SignalDecryptResult.Success)
        assertArrayEquals(msg1, (dec1 as SignalDecryptResult.Success).plaintext)

        // Replay must be rejected
        assertEquals(SignalDecryptResult.ReplayRejected, bobMgr.decrypt(aliceId, env1))

        // Safety number matches on both sides and is 60 digits
        val snAlice = aliceMgr.computeSafetyNumber(aliceId, bobId, bobMgr.getLocalIdentityKeyBase64())
        val snBob = bobMgr.computeSafetyNumber(bobId, aliceId, aliceMgr.getLocalIdentityKeyBase64())
        assertNotNull(snAlice)
        assertEquals(60, snAlice!!.replace(" ", "").length)
        assertNotNull(snBob)

        // TOFU identity key change detection & explicit approval
        val eveMgr = SignalProtocolManager(InMemorySignalPersistenceBridge())
        val eveBundle = eveMgr.initialize()
        assertTrue(aliceMgr.processPreKeyBundle(bobId, eveBundle).isFailure)
        aliceMgr.approveIdentityKeyChange(bobId, eveBundle.identityKeyBase64)
        assertEquals(eveBundle.identityKeyBase64, aliceMgr.getPinnedIdentityBase64(bobId))
    }

    @Test
    fun `app lock validates pin and passphrase with pbkdf2 and exponential lockout`() {
        assertFalse(AppLockManager.validateCredential("12345", LockCredentialType.PIN_6))
        assertFalse(AppLockManager.validateCredential("12345a", LockCredentialType.PIN_6))
        assertTrue(AppLockManager.validateCredential("482910", LockCredentialType.PIN_6))

        assertFalse(AppLockManager.validateCredential("short", LockCredentialType.PASSPHRASE))
        assertTrue(AppLockManager.validateCredential("correct horse battery staple", LockCredentialType.PASSPHRASE))

        val rec = AppLockManager.createCredentialRecord("482910", LockCredentialType.PIN_6)
        assertTrue(AppLockManager.verifyCredential("482910", rec.saltBase64, rec.hashBase64, rec.iterations))
        assertFalse(AppLockManager.verifyCredential("000000", rec.saltBase64, rec.hashBase64, rec.iterations))

        assertEquals(0L, AppLockManager.computeLockoutDurationMs(4))
        assertEquals(30_000L, AppLockManager.computeLockoutDurationMs(5))
        assertEquals(60_000L, AppLockManager.computeLockoutDurationMs(6))
        assertEquals(300_000L, AppLockManager.computeLockoutDurationMs(7))
        assertEquals(900_000L, AppLockManager.computeLockoutDurationMs(8))
    }

    @Test
    fun `tor guard enforces onion socks5 kill switch and call policy`() {
        val onionUrl = "ws://aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.onion:8080/ws"
        assertTrue(TorNetworkGuard.validateRelayUrl(onionUrl, torProxyEnabled = false, torKillSwitchEnabled = true) is RelayUrlValidationResult.Invalid)
        assertTrue(TorNetworkGuard.validateRelayUrl(onionUrl, torProxyEnabled = true, torKillSwitchEnabled = true) is RelayUrlValidationResult.Valid)

        assertTrue(TorNetworkGuard.validateRelayUrl("ws://relay.example.org/ws", torProxyEnabled = true, torKillSwitchEnabled = true) is RelayUrlValidationResult.Invalid)
        assertTrue(TorNetworkGuard.validateRelayUrl("wss://relay.example.org/ws", torProxyEnabled = false, torKillSwitchEnabled = true) is RelayUrlValidationResult.Invalid)
        assertTrue(TorNetworkGuard.validateRelayUrl("wss://relay.example.org/ws", torProxyEnabled = true, torKillSwitchEnabled = true) is RelayUrlValidationResult.Valid)

        assertFalse(TorNetworkGuard.evaluateCallPolicy(UserProfile(operatingMode = AppOperatingMode.STRICT_PRIVACY, torKillSwitchEnabled = false), "192.168.1.5").allowed)
        assertFalse(TorNetworkGuard.evaluateCallPolicy(UserProfile(operatingMode = AppOperatingMode.STANDARD_LAN, torProxyEnabled = true, torKillSwitchEnabled = false), "192.168.1.5").allowed)
        assertFalse(TorNetworkGuard.evaluateCallPolicy(UserProfile(operatingMode = AppOperatingMode.STANDARD_LAN, torProxyEnabled = false, torKillSwitchEnabled = false), "203.0.113.10").allowed)
        assertTrue(TorNetworkGuard.evaluateCallPolicy(UserProfile(operatingMode = AppOperatingMode.STANDARD_LAN, torProxyEnabled = false, torKillSwitchEnabled = false), "192.168.1.5").allowed)
    }

    @Test
    fun `socks5 client sends remote dns atyp 0x03 without local resolution`() {
        val server = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val observedAtyp = AtomicReference<Int>(-1)
        val observedDomain = AtomicReference<String>("")
        val exec = Executors.newSingleThreadExecutor()
        try {
            val future = exec.submit {
                server.accept().use { s ->
                    val inp = DataInputStream(s.getInputStream())
                    val out = s.getOutputStream()
                    val greet = ByteArray(3)
                    inp.readFully(greet)
                    out.write(byteArrayOf(0x05, 0x00))
                    out.flush()

                    inp.readUnsignedByte() // VER
                    inp.readUnsignedByte() // CMD
                    inp.readUnsignedByte() // RSV
                    val atyp = inp.readUnsignedByte()
                    observedAtyp.set(atyp)
                    if (atyp == 0x03) {
                        val len = inp.readUnsignedByte()
                        val dom = ByteArray(len)
                        inp.readFully(dom)
                        observedDomain.set(String(dom, Charsets.UTF_8))
                    }
                    inp.readUnsignedShort() // PORT
                    out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    out.flush()
                }
            }
            val onion = "privacytest123456.onion"
            val sock = TorNetworkGuard.openSocks5RemoteDnsSocket("127.0.0.1", server.localPort, onion, 8080, 3000)
            sock.close()
            future.get()
            assertEquals(0x03, observedAtyp.get())
            assertEquals(onion, observedDomain.get())
        } finally {
            server.close()
            exec.shutdownNow()
        }
    }

    @Test
    fun `memory traffic ledger tracks outbound blocked and clears cleanly`() {
        MemoryTrafficLedger.clear()
        MemoryTrafficLedger.record(TrafficDirection.OUTBOUND, "WSS", "relay-test", 128, "msg")
        MemoryTrafficLedger.record(TrafficDirection.BLOCKED, "CALL", "203.0.113.5", 0, "kill switch")
        val snap = MemoryTrafficLedger.snapshot.value
        assertEquals(128L, snap.totalOutboundBytes)
        assertEquals(1L, snap.totalBlockedAttempts)
        assertEquals(0L, snap.totalExternalGoogleConnections)
        assertEquals(2, snap.recentEntries.size)
        MemoryTrafficLedger.clear()
        assertEquals(0L, MemoryTrafficLedger.snapshot.value.totalOutboundBytes)
        assertTrue(MemoryTrafficLedger.snapshot.value.recentEntries.isEmpty())
    }

    @Test
    fun `crypto engine wraps unwraps and wipes bytes in memory`() {
        val kg = KeyGenerator.getInstance("AES").apply { init(256) }
        val kek = kg.generateKey()
        val dek = ByteArray(32) { (it + 1).toByte() }
        val enc = CryptoEngine.encryptWithKey(kek, dek)
        val dec = CryptoEngine.decryptWithKey(kek, enc.ciphertextBase64, enc.ivBase64)
        assertArrayEquals(dek, dec)
        CryptoEngine.wipeBytes(dek)
        assertTrue(dek.all { it == 0.toByte() })
    }

    @Test
    fun `media vault strips exif gps metadata from jpeg before encryption`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempJpg = File.createTempFile("exif_test_", ".jpg", context.cacheDir)
        try {
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.GREEN)
            tempJpg.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bmp.recycle()

            val exif = ExifInterface(tempJpg)
            exif.setAttribute(ExifInterface.TAG_MAKE, "SecretPhone")
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "52/1,31/1,0/1")
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "13/1,24/1,0/1")
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            exif.saveAttributes()

            val rawWithExif = tempJpg.readBytes()
            val stripped = MediaVaultManager(context).stripImageMetadata(rawWithExif, "image/jpeg")
            val checkExif = ExifInterface(ByteArrayInputStream(stripped))
            assertNull(checkExif.getAttribute(ExifInterface.TAG_MAKE))
            assertNull(checkExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        } finally {
            tempJpg.delete()
        }
    }

    @Test
    fun `voice message encryptAndStoreFile preserves bytes in cache and auto-heals zeroed temp file`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = MediaVaultManager(context)
        val fakeM4a = byteArrayOf(
            0x00, 0x00, 0x00, 0x1C, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(),
            0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08
        )
        val srcFile = vault.createVoiceRecordingFile()
        srcFile.writeBytes(fakeM4a)

        val stored = vault.encryptAndStoreFile(srcFile, "audio/mp4", durationMs = 1500L, deleteSource = true)
        assertNotNull(stored)
        assertFalse("Original temp recording must be deleted after encryption", srcFile.exists())

        // Regression: previously CryptoEngine.wipeBytes(rawBytes) zeroed decryptedBytesCache via array aliasing!
        val immediateBytes = vault.decryptToBytes(stored!!.encPath)
        assertNotNull(immediateBytes)
        assertArrayEquals(fakeM4a, immediateBytes)

        val tempFile = vault.decryptToTempFile(stored.encPath, "m4a")
        assertNotNull(tempFile)
        assertArrayEquals(fakeM4a, tempFile!!.readBytes())

        // Simulate a corrupted all-zero cached .m4a left behind by the old bug and ensure auto-recovery
        tempFile.writeBytes(ByteArray(fakeM4a.size) { 0 })
        val healedFile = vault.decryptToTempFile(stored.encPath, "m4a")
        assertNotNull(healedFile)
        assertArrayEquals(fakeM4a, healedFile!!.readBytes())

        // Ensure clearing RAM + temp cache still decrypts cleanly from encrypted vault file on disk
        vault.clearTempCache()
        val diskDecrypted = vault.decryptToTempFile(stored.encPath, "m4a")
        assertNotNull(diskDecrypted)
        assertArrayEquals(fakeM4a, diskDecrypted!!.readBytes())
    }

    @Test
    fun `legacy vault migrator copies contacts and messages then deletes legacy files`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacyFile = context.getDatabasePath("privchat_vault.db")
        legacyFile.parentFile?.mkdirs()
        if (legacyFile.exists()) legacyFile.delete()
        val legacyWal = File(legacyFile.path + "-wal")
        val legacyShm = File(legacyFile.path + "-shm")
        val legacyJournal = File(legacyFile.path + "-journal")

        val legacyDb = SQLiteDatabase.openOrCreateDatabase(legacyFile, null)
        legacyDb.execSQL(
            """CREATE TABLE contacts (
                keyId TEXT PRIMARY KEY, displayName TEXT, aboutText TEXT,
                publicKeyBase64 TEXT, isSelf INTEGER, isVerified INTEGER
            )"""
        )
        legacyDb.execSQL(
            """CREATE TABLE conversations (
                conversationId TEXT PRIMARY KEY, title TEXT, peerKeyId TEXT,
                isGroup INTEGER, isSelf INTEGER, lastMessagePreview TEXT, lastTimestamp INTEGER
            )"""
        )
        legacyDb.execSQL(
            """CREATE TABLE messages (
                messageId TEXT PRIMARY KEY, conversationId TEXT, senderKeyId TEXT,
                isFromMe INTEGER, type TEXT, text TEXT, timestamp INTEGER, status TEXT
            )"""
        )
        legacyDb.execSQL(
            "INSERT INTO contacts VALUES ('PV-OLD-0001-0001','Oma','Hi','pk123',0,1)"
        )
        legacyDb.execSQL(
            "INSERT INTO conversations VALUES ('peer:PV-OLD-0001-0001','Oma','PV-OLD-0001-0001',0,0,'Hallo',123456)"
        )
        legacyDb.execSQL(
            "INSERT INTO messages VALUES ('msg-1','peer:PV-OLD-0001-0001','PV-OLD-0001-0001',0,'TEXT','Hallo',123456,'READ')"
        )
        legacyDb.close()
        // Zero-byte sidecars so SQLite opens cleanly and migrator deletes them afterwards
        legacyWal.createNewFile()
        legacyShm.createNewFile()
        legacyJournal.createNewFile()

        val targetDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val report = LegacyVaultMigrator.migrateIfNeeded(context, targetDb)
            assertTrue(report.hadLegacyData)
            assertEquals(1, report.migratedContacts)
            assertEquals(1, report.migratedConversations)
            assertEquals(1, report.migratedMessages)
            assertTrue(report.deletedLegacyFiles.isNotEmpty())
            assertFalse(legacyFile.exists())
            assertFalse(legacyWal.exists())
            assertFalse(legacyShm.exists())
            assertFalse(legacyJournal.exists())
        } finally {
            targetDb.close()
        }
    }

    @Test
    fun `default user profile enables standard lan without tor kill switch`() {
        val profile = UserProfile()
        assertEquals(AppOperatingMode.STANDARD_LAN, profile.operatingMode)
        assertFalse(profile.lanDiscoveryEnabled)
        assertFalse(profile.torProxyEnabled)
        assertFalse(profile.torKillSwitchEnabled)
    }

    @Test
    fun `p2p transport over phone private relay exchanges key hello messages voice media and 200 packet call burst`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = PrivateRelayServer()
        val token = "PRIVCHAT-SERVER-TOKEN-2026"
        assertTrue(server.start(token, preferredPort = 0))
        val port = server.status.value.port

        val aliceKeys = CryptoEngine.generateIdentityKeyMaterial()
        val bobKeys = CryptoEngine.generateIdentityKeyMaterial()

        val aliceProfile = UserProfile(
            keyId = aliceKeys.keyId,
            displayName = "Alice",
            publicKeyBase64 = aliceKeys.publicKeyBase64,
            privateKeyBase64 = aliceKeys.privateKeyBase64,
            operatingMode = AppOperatingMode.STANDARD_LAN,
            lanDiscoveryEnabled = false,
            torProxyEnabled = false,
            torKillSwitchEnabled = false,
            clientServerHost = "127.0.0.1",
            clientServerPort = port,
            clientServerToken = token
        )
        val bobProfile = UserProfile(
            keyId = bobKeys.keyId,
            displayName = "Bob",
            publicKeyBase64 = bobKeys.publicKeyBase64,
            privateKeyBase64 = bobKeys.privateKeyBase64,
            operatingMode = AppOperatingMode.STANDARD_LAN,
            lanDiscoveryEnabled = false,
            torProxyEnabled = false,
            torKillSwitchEnabled = false,
            clientServerHost = "127.0.0.1",
            clientServerPort = port,
            clientServerToken = token
        )

        val bobHellos = java.util.concurrent.CopyOnWriteArrayList<String>()
        val bobMessages = java.util.concurrent.CopyOnWriteArrayList<Triple<MessageType, String, ByteArray?>>()
        val bobCallSignals = java.util.concurrent.CopyOnWriteArrayList<Pair<String, ByteArray?>>()

        val noopListener = object : TransportEventListener {
            override suspend fun onIncomingEncryptedMessage(
                messageId: String, senderKeyId: String, senderName: String, senderPubKeyBase64: String,
                senderHost: String?, senderPort: Int, type: MessageType, plaintext: String,
                mediaBytes: ByteArray?, mediaMimeType: String?, mediaFileName: String?,
                mediaDurationMs: Long, waveform: List<Float>, timestamp: Long
            ) = Unit
            override suspend fun onIncomingAck(messageId: String, status: String) = Unit
            override suspend fun onIncomingStatus(
                statusId: String, ownerKeyId: String, ownerName: String, type: StatusType,
                caption: String, mediaBytes: ByteArray?, backgroundColorHex: Long, timestamp: Long
            ) = Unit
            override suspend fun onIncomingCallSignal(
                signalType: String, senderKeyId: String, senderName: String, senderPubKeyBase64: String,
                isVideo: Boolean, payloadBytes: ByteArray?
            ) = Unit
        }

        val bobListener = object : TransportEventListener {
            override suspend fun onIncomingEncryptedMessage(
                messageId: String, senderKeyId: String, senderName: String, senderPubKeyBase64: String,
                senderHost: String?, senderPort: Int, type: MessageType, plaintext: String,
                mediaBytes: ByteArray?, mediaMimeType: String?, mediaFileName: String?,
                mediaDurationMs: Long, waveform: List<Float>, timestamp: Long
            ) {
                bobMessages.add(Triple(type, plaintext, mediaBytes))
            }

            override suspend fun onIncomingAck(messageId: String, status: String) = Unit

            override suspend fun onIncomingStatus(
                statusId: String, ownerKeyId: String, ownerName: String, type: StatusType,
                caption: String, mediaBytes: ByteArray?, backgroundColorHex: Long, timestamp: Long
            ) = Unit

            override suspend fun onIncomingCallSignal(
                signalType: String, senderKeyId: String, senderName: String, senderPubKeyBase64: String,
                isVideo: Boolean, payloadBytes: ByteArray?
            ) {
                bobCallSignals.add(signalType to payloadBytes)
            }

            override suspend fun onIncomingKeyHello(
                senderKeyId: String, senderName: String, senderPubKeyBase64: String,
                senderHost: String?, senderPort: Int
            ) {
                bobHellos.add("$senderKeyId:$senderPubKeyBase64")
            }
        }

        val aliceTransport = P2PTransportManager(context, noopListener)
        val bobTransport = P2PTransportManager(context, bobListener)

        try {
            aliceTransport.start(aliceProfile, port)
            bobTransport.start(bobProfile, port)

            // Wait until both clients connect and see each other via SRV_OK / SRV_PEERS
            var ready = false
            for (i in 0 until 40) {
                if (aliceTransport.privateClientState.value == RelayConnectionState.CONNECTED &&
                    bobTransport.privateClientState.value == RelayConnectionState.CONNECTED &&
                    aliceTransport.serverPeers.value.any { it.keyId == bobKeys.keyId } &&
                    bobTransport.serverPeers.value.any { it.keyId == aliceKeys.keyId }
                ) {
                    ready = true
                    break
                }
                delay(100)
            }
            assertTrue("Both clients must connect and discover each other on PrivateRelayServer", ready)

            // KEY_HELLO exchange
            assertTrue(aliceTransport.sendKeyHello(bobKeys.keyId, null, 0))
            // Text + Voice + Image messages
            val voiceBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
            val imageBytes = byteArrayOf(9, 10, 11, 12, 13, 14)
            assertTrue(
                aliceTransport.sendEncryptedMessage(
                    peerKeyId = bobKeys.keyId,
                    peerPublicKeyBase64 = bobKeys.publicKeyBase64,
                    lanHost = null,
                    lanPort = 0,
                    messageId = "msg-text-1",
                    type = MessageType.TEXT,
                    plaintext = "Hallo über Handy-Server!"
                )
            )
            assertTrue(
                aliceTransport.sendEncryptedMessage(
                    peerKeyId = bobKeys.keyId,
                    peerPublicKeyBase64 = bobKeys.publicKeyBase64,
                    lanHost = null,
                    lanPort = 0,
                    messageId = "msg-voice-1",
                    type = MessageType.VOICE,
                    plaintext = "",
                    mediaBytes = voiceBytes,
                    mediaMimeType = "audio/mp4",
                    mediaFileName = "voice.m4a",
                    mediaDurationMs = 1800L,
                    waveform = listOf(0.2f, 0.8f, 0.4f)
                )
            )
            assertTrue(
                aliceTransport.sendEncryptedMessage(
                    peerKeyId = bobKeys.keyId,
                    peerPublicKeyBase64 = bobKeys.publicKeyBase64,
                    lanHost = null,
                    lanPort = 0,
                    messageId = "msg-img-1",
                    type = MessageType.IMAGE,
                    plaintext = "Foto",
                    mediaBytes = imageBytes,
                    mediaMimeType = "image/jpeg",
                    mediaFileName = "photo.jpg"
                )
            )

            // Video call signaling + 200-packet audio/video burst (> old 120-packet cap)
            assertTrue(aliceTransport.sendCallSignal(bobKeys.keyId, bobKeys.publicKeyBase64, null, 0, "OFFER", true))
            val sampleAudio = ByteArray(64) { 0x2A }
            val sampleVideo = ByteArray(128) { 0x55 }
            repeat(180) {
                assertTrue(aliceTransport.sendCallSignal(bobKeys.keyId, bobKeys.publicKeyBase64, null, 0, "AUDIO", true, sampleAudio))
            }
            repeat(20) {
                assertTrue(aliceTransport.sendCallSignal(bobKeys.keyId, bobKeys.publicKeyBase64, null, 0, "VIDEO", true, sampleVideo))
            }
            assertTrue(aliceTransport.sendCallSignal(bobKeys.keyId, bobKeys.publicKeyBase64, null, 0, "END", true))

            for (i in 0 until 50) {
                if (bobHellos.size >= 1 && bobMessages.size >= 3 && bobCallSignals.size >= 202) break
                delay(100)
            }

            assertEquals(1, bobHellos.size)
            assertTrue(bobHellos[0].contains(aliceKeys.publicKeyBase64))
            assertEquals(3, bobMessages.size)
            assertEquals("Hallo über Handy-Server!", bobMessages.first { it.first == MessageType.TEXT }.second)
            assertArrayEquals(voiceBytes, bobMessages.first { it.first == MessageType.VOICE }.third)
            assertArrayEquals(imageBytes, bobMessages.first { it.first == MessageType.IMAGE }.third)
            assertEquals(202, bobCallSignals.size)
            assertEquals("OFFER", bobCallSignals.first().first)
            assertEquals("END", bobCallSignals.last().first)
        } finally {
            aliceTransport.stopAll()
            bobTransport.stopAll()
            server.stop()
        }
    }

    private fun writeFrame(out: DataOutputStream, json: String) {
        val b = json.toByteArray(Charsets.UTF_8)
        out.writeInt(b.size)
        out.write(b)
        out.flush()
    }

    private fun readFrame(inp: DataInputStream): String {
        val len = inp.readInt()
        val buf = ByteArray(len)
        inp.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }
}
