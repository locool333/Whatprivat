package com.example.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val ciphertextBase64: String,
    val ivBase64: String
)

data class IdentityKeyMaterial(
    val keyId: String,
    val publicKeyBase64: String,
    val privateKeyBase64: String
)

enum class KeystoreHardwareTier {
    STRONGBOX,
    TEE,
    SOFTWARE_KEYSTORE,
    JVM_TEST_FALLBACK
}

object CryptoEngine {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val VAULT_KEY_ALIAS = "privchat_vault_master_key_v2"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    const val PBKDF2_ITERATIONS_V3 = 210_000
    private const val PBKDF2_ITERATIONS_LEGACY_V2 = 120_000
    private const val EC_CURVE = "secp256r1"
    private const val STREAM_MAGIC = 0x50564332 // "PVC2"
    private const val STREAM_CHUNK_SIZE = 65_536
    private val secureRandom = SecureRandom()

    @Volatile
    private var cachedMasterKey: SecretKey? = null

    @Volatile
    private var jvmFallbackKey: SecretKey? = null

    @Volatile
    private var wrappedFallbackFile: File? = null

    fun configureFallbackStorage(filesDir: File) {
        wrappedFallbackFile = File(filesDir, ".pv_wrap_v1.bin")
    }

    fun clearRuntimeKeyCache() {
        cachedMasterKey = null
    }

    fun generateRandomBytes(length: Int): ByteArray {
        require(length > 0) { "Length must be positive" }
        return ByteArray(length).also { secureRandom.nextBytes(it) }
    }

