package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.crypto.AppLockManager
import com.example.crypto.CryptoEngine
import com.example.crypto.LockCredentialRecord
import com.example.crypto.LockCredentialType
import com.example.util.AppIconStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class AppThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class AppOperatingMode {
    STRICT_PRIVACY,
    STANDARD_LAN
}

enum class ServerKind {
    NONE_LOCAL,
    PHONE_HOST,
    CUSTOM_WSS
}

data class UserProfile(
    val isOnboarded: Boolean = false,
    val displayName: String = "",
    val aboutText: String = "",
    val avatarEncPath: String? = null,
    val keyId: String = "",
    val publicKeyBase64: String = "",
    val privateKeyBase64: String = "",
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val operatingMode: AppOperatingMode = AppOperatingMode.STRICT_PRIVACY,
    val serverKind: ServerKind = ServerKind.NONE_LOCAL,
    val flagSecureEnabled: Boolean = true,
    val autoPurgeCacheOnExit: Boolean = true,
    val stripExifByDefault: Boolean = true,
    val readReceiptsEnabled: Boolean = true,
    val lanDiscoveryEnabled: Boolean = false,
    val torProxyEnabled: Boolean = false,
    val torKillSwitchEnabled: Boolean = true,
    val torProxyHost: String = "127.0.0.1",
    val torProxyPort: Int = 9050,
    val relayUrl: String = "",
    val relayTlsPinSha256: String = "",
    val hostPrivateServerEnabled: Boolean = false,
    val privateServerToken: String = "",
    val clientServerHost: String = "",
    val clientServerPort: Int = 0,
    val clientServerToken: String = "",
    val defaultDisappearingSeconds: Long = 0L,
    val inAppSoundsEnabled: Boolean = true,
    val globalWallpaperEncPath: String? = null,
    val globalWallpaperTintHex: Long = 0L,
    val selectedAppIcon: AppIconStyle = AppIconStyle.EMERALD,
    val customStickerPaths: List<String> = emptyList(),
    val lockCredentialType: LockCredentialType = LockCredentialType.NONE,
    val lockSaltBase64: String = "",
    val lockHashBase64: String = "",
    val lockIterations: Int = CryptoEngine.PBKDF2_ITERATIONS_V3,
    val lockFailedAttempts: Int = 0,
    val lockoutUntilMs: Long = 0L,
    val biometricUnlockEnabled: Boolean = false
) {
    val isAppLockConfigured: Boolean
        get() = lockCredentialType != LockCredentialType.NONE &&
            lockSaltBase64.isNotBlank() &&
            lockHashBase64.isNotBlank()
}

private val Context.privChatDataStoreV2 by preferencesDataStore(name = "privchat_prefs_v2")

