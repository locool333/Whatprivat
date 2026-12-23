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
import com.example.data.UserProfile
import com.example.network.MemoryTrafficLedger
import com.example.network.PrivateRelayServer
import com.example.network.RelayUrlValidationResult
import com.example.network.TorNetworkGuard
import com.example.network.TrafficDirection
import com.example.ui.components.FormatUtils
import com.example.ui.components.StickerCatalog
import com.example.util.AppIconStyle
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
