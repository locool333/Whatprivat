package com.example.crypto

import android.util.Base64
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.util.KeyHelper
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SignalPublicPreKeyBundle(
    val registrationId: Int,
    val deviceId: Int,
    val identityKeyBase64: String,
    val signedPreKeyId: Int,
    val signedPreKeyBase64: String,
    val signedPreKeySignatureBase64: String,
    val kyberPreKeyId: Int,
    val kyberPreKeyBase64: String,
    val kyberPreKeySignatureBase64: String,
    val preKeyId: Int?,
    val preKeyBase64: String?
)

data class SignalCipherEnvelope(
    val messageType: Int,
    val bodyBase64: String,
    val senderIdentityKeyBase64: String
)

sealed class SignalDecryptResult {
    data class Success(val plaintext: ByteArray) : SignalDecryptResult()
    data class IdentityChanged(
        val peerKeyId: String,
        val expectedIdentityKeyBase64: String,
        val receivedIdentityKeyBase64: String
    ) : SignalDecryptResult()
    data object ReplayRejected : SignalDecryptResult()
    data class Failure(val reason: String) : SignalDecryptResult()
}

interface SignalPersistenceBridge {
    fun getMeta(key: String): ByteArray?
    fun putMeta(key: String, value: ByteArray)
    fun getIdentity(name: String): ByteArray?
    fun putIdentity(name: String, value: ByteArray, userApproved: Boolean)
    fun getSession(addressName: String, deviceId: Int): ByteArray?
    fun getSessionDevices(addressName: String): List<Int>
    fun putSession(addressName: String, deviceId: Int, record: ByteArray)
    fun deleteSession(addressName: String, deviceId: Int)
    fun deleteAllSessions(addressName: String)
    fun getPreKey(id: Int): ByteArray?
    fun putPreKey(id: Int, record: ByteArray)
    fun removePreKey(id: Int)
    fun getSignedPreKey(id: Int): ByteArray?
    fun getAllSignedPreKeys(): List<ByteArray>
    fun putSignedPreKey(id: Int, record: ByteArray)
    fun removeSignedPreKey(id: Int)
    fun getKyberPreKey(id: Int): ByteArray?
    fun getAllKyberPreKeys(): List<ByteArray>
    fun putKyberPreKey(id: Int, record: ByteArray)
    fun markKyberPreKeyUsed(id: Int)
    fun isReplaySeen(replayId: String): Boolean
    fun markReplaySeen(replayId: String)
    fun clearAll()
}

class InMemorySignalPersistenceBridge : SignalPersistenceBridge {
    private val meta = ConcurrentHashMap<String, ByteArray>()
    private val identities = ConcurrentHashMap<String, ByteArray>()
    private val sessions = ConcurrentHashMap<String, ByteArray>()
    private val preKeys = ConcurrentHashMap<Int, ByteArray>()
    private val signedPreKeys = ConcurrentHashMap<Int, ByteArray>()
    private val kyberPreKeys = ConcurrentHashMap<Int, ByteArray>()
    private val replayIds = ConcurrentHashMap<String, Long>()

    private fun sk(name: String, deviceId: Int) = "$name:$deviceId"