class PreferencesStore(private val context: Context) {
    private object Keys {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val ABOUT_TEXT = stringPreferencesKey("about_text")
        val AVATAR_PATH = stringPreferencesKey("avatar_enc_path")
        val KEY_ID = stringPreferencesKey("key_id")
        val PUBLIC_KEY = stringPreferencesKey("public_key_b64")
        val PRIVATE_KEY_CIPHER = stringPreferencesKey("private_key_cipher")
        val PRIVATE_KEY_IV = stringPreferencesKey("private_key_iv")
        val DB_DEK_CIPHER = stringPreferencesKey("db_dek_cipher")
        val DB_DEK_IV = stringPreferencesKey("db_dek_iv")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val OPERATING_MODE = stringPreferencesKey("operating_mode")
        val FLAG_SECURE = booleanPreferencesKey("flag_secure_enabled")
        val AUTO_PURGE_CACHE = booleanPreferencesKey("auto_purge_cache")
        val STRIP_EXIF = booleanPreferencesKey("strip_exif_default")
        val READ_RECEIPTS = booleanPreferencesKey("read_receipts")
        val LAN_DISCOVERY = booleanPreferencesKey("lan_discovery")
        val TOR_PROXY_ENABLED = booleanPreferencesKey("tor_proxy_enabled")
        val TOR_KILL_SWITCH = booleanPreferencesKey("tor_kill_switch_enabled")
        val TOR_PROXY_HOST = stringPreferencesKey("tor_proxy_host")
        val TOR_PROXY_PORT = intPreferencesKey("tor_proxy_port")
        val RELAY_URL = stringPreferencesKey("relay_url")
        val RELAY_TLS_PIN = stringPreferencesKey("relay_tls_pin_sha256")
        val HOST_PRIVATE_SRV = booleanPreferencesKey("host_private_server")
        val PRIVATE_SRV_TOKEN_CIPHER = stringPreferencesKey("private_srv_token_cipher")
        val PRIVATE_SRV_TOKEN_IV = stringPreferencesKey("private_srv_token_iv")
        val CLIENT_SRV_HOST = stringPreferencesKey("client_srv_host")
        val CLIENT_SRV_PORT = intPreferencesKey("client_srv_port")
        val CLIENT_SRV_TOKEN_CIPHER = stringPreferencesKey("client_srv_token_cipher")
        val CLIENT_SRV_TOKEN_IV = stringPreferencesKey("client_srv_token_iv")
        val DEFAULT_DISAPPEARING = longPreferencesKey("default_disappearing_sec")
        val IN_APP_SOUNDS = booleanPreferencesKey("in_app_sounds")
        val SERVER_KIND = stringPreferencesKey("server_kind")
        val GLOBAL_WALLPAPER_PATH = stringPreferencesKey("global_wallpaper_enc_path")
        val GLOBAL_WALLPAPER_TINT = longPreferencesKey("global_wallpaper_tint_hex")
        val SELECTED_APP_ICON = stringPreferencesKey("selected_app_icon")
        val CUSTOM_STICKER_PATHS = stringPreferencesKey("custom_sticker_paths")
        val LOCK_TYPE = stringPreferencesKey("lock_credential_type")
        val LOCK_SALT = stringPreferencesKey("lock_salt_b64")
        val LOCK_HASH = stringPreferencesKey("lock_hash_b64")
        val LOCK_ITERATIONS = intPreferencesKey("lock_iterations")
        val LOCK_FAILED_ATTEMPTS = intPreferencesKey("lock_failed_attempts")
        val LOCKOUT_UNTIL_MS = longPreferencesKey("lockout_until_ms")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_unlock_enabled")
    }

    val profileFlow: Flow<UserProfile> = context.privChatDataStoreV2.data.map { prefs ->
        val privCipher = prefs[Keys.PRIVATE_KEY_CIPHER].orEmpty()
        val privIv = prefs[Keys.PRIVATE_KEY_IV].orEmpty()
        val privateKey = if (privCipher.isNotEmpty() && privIv.isNotEmpty()) {
            CryptoEngine.decryptLocalString(privCipher, privIv)
        } else ""

        val srvTokCipher = prefs[Keys.PRIVATE_SRV_TOKEN_CIPHER].orEmpty()
        val srvTokIv = prefs[Keys.PRIVATE_SRV_TOKEN_IV].orEmpty()
        val srvToken = if (srvTokCipher.isNotEmpty() && srvTokIv.isNotEmpty()) {
            CryptoEngine.decryptLocalString(srvTokCipher, srvTokIv)
        } else ""

        val cliTokCipher = prefs[Keys.CLIENT_SRV_TOKEN_CIPHER].orEmpty()
        val cliTokIv = prefs[Keys.CLIENT_SRV_TOKEN_IV].orEmpty()
        val cliToken = if (cliTokCipher.isNotEmpty() && cliTokIv.isNotEmpty()) {
            CryptoEngine.decryptLocalString(cliTokCipher, cliTokIv)
        } else ""

        val themeMode = runCatching {
            AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.SYSTEM.name)
        }.getOrDefault(AppThemeMode.SYSTEM)

        val opMode = runCatching {
            AppOperatingMode.valueOf(prefs[Keys.OPERATING_MODE] ?: AppOperatingMode.STRICT_PRIVACY.name)
        }.getOrDefault(AppOperatingMode.STRICT_PRIVACY)

        val srvKind = runCatching {
            ServerKind.valueOf(prefs[Keys.SERVER_KIND] ?: ServerKind.NONE_LOCAL.name)
        }.getOrDefault(ServerKind.NONE_LOCAL)

        val appIcon = runCatching {
            AppIconStyle.valueOf(prefs[Keys.SELECTED_APP_ICON] ?: AppIconStyle.EMERALD.name)
        }.getOrDefault(AppIconStyle.EMERALD)

        val lockType = runCatching {
            LockCredentialType.valueOf(prefs[Keys.LOCK_TYPE] ?: LockCredentialType.NONE.name)
        }.getOrDefault(LockCredentialType.NONE)

        val customStickers = prefs[Keys.CUSTOM_STICKER_PATHS]
            .orEmpty()
            .split("|")
            .filter { it.isNotBlank() }