    fun wipeBytes(bytes: ByteArray?) {
        if (bytes != null) {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    fun generateIdentityKeyMaterial(): IdentityKeyMaterial {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
        val kp: KeyPair = kpg.generateKeyPair()
        val pubBytes = kp.public.encoded
        val privBytes = kp.private.encoded
        val keyId = deriveKeyId(pubBytes)
        val result = IdentityKeyMaterial(
            keyId = keyId,
            publicKeyBase64 = Base64.encodeToString(pubBytes, Base64.NO_WRAP),
            privateKeyBase64 = Base64.encodeToString(privBytes, Base64.NO_WRAP)
        )
        wipeBytes(privBytes)
        return result
    }

    fun generateRandomToken(byteLength: Int = 12): String {
        val bytes = generateRandomBytes(byteLength)
        val token = bytes.joinToString("") { "%02X".format(it) }.chunked(4).joinToString("-")
        wipeBytes(bytes)
        return token
    }

    fun deriveKeyId(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        val hex = digest.take(6).joinToString("") { "%02X".format(it) }
        return "PV-${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}"
    }

    fun verifyKeyIdBinding(claimedKeyId: String, publicKeyBase64: String): Boolean {
        if (claimedKeyId.isBlank() || publicKeyBase64.isBlank()) return false
        return runCatching {
            val pubBytes = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
            val expected = deriveKeyId(pubBytes)
            constantTimeEquals(claimedKeyId.trim().uppercase(), expected)
        }.getOrDefault(false)
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8)
        )
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun sha256Bytes(input: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(input)

    fun sha256Hex(input: String): String {
        val digest = sha256Bytes(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hmacSha256Hex(key: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun getKeystoreHardwareTier(): KeystoreHardwareTier {
        return runCatching {
            val key = getOrCreateVaultMasterKey()
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (!ks.containsAlias(VAULT_KEY_ALIAS)) return@runCatching KeystoreHardwareTier.JVM_TEST_FALLBACK
            val factory = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
            val keyInfo = factory.getKeySpec(key, KeyInfo::class.java) as? KeyInfo
                ?: return@runCatching KeystoreHardwareTier.SOFTWARE_KEYSTORE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (keyInfo.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeystoreHardwareTier.STRONGBOX
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeystoreHardwareTier.TEE
                    else -> KeystoreHardwareTier.SOFTWARE_KEYSTORE
                }
            } else {
                @Suppress("DEPRECATION")
                if (keyInfo.isInsideSecureHardware) KeystoreHardwareTier.TEE
                else KeystoreHardwareTier.SOFTWARE_KEYSTORE
            }
        }.getOrDefault(KeystoreHardwareTier.JVM_TEST_FALLBACK)
    }

    fun getOrCreateVaultMasterKey(): SecretKey {
        cachedMasterKey?.let { return it }
        synchronized(this) {
            cachedMasterKey?.let { return it }
            val resolved = runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                val existing = ks.getKey(VAULT_KEY_ALIAS, null) as? SecretKey
                if (existing != null) return@runCatching existing
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val strongBoxKey = runCatching {
                        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                        kg.init(
                            KeyGenParameterSpec.Builder(
                                VAULT_KEY_ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                            )
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .setKeySize(256)
                                .setIsStrongBoxBacked(true)
                                .build()
                        )
                        kg.generateKey()
                    }.getOrNull()
                    if (strongBoxKey != null) return@runCatching strongBoxKey
                }
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    VAULT_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGen.init(spec)
                keyGen.generateKey()
            }.getOrElse {
                loadOrCreateWrappedSoftwareKey()
            }
            cachedMasterKey = resolved
            return resolved
        }
    }

    private fun loadOrCreateWrappedSoftwareKey(): SecretKey {
        jvmFallbackKey?.let { return it }
        val file = wrappedFallbackFile
        if (file != null) {
            val deviceBindingPass = "${Build.BOARD}|${Build.BRAND}|${Build.DEVICE}|${Build.FINGERPRINT}|${file.absolutePath}"
            if (file.exists()) {
                val raw = runCatching { file.readBytes() }.getOrNull()
                val unwrapped = raw?.let { decryptWithPassphrase(it, deviceBindingPass) }
                if (unwrapped != null && unwrapped.size == 32) {
                    return SecretKeySpec(unwrapped, "AES").also { jvmFallbackKey = it }
                }
            }
            val fresh = generateRandomBytes(32)
            val sealed = encryptWithPassphrase(fresh, deviceBindingPass)
            runCatching {
                file.parentFile?.mkdirs()
                file.writeBytes(sealed)
            }
            val key = SecretKeySpec(fresh, "AES")
            wipeBytes(fresh)
            jvmFallbackKey = key
            return key
        }
        return SecretKeySpec(generateRandomBytes(32), "AES").also { jvmFallbackKey = it }
    }

    fun cryptographicEraseVaultKeys() {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(VAULT_KEY_ALIAS)) {
                ks.deleteEntry(VAULT_KEY_ALIAS)
            }
        }
        synchronized(this) {
            cachedMasterKey = null
            jvmFallbackKey = null
            runCatching {
                val f = wrappedFallbackFile
                if (f != null && f.exists()) {
                    f.writeBytes(ByteArray(f.length().toInt().coerceIn(32, 4096)))
                    f.delete()
                }
            }
        }
    }

    fun rotateVaultMasterKey(): SecretKey {
        cryptographicEraseVaultKeys()
        return getOrCreateVaultMasterKey()
    }