    override fun getMeta(key: String): ByteArray? = meta[key]
    override fun putMeta(key: String, value: ByteArray) { meta[key] = value.copyOf() }
    override fun getIdentity(name: String): ByteArray? = identities[name]
    override fun putIdentity(name: String, value: ByteArray, userApproved: Boolean) {
        identities[name] = value.copyOf()
    }
    override fun getSession(addressName: String, deviceId: Int): ByteArray? = sessions[sk(addressName, deviceId)]
    override fun getSessionDevices(addressName: String): List<Int> {
        val prefix = "$addressName:"
        return sessions.keys.filter { it.startsWith(prefix) }
            .mapNotNull { it.removePrefix(prefix).toIntOrNull() }
    }
    override fun putSession(addressName: String, deviceId: Int, record: ByteArray) {
        sessions[sk(addressName, deviceId)] = record.copyOf()
    }
    override fun deleteSession(addressName: String, deviceId: Int) { sessions.remove(sk(addressName, deviceId)) }
    override fun deleteAllSessions(addressName: String) {
        val prefix = "$addressName:"
        sessions.keys.removeIf { it.startsWith(prefix) }
    }
    override fun getPreKey(id: Int): ByteArray? = preKeys[id]
    override fun putPreKey(id: Int, record: ByteArray) { preKeys[id] = record.copyOf() }
    override fun removePreKey(id: Int) { preKeys.remove(id) }
    override fun getSignedPreKey(id: Int): ByteArray? = signedPreKeys[id]
    override fun getAllSignedPreKeys(): List<ByteArray> = signedPreKeys.values.toList()
    override fun putSignedPreKey(id: Int, record: ByteArray) { signedPreKeys[id] = record.copyOf() }
    override fun removeSignedPreKey(id: Int) { signedPreKeys.remove(id) }
    override fun getKyberPreKey(id: Int): ByteArray? = kyberPreKeys[id]
    override fun getAllKyberPreKeys(): List<ByteArray> = kyberPreKeys.values.toList()
    override fun putKyberPreKey(id: Int, record: ByteArray) { kyberPreKeys[id] = record.copyOf() }
    override fun markKyberPreKeyUsed(id: Int) = Unit
    override fun isReplaySeen(replayId: String): Boolean = replayIds.containsKey(replayId)
    override fun markReplaySeen(replayId: String) { replayIds[replayId] = System.currentTimeMillis() }
    override fun clearAll() {
        meta.clear()
        identities.clear()
        sessions.clear()
        preKeys.clear()
        signedPreKeys.clear()
        kyberPreKeys.clear()
        replayIds.clear()
    }
}

