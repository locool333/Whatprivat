package com.example.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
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
    private val secureRandom = SecureRandom()

    @Volatile
    private var jvmFallbackKey: SecretKey? = null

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

    /**
     * Prevents Key-ID spoofing: verifies that a claimed sender Key-ID cryptographically
     * matches the SHA-256 fingerprint of the supplied X.509 EC public key.
     */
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
        return runCatching {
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
            jvmFallbackKey ?: synchronized(this) {
                jvmFallbackKey ?: SecretKeySpec(generateRandomBytes(32), "AES").also { jvmFallbackKey = it }
            }
        }
    }

    /**
     * Performs cryptographic erasure of the vault master key in AndroidKeyStore.
     * Note: Deleting the wrapping key renders all AES-256-GCM wrapped DEKs and vault blobs
     * cryptographically unreadable, though physical flash storage wear-leveling prevents
     * guaranteeing deterministic overwrite of historical flash blocks.
     */
    fun cryptographicEraseVaultKeys() {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(VAULT_KEY_ALIAS)) {
                ks.deleteEntry(VAULT_KEY_ALIAS)
            }
        }
        synchronized(this) {
            jvmFallbackKey = null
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

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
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