    fun wrapDatabaseDek(rawDek: ByteArray): EncryptedPayload {
        require(rawDek.size == 32) { "Database DEK must be 32 bytes" }
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateVaultMasterKey())
        val wrapped = cipher.doFinal(rawDek)
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(wrapped, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        )
    }

    fun unwrapDatabaseDek(ciphertextBase64: String, ivBase64: String): ByteArray? {
        if (ciphertextBase64.isBlank() || ivBase64.isBlank()) return null
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateVaultMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val dek = cipher.doFinal(Base64.decode(ciphertextBase64, Base64.NO_WRAP))
            if (dek.size == 32) dek else {
                wipeBytes(dek)
                null
            }
        }.getOrNull()
    }

    fun deriveCredentialHash(
        secret: String,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS_V3
    ): String {
        val chars = secret.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            val derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            val b64 = Base64.encodeToString(derived, Base64.NO_WRAP)
            wipeBytes(derived)
            b64
        } finally {
            spec.clearPassword()
            Arrays.fill(chars, '\u0000')
        }
    }

    fun verifyCredentialHash(
        secret: String,
        saltBase64: String,
        expectedHashBase64: String,
        iterations: Int = PBKDF2_ITERATIONS_V3
    ): Boolean {
        if (secret.isEmpty() || saltBase64.isBlank() || expectedHashBase64.isBlank()) return false
        return runCatching {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val expected = Base64.decode(expectedHashBase64, Base64.NO_WRAP)
            val actualB64 = deriveCredentialHash(secret, salt, iterations)
            val actual = Base64.decode(actualB64, Base64.NO_WRAP)
            val match = constantTimeEquals(actual, expected)
            wipeBytes(actual)
            wipeBytes(expected)
            match
        }.getOrDefault(false)
    }

    fun encryptLocalString(plaintext: String): EncryptedPayload {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateVaultMasterKey())
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        )
    }

    fun decryptLocalString(ciphertextBase64: String, ivBase64: String): String {
        if (ciphertextBase64.isEmpty() || ivBase64.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateVaultMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(Base64.decode(ciphertextBase64, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun encryptLocalBytes(plainBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateVaultMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    fun decryptLocalBytes(envelope: ByteArray): ByteArray {
        if (envelope.size < 14) return ByteArray(0)
        val ivLen = envelope[0].toInt() and 0xFF
        if (ivLen <= 0 || 1 + ivLen >= envelope.size) return ByteArray(0)
        val iv = envelope.copyOfRange(1, 1 + ivLen)
        val ciphertext = envelope.copyOfRange(1 + ivLen, envelope.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateVaultMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    /**
     * Streaming AEAD encryption for large media files (64 KB blocks, O(1) RAM).
     * Wraps a fresh 256-bit file key under VaultMasterKey so keystore rotation invalidates files.
     */
    fun encryptStreamLocal(input: InputStream, output: OutputStream): Long {
        val fileDek = generateRandomBytes(32)
        val fileKey = SecretKeySpec(fileDek, "AES")
        val masterCipher = Cipher.getInstance(AES_GCM)
        masterCipher.init(Cipher.ENCRYPT_MODE, getOrCreateVaultMasterKey())
        val masterIv = masterCipher.iv
        val wrappedDek = masterCipher.doFinal(fileDek)
        wipeBytes(fileDek)

        val header = ByteBuffer.allocate(4 + 1 + masterIv.size + 2 + wrappedDek.size)
            .putInt(STREAM_MAGIC)
            .put(masterIv.size.toByte())
            .put(masterIv)
            .putShort(wrappedDek.size.toShort())
            .put(wrappedDek)
            .array()
        output.write(header)

        val buf = ByteArray(STREAM_CHUNK_SIZE)
        var totalPlainBytes = 0L
        var chunkIndex = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            totalPlainBytes += read
            val iv = generateRandomBytes(GCM_IV_BYTES)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, fileKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val aad = ByteBuffer.allocate(8).putLong(chunkIndex++).array()
            cipher.updateAAD(aad)
            val ct = cipher.doFinal(buf, 0, read)
            val lenBuf = ByteBuffer.allocate(1 + iv.size + 4)
                .put(iv.size.toByte())
                .put(iv)
                .putInt(ct.size)
                .array()
            output.write(lenBuf)
            output.write(ct)
        }
        wipeBytes(buf)
        output.flush()
        return totalPlainBytes
    }

    fun isStreamingEnvelope(firstFourBytes: ByteArray): Boolean {
        if (firstFourBytes.size < 4) return false
        return ByteBuffer.wrap(firstFourBytes, 0, 4).int == STREAM_MAGIC
    }

    fun decryptStreamLocal(input: InputStream, output: OutputStream): Boolean {
        val magicBytes = ByteArray(4)
        if (readExact(input, magicBytes) != 4) return false
        val magic = ByteBuffer.wrap(magicBytes).int
        if (magic != STREAM_MAGIC) return false

        val masterIvLen = input.read()
        if (masterIvLen <= 0 || masterIvLen > 32) return false
        val masterIv = ByteArray(masterIvLen)
        if (readExact(input, masterIv) != masterIvLen) return false

        val dekLenBytes = ByteArray(2)
        if (readExact(input, dekLenBytes) != 2) return false
        val wrappedDekLen = ByteBuffer.wrap(dekLenBytes).short.toInt() and 0xFFFF
        if (wrappedDekLen <= 0 || wrappedDekLen > 512) return false
        val wrappedDek = ByteArray(wrappedDekLen)
        if (readExact(input, wrappedDek) != wrappedDekLen) return false

        val masterCipher = Cipher.getInstance(AES_GCM)
        masterCipher.init(Cipher.DECRYPT_MODE, getOrCreateVaultMasterKey(), GCMParameterSpec(GCM_TAG_BITS, masterIv))
        val fileDek = masterCipher.doFinal(wrappedDek)
        val fileKey = SecretKeySpec(fileDek, "AES")
        wipeBytes(fileDek)

        var chunkIndex = 0L
        while (true) {
            val ivLen = input.read()
            if (ivLen == -1) break
            if (ivLen <= 0 || ivLen > 32) return false
            val iv = ByteArray(ivLen)
            if (readExact(input, iv) != ivLen) return false
            val ctLenBytes = ByteArray(4)
            if (readExact(input, ctLenBytes) != 4) return false
            val ctLen = ByteBuffer.wrap(ctLenBytes).int
            if (ctLen <= 0 || ctLen > STREAM_CHUNK_SIZE + 1024) return false
            val ct = ByteArray(ctLen)
            if (readExact(input, ct) != ctLen) return false
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, fileKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val aad = ByteBuffer.allocate(8).putLong(chunkIndex++).array()
            cipher.updateAAD(aad)
            val plain = cipher.doFinal(ct)
            output.write(plain)
        }
        output.flush()
        return true
    }

    private fun readExact(input: InputStream, dst: ByteArray): Int {
        var total = 0
        while (total < dst.size) {
            val n = input.read(dst, total, dst.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    fun encryptWithPassphrase(plainBytes: ByteArray, passphrase: String): ByteArray {
        val salt = generateRandomBytes(16)
        val iv = generateRandomBytes(GCM_IV_BYTES)
        val key = derivePassphraseKey(passphrase, salt, PBKDF2_ITERATIONS_V3)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainBytes)
        val magic = byteArrayOf('P'.code.toByte(), 'V'.code.toByte(), 'B'.code.toByte(), '3'.code.toByte())
        return ByteArray(magic.size + salt.size + iv.size + ciphertext.size).apply {
            System.arraycopy(magic, 0, this, 0, magic.size)
            System.arraycopy(salt, 0, this, magic.size, salt.size)
            System.arraycopy(iv, 0, this, magic.size + salt.size, iv.size)
            System.arraycopy(ciphertext, 0, this, magic.size + salt.size + iv.size, ciphertext.size)
        }
    }

    fun decryptWithPassphrase(envelope: ByteArray, passphrase: String): ByteArray? {
        if (envelope.size < 4 + 16 + GCM_IV_BYTES + 16) return null
        val isMagicPrefix = envelope[0] == 'P'.code.toByte() &&
            envelope[1] == 'V'.code.toByte() &&
            envelope[2] == 'B'.code.toByte()
        if (!isMagicPrefix) return null
        val iterations = when (envelope[3]) {
            '3'.code.toByte() -> PBKDF2_ITERATIONS_V3
            '2'.code.toByte() -> PBKDF2_ITERATIONS_LEGACY_V2
            else -> return null
        }
        return runCatching {
            val salt = envelope.copyOfRange(4, 20)
            val iv = envelope.copyOfRange(20, 20 + GCM_IV_BYTES)
            val ciphertext = envelope.copyOfRange(20 + GCM_IV_BYTES, envelope.size)
            val key = derivePassphraseKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        }.getOrNull()
    }

    private fun derivePassphraseKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKey {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val derived = factory.generateSecret(spec).encoded
            SecretKeySpec(derived, "AES")
        } finally {
            spec.clearPassword()
            Arrays.fill(chars, '\u0000')
        }
    }

    fun deriveSharedAesKey(privateKeyBase64: String, peerPublicKeyBase64: String): SecretKey {
        val kf = KeyFactory.getInstance("EC")
        val priv: PrivateKey = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(privateKeyBase64, Base64.NO_WRAP)))
        val pub: PublicKey = kf.generatePublic(X509EncodedKeySpec(Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(priv)
        ka.doPhase(pub, true)
        val rawSecret = ka.generateSecret()
        val derived = hkdfSha256(
            ikm = rawSecret,
            salt = "PrivChat-E2EE-v2".toByteArray(Charsets.UTF_8),
            info = "AES-256-GCM-Session".toByteArray(Charsets.UTF_8),
            length = 32
        )
        wipeBytes(rawSecret)
        return SecretKeySpec(derived, "AES")
    }

    fun deriveEphemeralTransportKey(sharedSecret: ByteArray, saltInfo: String): SecretKey {
        val derived = hkdfSha256(
            ikm = sharedSecret,
            salt = "PrivChat-Transport-v3".toByteArray(Charsets.UTF_8),
            info = saltInfo.toByteArray(Charsets.UTF_8),
            length = 32
        )
        return SecretKeySpec(derived, "AES")
    }

    fun encryptBytesWithKey(key: SecretKey, plainBytes: ByteArray, aad: ByteArray? = null): ByteArray {
        val iv = generateRandomBytes(GCM_IV_BYTES)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
        val ct = cipher.doFinal(plainBytes)
        return ByteArray(1 + iv.size + ct.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ct, 0, this, 1 + iv.size, ct.size)
        }
    }

    fun decryptBytesWithKey(key: SecretKey, packet: ByteArray, aad: ByteArray? = null): ByteArray? {
        if (packet.size < 14) return null
        val ivLen = packet[0].toInt() and 0xFF
        if (ivLen <= 0 || 1 + ivLen >= packet.size) return null
        return runCatching {
            val iv = packet.copyOfRange(1, 1 + ivLen)
            val ct = packet.copyOfRange(1 + ivLen, packet.size)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
            cipher.doFinal(ct)
        }.getOrNull()
    }

    fun encryptWithKey(key: SecretKey, plainBytes: ByteArray): EncryptedPayload {
        val iv = generateRandomBytes(GCM_IV_BYTES)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainBytes)
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    fun decryptWithKey(key: SecretKey, ciphertextBase64: String, ivBase64: String): ByteArray {
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun computeSafetyNumber(myPublicKeyBase64: String, peerPublicKeyBase64: String): String {
        val ordered = listOf(myPublicKeyBase64, peerPublicKeyBase64).sorted()
        val combined = "${ordered[0]}|${ordered[1]}".toByteArray(Charsets.UTF_8)
        val md = MessageDigest.getInstance("SHA-256")
        var block = md.digest(combined)
        val digits = StringBuilder()
        var round = 0
        while (digits.length < 60) {
            var i = 0
            while (i + 4 <= block.size && digits.length < 60) {
                val value = ((block[i].toInt() and 0x7F) shl 24) or
                    ((block[i + 1].toInt() and 0xFF) shl 16) or
                    ((block[i + 2].toInt() and 0xFF) shl 8) or
                    (block[i + 3].toInt() and 0xFF)
                digits.append("%05d".format(value % 100000))
                i += 4
            }
            round++
            block = md.digest(block + byteArrayOf(round.toByte()))
        }
        return digits.substring(0, 60).chunked(5).joinToString(" ")
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val output = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, output, offset, copyLen)
            offset += copyLen
            counter++
        }
        wipeBytes(prk)
        return output
    }
}