class SignalProtocolManager(
    private val bridge: SignalPersistenceBridge
) {
    private val lock = Any()
    private val senderKeys = ConcurrentHashMap<String, SenderKeyRecord>()

    @Volatile
    private var cachedLocalIdentityKeyBase64: String? = null

    @Volatile
    private var cachedPublicPreKeyBundle: SignalPublicPreKeyBundle? = null

    private val store = object : SignalProtocolStore {
        override fun getIdentityKeyPair(): IdentityKeyPair = ensureIdentityKeyPairLocked()
        override fun getLocalRegistrationId(): Int = ensureRegistrationIdLocked()

        override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
            val existing = bridge.getIdentity(address.name)
            val newBytes = identityKey.serialize()
            return if (existing == null) {
                bridge.putIdentity(address.name, newBytes, userApproved = false)
                IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
            } else if (CryptoEngine.constantTimeEquals(existing, newBytes)) {
                IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
            } else {
                IdentityKeyStore.IdentityChange.REPLACED_EXISTING
            }
        }

        override fun isTrustedIdentity(
            address: SignalProtocolAddress,
            identityKey: IdentityKey,
            direction: IdentityKeyStore.Direction
        ): Boolean {
            val existing = bridge.getIdentity(address.name) ?: return true
            return CryptoEngine.constantTimeEquals(existing, identityKey.serialize())
        }

        override fun getIdentity(address: SignalProtocolAddress): IdentityKey? {
            val bytes = bridge.getIdentity(address.name) ?: return null
            return runCatching { IdentityKey(bytes, 0) }.getOrNull()
        }

        override fun loadPreKey(preKeyId: Int): PreKeyRecord {
            val bytes = bridge.getPreKey(preKeyId)
                ?: throw org.signal.libsignal.protocol.InvalidKeyIdException("Missing preKey $preKeyId")
            return PreKeyRecord(bytes)
        }

        override fun storePreKey(preKeyId: Int, record: PreKeyRecord) {
            bridge.putPreKey(preKeyId, record.serialize())
        }

        override fun containsPreKey(preKeyId: Int): Boolean = bridge.getPreKey(preKeyId) != null
        override fun removePreKey(preKeyId: Int) { bridge.removePreKey(preKeyId) }

        override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord {
            val bytes = bridge.getSignedPreKey(signedPreKeyId)
                ?: throw org.signal.libsignal.protocol.InvalidKeyIdException("Missing signedPreKey $signedPreKeyId")
            return SignedPreKeyRecord(bytes)
        }

        override fun loadSignedPreKeys(): List<SignedPreKeyRecord> =
            bridge.getAllSignedPreKeys().mapNotNull { runCatching { SignedPreKeyRecord(it) }.getOrNull() }

        override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) {
            bridge.putSignedPreKey(signedPreKeyId, record.serialize())
        }

        override fun containsSignedPreKey(signedPreKeyId: Int): Boolean =
            bridge.getSignedPreKey(signedPreKeyId) != null

        override fun removeSignedPreKey(signedPreKeyId: Int) { bridge.removeSignedPreKey(signedPreKeyId) }

        override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord {
            val bytes = bridge.getKyberPreKey(kyberPreKeyId)
                ?: throw org.signal.libsignal.protocol.InvalidKeyIdException("Missing kyberPreKey $kyberPreKeyId")
            return KyberPreKeyRecord(bytes)
        }

        override fun loadKyberPreKeys(): List<KyberPreKeyRecord> =
            bridge.getAllKyberPreKeys().mapNotNull { runCatching { KyberPreKeyRecord(it) }.getOrNull() }

        override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) {
            bridge.putKyberPreKey(kyberPreKeyId, record.serialize())
        }

        override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean =
            bridge.getKyberPreKey(kyberPreKeyId) != null

        override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
            bridge.markKyberPreKeyUsed(kyberPreKeyId)
        }

        override fun loadSession(address: SignalProtocolAddress): SessionRecord {
            val bytes = bridge.getSession(address.name, address.deviceId)
            return if (bytes != null) SessionRecord(bytes) else SessionRecord()
        }

        override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> {
            return addresses.map { addr ->
                val bytes = bridge.getSession(addr.name, addr.deviceId)
                    ?: throw org.signal.libsignal.protocol.NoSessionException("No session for $addr")
                SessionRecord(bytes)
            }
        }

        override fun getSubDeviceSessions(name: String): List<Int> =
            bridge.getSessionDevices(name).filter { it != DEFAULT_DEVICE_ID }

        override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) {
            bridge.putSession(address.name, address.deviceId, record.serialize())
        }

        override fun containsSession(address: SignalProtocolAddress): Boolean =
            bridge.getSession(address.name, address.deviceId) != null

        override fun deleteSession(address: SignalProtocolAddress) {
            bridge.deleteSession(address.name, address.deviceId)
        }

        override fun deleteAllSessions(name: String) {
            bridge.deleteAllSessions(name)
        }

        override fun storeSenderKey(
            sender: SignalProtocolAddress,
            distributionId: UUID,
            record: SenderKeyRecord
        ) {
            senderKeys["${sender.name}:${sender.deviceId}:$distributionId"] = record
        }

        override fun loadSenderKey(
            sender: SignalProtocolAddress,
            distributionId: UUID
        ): SenderKeyRecord? {
            return senderKeys["${sender.name}:${sender.deviceId}:$distributionId"]
        }
    }

    fun initialize(): SignalPublicPreKeyBundle = synchronized(lock) {
        val id = ensureIdentityKeyPairLocked()
        ensureRegistrationIdLocked()
        ensureLocalPreKeysLocked()
        cachedLocalIdentityKeyBase64 = Base64.encodeToString(id.publicKey.serialize(), Base64.NO_WRAP)
        buildPublicPreKeyBundleLocked().also { cachedPublicPreKeyBundle = it }
    }

    fun getCachedLocalIdentityKeyBase64(): String? = cachedLocalIdentityKeyBase64

    fun getCachedPublicPreKeyBundle(): SignalPublicPreKeyBundle? = cachedPublicPreKeyBundle

    fun getLocalIdentityKeyBase64(): String = synchronized(lock) {
        Base64.encodeToString(ensureIdentityKeyPairLocked().publicKey.serialize(), Base64.NO_WRAP)
            .also { cachedLocalIdentityKeyBase64 = it }
    }

    fun getPublicPreKeyBundle(): SignalPublicPreKeyBundle = synchronized(lock) {
        ensureLocalPreKeysLocked()
        buildPublicPreKeyBundleLocked().also { cachedPublicPreKeyBundle = it }
    }

    fun hasSession(peerKeyId: String): Boolean = synchronized(lock) {
        store.containsSession(SignalProtocolAddress(peerKeyId.trim().uppercase(), DEFAULT_DEVICE_ID))
    }

    fun getPinnedIdentityBase64(peerKeyId: String): String? = synchronized(lock) {
        bridge.getIdentity(peerKeyId.trim().uppercase())
            ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
    }

    fun approveIdentityKeyChange(peerKeyId: String, newIdentityKeyBase64: String) = synchronized(lock) {
        val norm = peerKeyId.trim().uppercase()
        val keyBytes = Base64.decode(newIdentityKeyBase64, Base64.NO_WRAP)
        IdentityKey(keyBytes, 0)
        bridge.putIdentity(norm, keyBytes, userApproved = true)
        bridge.deleteAllSessions(norm)
    }

    fun processPreKeyBundle(peerKeyId: String, bundle: SignalPublicPreKeyBundle): Result<Unit> = synchronized(lock) {
        runCatching {
            val norm = peerKeyId.trim().uppercase()
            val addr = SignalProtocolAddress(norm, bundle.deviceId)
            val peerIdentityBytes = Base64.decode(bundle.identityKeyBase64, Base64.NO_WRAP)
            val existing = bridge.getIdentity(norm)
            if (existing != null && !CryptoEngine.constantTimeEquals(existing, peerIdentityBytes)) {
                throw SecurityException("IDENTITY_KEY_CHANGED:$norm")
            }
            val peerIdentity = IdentityKey(peerIdentityBytes, 0)
            val signedPreKeyPub = ECPublicKey(Base64.decode(bundle.signedPreKeyBase64, Base64.NO_WRAP))
            val signedPreKeySig = Base64.decode(bundle.signedPreKeySignatureBase64, Base64.NO_WRAP)
            val kyberPreKeyPub = org.signal.libsignal.protocol.kem.KEMPublicKey(
                Base64.decode(bundle.kyberPreKeyBase64, Base64.NO_WRAP)
            )
            val kyberPreKeySig = Base64.decode(bundle.kyberPreKeySignatureBase64, Base64.NO_WRAP)
            val oneTimePreKeyPub = bundle.preKeyBase64?.let {
                ECPublicKey(Base64.decode(it, Base64.NO_WRAP))
            }
            val preKeyBundle = PreKeyBundle(
                bundle.registrationId,
                bundle.deviceId,
                bundle.preKeyId ?: -1,
                oneTimePreKeyPub,
                bundle.signedPreKeyId,
                signedPreKeyPub,
                signedPreKeySig,
                peerIdentity,
                bundle.kyberPreKeyId,
                kyberPreKeyPub,
                kyberPreKeySig
            )
            SessionBuilder(store, addr).process(preKeyBundle)
            if (existing == null) {
                bridge.putIdentity(norm, peerIdentityBytes, userApproved = false)
            }
        }
    }

    fun encrypt(peerKeyId: String, plaintext: ByteArray): Result<SignalCipherEnvelope> = synchronized(lock) {
        runCatching {
            val norm = peerKeyId.trim().uppercase()
            val addr = SignalProtocolAddress(norm, DEFAULT_DEVICE_ID)
            val cipher = SessionCipher(store, addr)
            val ciphertext: CiphertextMessage = cipher.encrypt(plaintext)
            SignalCipherEnvelope(
                messageType = ciphertext.type,
                bodyBase64 = Base64.encodeToString(ciphertext.serialize(), Base64.NO_WRAP),
                senderIdentityKeyBase64 = getLocalIdentityKeyBase64()
            )
        }
    }

    fun decrypt(
        peerKeyId: String,
        envelope: SignalCipherEnvelope,
        replayNonce: String? = null
    ): SignalDecryptResult = synchronized(lock) {
        val norm = peerKeyId.trim().uppercase()
        val bodyBytes = runCatching { Base64.decode(envelope.bodyBase64, Base64.NO_WRAP) }
            .getOrElse { return@synchronized SignalDecryptResult.Failure("Invalid Base64 ciphertext") }
        val replayHash = Base64.encodeToString(
            CryptoEngine.sha256Bytes(
                "$norm|${envelope.messageType}|${replayNonce.orEmpty()}|".toByteArray(Charsets.UTF_8) + bodyBytes
            ),
            Base64.NO_WRAP
        )
        if (bridge.isReplaySeen(replayHash)) {
            return@synchronized SignalDecryptResult.ReplayRejected
        }

        val senderIdBytes = runCatching { Base64.decode(envelope.senderIdentityKeyBase64, Base64.NO_WRAP) }
            .getOrElse { return@synchronized SignalDecryptResult.Failure("Invalid sender identity key") }
        val pinnedBytes = bridge.getIdentity(norm)
        if (pinnedBytes != null && !CryptoEngine.constantTimeEquals(pinnedBytes, senderIdBytes)) {
            return@synchronized SignalDecryptResult.IdentityChanged(
                peerKeyId = norm,
                expectedIdentityKeyBase64 = Base64.encodeToString(pinnedBytes, Base64.NO_WRAP),
                receivedIdentityKeyBase64 = Base64.encodeToString(senderIdBytes, Base64.NO_WRAP)
            )
        }

        val addr = SignalProtocolAddress(norm, DEFAULT_DEVICE_ID)
        val cipher = SessionCipher(store, addr)
        return@synchronized runCatching {
            val plaintext = when (envelope.messageType) {
                CiphertextMessage.PREKEY_TYPE -> {
                    val preKeyMsg = PreKeySignalMessage(bodyBytes)
                    if (pinnedBytes == null) {
                        bridge.putIdentity(norm, preKeyMsg.identityKey.serialize(), userApproved = false)
                    } else if (!CryptoEngine.constantTimeEquals(pinnedBytes, preKeyMsg.identityKey.serialize())) {
                        return@synchronized SignalDecryptResult.IdentityChanged(
                            peerKeyId = norm,
                            expectedIdentityKeyBase64 = Base64.encodeToString(pinnedBytes, Base64.NO_WRAP),
                            receivedIdentityKeyBase64 = Base64.encodeToString(
                                preKeyMsg.identityKey.serialize(),
                                Base64.NO_WRAP
                            )
                        )
                    }
                    cipher.decrypt(preKeyMsg)
                }
                CiphertextMessage.WHISPER_TYPE -> cipher.decrypt(SignalMessage(bodyBytes))
                else -> throw IllegalArgumentException("Unsupported Signal message type: ${envelope.messageType}")
            }
            bridge.markReplaySeen(replayHash)
            SignalDecryptResult.Success(plaintext)
        }.getOrElse { ex ->
            if (ex is org.signal.libsignal.protocol.DuplicateMessageException) {
                SignalDecryptResult.ReplayRejected
            } else {
                SignalDecryptResult.Failure(ex.message ?: "Decryption failed")
            }
        }
    }

    fun computeSafetyNumber(
        localKeyId: String,
        peerKeyId: String,
        peerIdentityKeyBase64: String
    ): String? = synchronized(lock) {
        runCatching {
            val localIdKey = ensureIdentityKeyPairLocked().publicKey
            val peerIdKey = IdentityKey(Base64.decode(peerIdentityKeyBase64, Base64.NO_WRAP), 0)
            val generator = NumericFingerprintGenerator(5200)
            val fp = generator.createFor(
                1,
                localKeyId.trim().uppercase().toByteArray(Charsets.UTF_8),
                localIdKey,
                peerKeyId.trim().uppercase().toByteArray(Charsets.UTF_8),
                peerIdKey
            )
            fp.displayableFingerprint.displayText.chunked(5).joinToString(" ")
        }.getOrNull()
    }

    fun wipeAll() = synchronized(lock) {
        senderKeys.clear()
        cachedLocalIdentityKeyBase64 = null
        cachedPublicPreKeyBundle = null
        bridge.clearAll()
    }

    private fun ensureIdentityKeyPairLocked(): IdentityKeyPair {
        val existing = bridge.getMeta(META_IDENTITY_KEY_PAIR)
        if (existing != null) {
            return IdentityKeyPair(existing)
        }
        val identityKeyPair = IdentityKeyPair.generate()
        bridge.putMeta(META_IDENTITY_KEY_PAIR, identityKeyPair.serialize())
        return identityKeyPair
    }

    private fun ensureRegistrationIdLocked(): Int {
        val existing = bridge.getMeta(META_REGISTRATION_ID)
        if (existing != null && existing.size == 4) {
            return ((existing[0].toInt() and 0xFF) shl 24) or
                ((existing[1].toInt() and 0xFF) shl 16) or
                ((existing[2].toInt() and 0xFF) shl 8) or
                (existing[3].toInt() and 0xFF)
        }
        val regId = KeyHelper.generateRegistrationId(false)
        val buf = byteArrayOf(
            ((regId ushr 24) and 0xFF).toByte(),
            ((regId ushr 16) and 0xFF).toByte(),
            ((regId ushr 8) and 0xFF).toByte(),
            (regId and 0xFF).toByte()
        )
        bridge.putMeta(META_REGISTRATION_ID, buf)
        return regId
    }

    private fun ensureLocalPreKeysLocked() {
        val identity = ensureIdentityKeyPairLocked()
        val now = System.currentTimeMillis()
        if (bridge.getSignedPreKey(DEFAULT_SIGNED_PREKEY_ID) == null) {
            val kp = ECKeyPair.generate()
            val sig = identity.privateKey.calculateSignature(kp.publicKey.serialize())
            val signedRec = SignedPreKeyRecord(DEFAULT_SIGNED_PREKEY_ID, now, kp, sig)
            bridge.putSignedPreKey(DEFAULT_SIGNED_PREKEY_ID, signedRec.serialize())
        }
        if (bridge.getKyberPreKey(DEFAULT_KYBER_PREKEY_ID) == null) {
            val kyberKp = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
            val sig = identity.privateKey.calculateSignature(kyberKp.publicKey.serialize())
            val kyberRec = KyberPreKeyRecord(DEFAULT_KYBER_PREKEY_ID, now, kyberKp, sig)
            bridge.putKyberPreKey(DEFAULT_KYBER_PREKEY_ID, kyberRec.serialize())
        }
        if (bridge.getPreKey(DEFAULT_ONE_TIME_PREKEY_ID) == null) {
            val preKp = ECKeyPair.generate()
            val preRec = PreKeyRecord(DEFAULT_ONE_TIME_PREKEY_ID, preKp)
            bridge.putPreKey(DEFAULT_ONE_TIME_PREKEY_ID, preRec.serialize())
        }
    }

    private fun buildPublicPreKeyBundleLocked(): SignalPublicPreKeyBundle {
        val identity = ensureIdentityKeyPairLocked()
        val regId = ensureRegistrationIdLocked()
        val signedRec = SignedPreKeyRecord(bridge.getSignedPreKey(DEFAULT_SIGNED_PREKEY_ID)!!)
        val kyberRec = KyberPreKeyRecord(bridge.getKyberPreKey(DEFAULT_KYBER_PREKEY_ID)!!)
        val oneTimeRec = bridge.getPreKey(DEFAULT_ONE_TIME_PREKEY_ID)?.let { PreKeyRecord(it) }
        return SignalPublicPreKeyBundle(
            registrationId = regId,
            deviceId = DEFAULT_DEVICE_ID,
            identityKeyBase64 = Base64.encodeToString(identity.publicKey.serialize(), Base64.NO_WRAP),
            signedPreKeyId = signedRec.id,
            signedPreKeyBase64 = Base64.encodeToString(signedRec.keyPair.publicKey.serialize(), Base64.NO_WRAP),
            signedPreKeySignatureBase64 = Base64.encodeToString(signedRec.signature, Base64.NO_WRAP),
            kyberPreKeyId = kyberRec.id,
            kyberPreKeyBase64 = Base64.encodeToString(kyberRec.keyPair.publicKey.serialize(), Base64.NO_WRAP),
            kyberPreKeySignatureBase64 = Base64.encodeToString(kyberRec.signature, Base64.NO_WRAP),
            preKeyId = oneTimeRec?.id,
            preKeyBase64 = oneTimeRec?.let { Base64.encodeToString(it.keyPair.publicKey.serialize(), Base64.NO_WRAP) }
        )
    }

    companion object {
        const val DEFAULT_DEVICE_ID = 1
        private const val DEFAULT_SIGNED_PREKEY_ID = 1
        private const val DEFAULT_KYBER_PREKEY_ID = 1
        private const val DEFAULT_ONE_TIME_PREKEY_ID = 1
        private const val META_IDENTITY_KEY_PAIR = "identity_key_pair"
        private const val META_REGISTRATION_ID = "registration_id"
    }
}
