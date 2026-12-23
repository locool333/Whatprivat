package com.example.crypto

import android.content.Context
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

enum class LockCredentialType {
    NONE,
    PIN_6,
    PASSPHRASE
}

data class LockCredentialRecord(
    val type: LockCredentialType,
    val saltBase64: String,
    val hashBase64: String,
    val iterations: Int = CryptoEngine.PBKDF2_ITERATIONS_V3
)

object AppLockManager {
    const val MIN_PASSPHRASE_LENGTH = 10
    const val PIN_LENGTH = 6

    fun validateCredential(secret: String, type: LockCredentialType): Boolean {
        return when (type) {
            LockCredentialType.NONE -> false
            LockCredentialType.PIN_6 -> secret.length == PIN_LENGTH && secret.all { it in '0'..'9' }
            LockCredentialType.PASSPHRASE -> secret.length >= MIN_PASSPHRASE_LENGTH
        }
    }

    fun createCredentialRecord(secret: String, type: LockCredentialType): LockCredentialRecord {
        require(validateCredential(secret, type)) {
            if (type == LockCredentialType.PIN_6) "PIN must be exactly 6 digits"
            else "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val salt = CryptoEngine.generateRandomBytes(32)
        val hashB64 = CryptoEngine.deriveCredentialHash(secret, salt, CryptoEngine.PBKDF2_ITERATIONS_V3)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        CryptoEngine.wipeBytes(salt)
        return LockCredentialRecord(
            type = type,
            saltBase64 = saltB64,
            hashBase64 = hashB64,
            iterations = CryptoEngine.PBKDF2_ITERATIONS_V3
        )
    }

    fun verifyCredential(
        secret: String,
        saltBase64: String,
        expectedHashBase64: String,
        iterations: Int = CryptoEngine.PBKDF2_ITERATIONS_V3
    ): Boolean {
        return CryptoEngine.verifyCredentialHash(secret, saltBase64, expectedHashBase64, iterations)
    }

    fun computeLockoutDurationMs(failedAttempts: Int): Long {
        return when {
            failedAttempts < 5 -> 0L
            failedAttempts == 5 -> 30_000L
            failedAttempts == 6 -> 60_000L
            failedAttempts == 7 -> 300_000L
            else -> 900_000L
        }
    }

    fun remainingLockoutSeconds(lockoutUntilMs: Long, nowMs: Long = System.currentTimeMillis()): Long {
        val diff = lockoutUntilMs - nowMs
        return if (diff > 0L) (diff + 999L) / 1000L else 0L
    }

    fun canUseStrongBiometric(context: Context): Boolean {
        return runCatching {
            val mgr = BiometricManager.from(context)
            mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED
                    ) {
                        onError(errString.toString())
                    }
                }

                override fun onAuthenticationFailed() = Unit
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText(negativeButtonText)
            .build()
        runCatching {
            prompt.authenticate(promptInfo)
        }.onFailure { err ->
            onError(err.localizedMessage ?: "Biometric prompt unavailable")
        }
    }
}