        UserProfile(
            isOnboarded = prefs[Keys.ONBOARDED] ?: false,
            displayName = prefs[Keys.DISPLAY_NAME].orEmpty(),
            aboutText = prefs[Keys.ABOUT_TEXT].orEmpty(),
            avatarEncPath = prefs[Keys.AVATAR_PATH]?.takeIf { it.isNotEmpty() },
            keyId = prefs[Keys.KEY_ID].orEmpty(),
            publicKeyBase64 = prefs[Keys.PUBLIC_KEY].orEmpty(),
            privateKeyBase64 = privateKey,
            themeMode = themeMode,
            operatingMode = opMode,
            serverKind = srvKind,
            flagSecureEnabled = prefs[Keys.FLAG_SECURE] ?: true,
            autoPurgeCacheOnExit = prefs[Keys.AUTO_PURGE_CACHE] ?: true,
            stripExifByDefault = prefs[Keys.STRIP_EXIF] ?: true,
            readReceiptsEnabled = prefs[Keys.READ_RECEIPTS] ?: true,
            lanDiscoveryEnabled = prefs[Keys.LAN_DISCOVERY] ?: (opMode == AppOperatingMode.STANDARD_LAN),
            torProxyEnabled = prefs[Keys.TOR_PROXY_ENABLED] ?: false,
            torKillSwitchEnabled = prefs[Keys.TOR_KILL_SWITCH] ?: true,
            torProxyHost = prefs[Keys.TOR_PROXY_HOST]?.takeIf { it.isNotBlank() } ?: "127.0.0.1",
            torProxyPort = prefs[Keys.TOR_PROXY_PORT]?.takeIf { it in 1..65535 } ?: 9050,
            relayUrl = prefs[Keys.RELAY_URL].orEmpty(),
            relayTlsPinSha256 = prefs[Keys.RELAY_TLS_PIN].orEmpty(),
            hostPrivateServerEnabled = prefs[Keys.HOST_PRIVATE_SRV] ?: false,
            privateServerToken = srvToken,
            clientServerHost = prefs[Keys.CLIENT_SRV_HOST].orEmpty(),
            clientServerPort = prefs[Keys.CLIENT_SRV_PORT] ?: 0,
            clientServerToken = cliToken,
            defaultDisappearingSeconds = prefs[Keys.DEFAULT_DISAPPEARING] ?: 0L,
            inAppSoundsEnabled = prefs[Keys.IN_APP_SOUNDS] ?: true,
            globalWallpaperEncPath = prefs[Keys.GLOBAL_WALLPAPER_PATH]?.takeIf { it.isNotEmpty() },
            globalWallpaperTintHex = prefs[Keys.GLOBAL_WALLPAPER_TINT] ?: 0L,
            selectedAppIcon = appIcon,
            customStickerPaths = customStickers,
            lockCredentialType = lockType,
            lockSaltBase64 = prefs[Keys.LOCK_SALT].orEmpty(),
            lockHashBase64 = prefs[Keys.LOCK_HASH].orEmpty(),
            lockIterations = prefs[Keys.LOCK_ITERATIONS] ?: CryptoEngine.PBKDF2_ITERATIONS_V3,
            lockFailedAttempts = prefs[Keys.LOCK_FAILED_ATTEMPTS] ?: 0,
            lockoutUntilMs = prefs[Keys.LOCKOUT_UNTIL_MS] ?: 0L,
            biometricUnlockEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false
        )
    }

    suspend fun getProfileSnapshot(): UserProfile = profileFlow.first()

    suspend fun getOrCreateDatabaseDek(): ByteArray {
        val prefs = context.privChatDataStoreV2.data.first()
        val cipher = prefs[Keys.DB_DEK_CIPHER].orEmpty()
        val iv = prefs[Keys.DB_DEK_IV].orEmpty()
        if (cipher.isNotBlank() && iv.isNotBlank()) {
            CryptoEngine.unwrapDatabaseDek(cipher, iv)?.let { return it }
        }
        val freshDek = CryptoEngine.generateRandomBytes(32)
        val wrapped = CryptoEngine.wrapDatabaseDek(freshDek)
        context.privChatDataStoreV2.edit { p ->
            p[Keys.DB_DEK_CIPHER] = wrapped.ciphertextBase64
            p[Keys.DB_DEK_IV] = wrapped.ivBase64
        }
        return freshDek
    }

    suspend fun saveNewIdentity(
        displayName: String,
        aboutText: String,
        avatarEncPath: String?,
        keyId: String,
        publicKeyBase64: String,
        privateKeyBase64: String,
        operatingMode: AppOperatingMode = AppOperatingMode.STRICT_PRIVACY,
        lockRecord: LockCredentialRecord? = null,
        biometricEnabled: Boolean = false
    ) {
        val encPriv = CryptoEngine.encryptLocalString(privateKeyBase64)
        val initialSrvToken = CryptoEngine.encryptLocalString(CryptoEngine.generateRandomToken(8))
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.ONBOARDED] = true
            prefs[Keys.DISPLAY_NAME] = displayName.trim()
            prefs[Keys.ABOUT_TEXT] = aboutText.trim()
            prefs[Keys.AVATAR_PATH] = avatarEncPath.orEmpty()
            prefs[Keys.KEY_ID] = keyId
            prefs[Keys.PUBLIC_KEY] = publicKeyBase64
            prefs[Keys.PRIVATE_KEY_CIPHER] = encPriv.ciphertextBase64
            prefs[Keys.PRIVATE_KEY_IV] = encPriv.ivBase64
            prefs[Keys.OPERATING_MODE] = operatingMode.name
            prefs[Keys.SERVER_KIND] = ServerKind.NONE_LOCAL.name
            prefs[Keys.FLAG_SECURE] = true
            prefs[Keys.AUTO_PURGE_CACHE] = true
            prefs[Keys.STRIP_EXIF] = true
            prefs[Keys.TOR_KILL_SWITCH] = true
            prefs[Keys.LAN_DISCOVERY] = (operatingMode == AppOperatingMode.STANDARD_LAN)
            prefs[Keys.PRIVATE_SRV_TOKEN_CIPHER] = initialSrvToken.ciphertextBase64
            prefs[Keys.PRIVATE_SRV_TOKEN_IV] = initialSrvToken.ivBase64
            if (lockRecord != null) {
                prefs[Keys.LOCK_TYPE] = lockRecord.type.name
                prefs[Keys.LOCK_SALT] = lockRecord.saltBase64
                prefs[Keys.LOCK_HASH] = lockRecord.hashBase64
                prefs[Keys.LOCK_ITERATIONS] = lockRecord.iterations
                prefs[Keys.LOCK_FAILED_ATTEMPTS] = 0
                prefs[Keys.LOCKOUT_UNTIL_MS] = 0L
                prefs[Keys.BIOMETRIC_ENABLED] = biometricEnabled
            }
        }
    }

    suspend fun saveAppLockCredential(record: LockCredentialRecord, biometricEnabled: Boolean) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.LOCK_TYPE] = record.type.name
            prefs[Keys.LOCK_SALT] = record.saltBase64
            prefs[Keys.LOCK_HASH] = record.hashBase64
            prefs[Keys.LOCK_ITERATIONS] = record.iterations
            prefs[Keys.LOCK_FAILED_ATTEMPTS] = 0
            prefs[Keys.LOCKOUT_UNTIL_MS] = 0L
            prefs[Keys.BIOMETRIC_ENABLED] = biometricEnabled
        }
    }

    suspend fun setBiometricUnlockEnabled(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun recordAppLockFailure(): Long {
        var lockoutUntil = 0L
        context.privChatDataStoreV2.edit { prefs ->
            val attempts = (prefs[Keys.LOCK_FAILED_ATTEMPTS] ?: 0) + 1
            val duration = AppLockManager.computeLockoutDurationMs(attempts)
            lockoutUntil = if (duration > 0L) System.currentTimeMillis() + duration else 0L
            prefs[Keys.LOCK_FAILED_ATTEMPTS] = attempts
            prefs[Keys.LOCKOUT_UNTIL_MS] = lockoutUntil
        }
        return lockoutUntil
    }

    suspend fun resetAppLockFailures() {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.LOCK_FAILED_ATTEMPTS] = 0
            prefs[Keys.LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun updateProfileDetails(displayName: String, aboutText: String, avatarEncPath: String?) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim()
            prefs[Keys.ABOUT_TEXT] = aboutText.trim()
            if (avatarEncPath != null) prefs[Keys.AVATAR_PATH] = avatarEncPath
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.privChatDataStoreV2.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setOperatingMode(mode: AppOperatingMode) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.OPERATING_MODE] = mode.name
            if (mode == AppOperatingMode.STRICT_PRIVACY) {
                prefs[Keys.FLAG_SECURE] = true
                prefs[Keys.AUTO_PURGE_CACHE] = true
                prefs[Keys.TOR_KILL_SWITCH] = true
                prefs[Keys.LAN_DISCOVERY] = false
                prefs[Keys.HOST_PRIVATE_SRV] = false
            } else {
                prefs[Keys.LAN_DISCOVERY] = true
            }
        }
    }

    suspend fun setFlagSecure(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.FLAG_SECURE] = enabled }
    }

    suspend fun setAutoPurgeCache(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.AUTO_PURGE_CACHE] = enabled }
    }

    suspend fun setStripExifByDefault(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.STRIP_EXIF] = enabled }
    }

    suspend fun setReadReceipts(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.READ_RECEIPTS] = enabled }
    }

    suspend fun setLanDiscovery(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.LAN_DISCOVERY] = enabled }
    }

    suspend fun setTorConfig(enabled: Boolean, killSwitch: Boolean, host: String, port: Int) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.TOR_PROXY_ENABLED] = enabled
            prefs[Keys.TOR_KILL_SWITCH] = killSwitch
            prefs[Keys.TOR_PROXY_HOST] = host.trim().ifBlank { "127.0.0.1" }
            prefs[Keys.TOR_PROXY_PORT] = port.takeIf { it in 1..65535 } ?: 9050
        }
    }

    suspend fun setRelayConfig(url: String, tlsPinSha256: String) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.RELAY_URL] = url.trim()
            prefs[Keys.RELAY_TLS_PIN] = tlsPinSha256.trim()
            prefs[Keys.SERVER_KIND] = if (url.isBlank()) ServerKind.NONE_LOCAL.name else ServerKind.CUSTOM_WSS.name
        }
    }

    suspend fun setRelayUrl(url: String) {
        context.privChatDataStoreV2.edit { it[Keys.RELAY_URL] = url.trim() }
    }

    suspend fun setHostPrivateServer(enabled: Boolean) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.HOST_PRIVATE_SRV] = enabled
            if (enabled) prefs[Keys.SERVER_KIND] = ServerKind.PHONE_HOST.name
        }
    }

    suspend fun regeneratePrivateServerToken(): String {
        val fresh = CryptoEngine.generateRandomToken(8)
        val enc = CryptoEngine.encryptLocalString(fresh)
        context.privChatDataStoreV2.edit {
            it[Keys.PRIVATE_SRV_TOKEN_CIPHER] = enc.ciphertextBase64
            it[Keys.PRIVATE_SRV_TOKEN_IV] = enc.ivBase64
        }
        return fresh
    }

    suspend fun setClientPrivateServer(host: String, port: Int, token: String) {
        val encTok = if (token.isNotBlank()) CryptoEngine.encryptLocalString(token.trim()) else null
        context.privChatDataStoreV2.edit {
            it[Keys.CLIENT_SRV_HOST] = host.trim()
            it[Keys.CLIENT_SRV_PORT] = port
            it[Keys.CLIENT_SRV_TOKEN_CIPHER] = encTok?.ciphertextBase64.orEmpty()
            it[Keys.CLIENT_SRV_TOKEN_IV] = encTok?.ivBase64.orEmpty()
        }
    }

    suspend fun setDefaultDisappearingSeconds(seconds: Long) {
        context.privChatDataStoreV2.edit { it[Keys.DEFAULT_DISAPPEARING] = seconds }
    }

    suspend fun setInAppSounds(enabled: Boolean) {
        context.privChatDataStoreV2.edit { it[Keys.IN_APP_SOUNDS] = enabled }
    }

    suspend fun setServerKind(kind: ServerKind) {
        context.privChatDataStoreV2.edit { it[Keys.SERVER_KIND] = kind.name }
    }

    suspend fun setGlobalWallpaper(encPath: String?, tintHex: Long) {
        context.privChatDataStoreV2.edit {
            it[Keys.GLOBAL_WALLPAPER_PATH] = encPath.orEmpty()
            it[Keys.GLOBAL_WALLPAPER_TINT] = tintHex
        }
    }

    suspend fun setSelectedAppIcon(style: AppIconStyle) {
        context.privChatDataStoreV2.edit { it[Keys.SELECTED_APP_ICON] = style.name }
    }

    suspend fun addCustomStickerPath(encPath: String) {
        context.privChatDataStoreV2.edit { prefs ->
            val current = prefs[Keys.CUSTOM_STICKER_PATHS].orEmpty()
                .split("|")
                .filter { it.isNotBlank() }
            val updated = (listOf(encPath) + current.filterNot { it == encPath }).take(30)
            prefs[Keys.CUSTOM_STICKER_PATHS] = updated.joinToString("|")
        }
    }

    suspend fun clearAll() {
        context.privChatDataStoreV2.edit { it.clear() }
    }
}
