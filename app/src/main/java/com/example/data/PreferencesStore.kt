package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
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
import org.json.JSONArray
import org.json.JSONObject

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
    val privacyProfile: PrivacyProfile = PrivacyProfile.FAST_PRIVATE,
    val operatingMode: AppOperatingMode = AppOperatingMode.STANDARD_LAN,
    val serverKind: ServerKind = ServerKind.NONE_LOCAL,
    val flagSecureEnabled: Boolean = true,
    val autoPurgeCacheOnExit: Boolean = true,
    val stripExifByDefault: Boolean = true,
    val readReceiptsEnabled: Boolean = true,
    val lanDiscoveryEnabled: Boolean = false,
    val torProxyEnabled: Boolean = false,
    val torKillSwitchEnabled: Boolean = false,
    val torProxyHost: String = "127.0.0.1",
    val torProxyPort: Int = 9050,
    val relayUrl: String = "",
    val relayTlsPinSha256: String = "",
    val hostPrivateServerEnabled: Boolean = false,
    val privateServerToken: String = "",
    val serverName: String = "PrivChat Server",
    val serverMaxClients: Int = 16,
    val serverMaxQueueMb: Int = 16,
    val serverRequireApproval: Boolean = true,
    val serverReverseTunnelUrl: String = "",
    val clientServerHost: String = "",
    val clientServerPort: Int = 0,
    val clientServerToken: String = "",
    val savedServers: List<SavedServerConfig> = emptyList(),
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
    val biometricUnlockEnabled: Boolean = false,
    val batteryNoticeDismissed: Boolean = false,
    val rootWarningDismissed: Boolean = false
) {
    val isAppLockConfigured: Boolean
        get() = lockCredentialType != LockCredentialType.NONE &&
            lockSaltBase64.isNotBlank() &&
            lockHashBase64.isNotBlank()
}

private val Context.privChatDataStoreV2 by preferencesDataStore(name = "privchat_prefs_v2")

class PreferencesStore(private val context: Context) {
    init {
        CryptoEngine.configureFallbackStorage(context.filesDir)
    }

    private object Keys {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        // Legacy plaintext keys kept ONLY for silent one-way migration cleanup
        val LEGACY_DISPLAY_NAME = stringPreferencesKey("display_name")
        val LEGACY_ABOUT_TEXT = stringPreferencesKey("about_text")
        val LEGACY_AVATAR_PATH = stringPreferencesKey("avatar_enc_path")
        val LEGACY_KEY_ID = stringPreferencesKey("key_id")
        val LEGACY_PUBLIC_KEY = stringPreferencesKey("public_key_b64")
        val LEGACY_RELAY_URL = stringPreferencesKey("relay_url")
        val LEGACY_RELAY_TLS_PIN = stringPreferencesKey("relay_tls_pin_sha256")
        val LEGACY_CLIENT_SRV_HOST = stringPreferencesKey("client_srv_host")
        val LEGACY_GLOBAL_WALLPAPER_PATH = stringPreferencesKey("global_wallpaper_enc_path")
        val LEGACY_CUSTOM_STICKER_PATHS = stringPreferencesKey("custom_sticker_paths")

        // Encrypted preference pairs (cipher + iv)
        val ENC_DISPLAY_NAME_C = stringPreferencesKey("enc_display_name_c")
        val ENC_DISPLAY_NAME_I = stringPreferencesKey("enc_display_name_i")
        val ENC_ABOUT_TEXT_C = stringPreferencesKey("enc_about_text_c")
        val ENC_ABOUT_TEXT_I = stringPreferencesKey("enc_about_text_i")
        val ENC_AVATAR_PATH_C = stringPreferencesKey("enc_avatar_path_c")
        val ENC_AVATAR_PATH_I = stringPreferencesKey("enc_avatar_path_i")
        val ENC_KEY_ID_C = stringPreferencesKey("enc_key_id_c")
        val ENC_KEY_ID_I = stringPreferencesKey("enc_key_id_i")
        val ENC_PUBLIC_KEY_C = stringPreferencesKey("enc_public_key_c")
        val ENC_PUBLIC_KEY_I = stringPreferencesKey("enc_public_key_i")
        val ENC_RELAY_URL_C = stringPreferencesKey("enc_relay_url_c")
        val ENC_RELAY_URL_I = stringPreferencesKey("enc_relay_url_i")
        val ENC_RELAY_TLS_PIN_C = stringPreferencesKey("enc_relay_tls_pin_c")
        val ENC_RELAY_TLS_PIN_I = stringPreferencesKey("enc_relay_tls_pin_i")
        val ENC_CLIENT_SRV_HOST_C = stringPreferencesKey("enc_client_srv_host_c")
        val ENC_CLIENT_SRV_HOST_I = stringPreferencesKey("enc_client_srv_host_i")
        val ENC_WALLPAPER_C = stringPreferencesKey("enc_wallpaper_c")
        val ENC_WALLPAPER_I = stringPreferencesKey("enc_wallpaper_i")
        val ENC_STICKERS_C = stringPreferencesKey("enc_stickers_c")
        val ENC_STICKERS_I = stringPreferencesKey("enc_stickers_i")
        val ENC_SAVED_SERVERS_C = stringPreferencesKey("enc_saved_servers_c")
        val ENC_SAVED_SERVERS_I = stringPreferencesKey("enc_saved_servers_i")
        val ENC_SERVER_NAME_C = stringPreferencesKey("enc_server_name_c")
        val ENC_SERVER_NAME_I = stringPreferencesKey("enc_server_name_i")
        val ENC_REVERSE_TUNNEL_C = stringPreferencesKey("enc_reverse_tunnel_c")
        val ENC_REVERSE_TUNNEL_I = stringPreferencesKey("enc_reverse_tunnel_i")

        val PRIVATE_KEY_CIPHER = stringPreferencesKey("private_key_cipher")
        val PRIVATE_KEY_IV = stringPreferencesKey("private_key_iv")
        val DB_DEK_CIPHER = stringPreferencesKey("db_dek_cipher")
        val DB_DEK_IV = stringPreferencesKey("db_dek_iv")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PRIVACY_PROFILE = stringPreferencesKey("privacy_profile")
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
        val HOST_PRIVATE_SRV = booleanPreferencesKey("host_private_server")
        val PRIVATE_SRV_TOKEN_CIPHER = stringPreferencesKey("private_srv_token_cipher")
        val PRIVATE_SRV_TOKEN_IV = stringPreferencesKey("private_srv_token_iv")
        val SERVER_MAX_CLIENTS = intPreferencesKey("server_max_clients")
        val SERVER_MAX_QUEUE_MB = intPreferencesKey("server_max_queue_mb")
        val SERVER_REQUIRE_APPROVAL = booleanPreferencesKey("server_require_approval")
        val CLIENT_SRV_PORT = intPreferencesKey("client_srv_port")
        val CLIENT_SRV_TOKEN_CIPHER = stringPreferencesKey("client_srv_token_cipher")
        val CLIENT_SRV_TOKEN_IV = stringPreferencesKey("client_srv_token_iv")
        val DEFAULT_DISAPPEARING = longPreferencesKey("default_disappearing_sec")
        val IN_APP_SOUNDS = booleanPreferencesKey("in_app_sounds")
        val SERVER_KIND = stringPreferencesKey("server_kind")
        val GLOBAL_WALLPAPER_TINT = longPreferencesKey("global_wallpaper_tint_hex")
        val SELECTED_APP_ICON = stringPreferencesKey("selected_app_icon")
        val LOCK_TYPE = stringPreferencesKey("lock_credential_type")
        val LOCK_SALT = stringPreferencesKey("lock_salt_b64")
        val LOCK_HASH = stringPreferencesKey("lock_hash_b64")
        val LOCK_ITERATIONS = intPreferencesKey("lock_iterations")
        val LOCK_FAILED_ATTEMPTS = intPreferencesKey("lock_failed_attempts")
        val LOCKOUT_UNTIL_MS = longPreferencesKey("lockout_until_ms")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_unlock_enabled")
        val BATTERY_NOTICE_DISMISSED = booleanPreferencesKey("battery_notice_dismissed")
        val ROOT_WARNING_DISMISSED = booleanPreferencesKey("root_warning_dismissed")
        val MIGRATED_ENCRYPTED_PREFS_V2 = booleanPreferencesKey("migrated_encrypted_prefs_v2")
    }

    private fun readEncrypted(
        prefs: Preferences,
        cipherKey: Preferences.Key<String>,
        ivKey: Preferences.Key<String>,
        legacyKey: Preferences.Key<String>? = null
    ): String {
        val c = prefs[cipherKey].orEmpty()
        val i = prefs[ivKey].orEmpty()
        if (c.isNotEmpty() && i.isNotEmpty()) {
            return CryptoEngine.decryptLocalString(c, i)
        }
        return if (legacyKey != null) prefs[legacyKey].orEmpty() else ""
    }

    private fun writeEncrypted(
        prefs: MutablePreferences,
        cipherKey: Preferences.Key<String>,
        ivKey: Preferences.Key<String>,
        plaintext: String,
        legacyKeyToClear: Preferences.Key<String>? = null
    ) {
        if (plaintext.isEmpty()) {
            prefs.remove(cipherKey)
            prefs.remove(ivKey)
        } else {
            val enc = CryptoEngine.encryptLocalString(plaintext)
            prefs[cipherKey] = enc.ciphertextBase64
            prefs[ivKey] = enc.ivBase64
        }
        if (legacyKeyToClear != null) {
            prefs.remove(legacyKeyToClear)
        }
    }

    val profileFlow: Flow<UserProfile> = context.privChatDataStoreV2.data.map { prefs ->
        val privateKey = readEncrypted(prefs, Keys.PRIVATE_KEY_CIPHER, Keys.PRIVATE_KEY_IV)
        val srvToken = readEncrypted(prefs, Keys.PRIVATE_SRV_TOKEN_CIPHER, Keys.PRIVATE_SRV_TOKEN_IV)
        val cliToken = readEncrypted(prefs, Keys.CLIENT_SRV_TOKEN_CIPHER, Keys.CLIENT_SRV_TOKEN_IV)

        val displayName = readEncrypted(prefs, Keys.ENC_DISPLAY_NAME_C, Keys.ENC_DISPLAY_NAME_I, Keys.LEGACY_DISPLAY_NAME)
        val aboutText = readEncrypted(prefs, Keys.ENC_ABOUT_TEXT_C, Keys.ENC_ABOUT_TEXT_I, Keys.LEGACY_ABOUT_TEXT)
        val avatarPath = readEncrypted(prefs, Keys.ENC_AVATAR_PATH_C, Keys.ENC_AVATAR_PATH_I, Keys.LEGACY_AVATAR_PATH)
        val keyId = readEncrypted(prefs, Keys.ENC_KEY_ID_C, Keys.ENC_KEY_ID_I, Keys.LEGACY_KEY_ID)
        val publicKey = readEncrypted(prefs, Keys.ENC_PUBLIC_KEY_C, Keys.ENC_PUBLIC_KEY_I, Keys.LEGACY_PUBLIC_KEY)
        val relayUrl = readEncrypted(prefs, Keys.ENC_RELAY_URL_C, Keys.ENC_RELAY_URL_I, Keys.LEGACY_RELAY_URL)
        val relayTlsPin = readEncrypted(prefs, Keys.ENC_RELAY_TLS_PIN_C, Keys.ENC_RELAY_TLS_PIN_I, Keys.LEGACY_RELAY_TLS_PIN)
        val clientSrvHost = readEncrypted(prefs, Keys.ENC_CLIENT_SRV_HOST_C, Keys.ENC_CLIENT_SRV_HOST_I, Keys.LEGACY_CLIENT_SRV_HOST)
        val wallpaperPath = readEncrypted(prefs, Keys.ENC_WALLPAPER_C, Keys.ENC_WALLPAPER_I, Keys.LEGACY_GLOBAL_WALLPAPER_PATH)
        val stickersRaw = readEncrypted(prefs, Keys.ENC_STICKERS_C, Keys.ENC_STICKERS_I, Keys.LEGACY_CUSTOM_STICKER_PATHS)
        val serversRaw = readEncrypted(prefs, Keys.ENC_SAVED_SERVERS_C, Keys.ENC_SAVED_SERVERS_I)
        val serverName = readEncrypted(prefs, Keys.ENC_SERVER_NAME_C, Keys.ENC_SERVER_NAME_I).ifBlank { "PrivChat Server" }
        val reverseTunnelUrl = readEncrypted(prefs, Keys.ENC_REVERSE_TUNNEL_C, Keys.ENC_REVERSE_TUNNEL_I)

        val themeMode = runCatching {
            AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.SYSTEM.name)
        }.getOrDefault(AppThemeMode.SYSTEM)

        val opMode = runCatching {
            AppOperatingMode.valueOf(prefs[Keys.OPERATING_MODE] ?: AppOperatingMode.STANDARD_LAN.name)
        }.getOrDefault(AppOperatingMode.STANDARD_LAN)

        val srvKind = runCatching {
            ServerKind.valueOf(prefs[Keys.SERVER_KIND] ?: ServerKind.NONE_LOCAL.name)
        }.getOrDefault(ServerKind.NONE_LOCAL)

        val privacyProfile = runCatching {
            PrivacyProfile.valueOf(
                prefs[Keys.PRIVACY_PROFILE] ?: derivePrivacyProfile(
                    opMode = opMode,
                    torEnabled = prefs[Keys.TOR_PROXY_ENABLED] ?: false,
                    torKillSwitch = prefs[Keys.TOR_KILL_SWITCH] ?: false,
                    hostServer = prefs[Keys.HOST_PRIVATE_SRV] ?: false,
                    srvKind = srvKind
                ).name
            )
        }.getOrDefault(PrivacyProfile.FAST_PRIVATE)

        val appIcon = runCatching {
            AppIconStyle.valueOf(prefs[Keys.SELECTED_APP_ICON] ?: AppIconStyle.EMERALD.name)
        }.getOrDefault(AppIconStyle.EMERALD)

        val lockType = runCatching {
            LockCredentialType.valueOf(prefs[Keys.LOCK_TYPE] ?: LockCredentialType.NONE.name)
        }.getOrDefault(LockCredentialType.NONE)

        val customStickers = stickersRaw.split("|").filter { it.isNotBlank() }
        val savedServers = decodeServers(serversRaw)

        UserProfile(
            isOnboarded = prefs[Keys.ONBOARDED] ?: false,
            displayName = displayName,
            aboutText = aboutText,
            avatarEncPath = avatarPath.takeIf { it.isNotEmpty() },
            keyId = keyId,
            publicKeyBase64 = publicKey,
            privateKeyBase64 = privateKey,
            themeMode = themeMode,
            privacyProfile = privacyProfile,
            operatingMode = opMode,
            serverKind = srvKind,
            flagSecureEnabled = prefs[Keys.FLAG_SECURE] ?: true,
            autoPurgeCacheOnExit = prefs[Keys.AUTO_PURGE_CACHE] ?: true,
            stripExifByDefault = prefs[Keys.STRIP_EXIF] ?: true,
            readReceiptsEnabled = prefs[Keys.READ_RECEIPTS] ?: true,
            lanDiscoveryEnabled = prefs[Keys.LAN_DISCOVERY] ?: false,
            torProxyEnabled = prefs[Keys.TOR_PROXY_ENABLED] ?: false,
            torKillSwitchEnabled = prefs[Keys.TOR_KILL_SWITCH] ?: false,
            torProxyHost = prefs[Keys.TOR_PROXY_HOST]?.takeIf { it.isNotBlank() } ?: "127.0.0.1",
            torProxyPort = prefs[Keys.TOR_PROXY_PORT]?.takeIf { it in 1..65535 } ?: 9050,
            relayUrl = relayUrl,
            relayTlsPinSha256 = relayTlsPin,
            hostPrivateServerEnabled = prefs[Keys.HOST_PRIVATE_SRV] ?: false,
            privateServerToken = srvToken,
            serverName = serverName,
            serverMaxClients = (prefs[Keys.SERVER_MAX_CLIENTS] ?: 16).coerceIn(1, 64),
            serverMaxQueueMb = (prefs[Keys.SERVER_MAX_QUEUE_MB] ?: 16).coerceIn(2, 64),
            serverRequireApproval = prefs[Keys.SERVER_REQUIRE_APPROVAL] ?: true,
            serverReverseTunnelUrl = reverseTunnelUrl,
            clientServerHost = clientSrvHost,
            clientServerPort = prefs[Keys.CLIENT_SRV_PORT] ?: 0,
            clientServerToken = cliToken,
            savedServers = savedServers,
            defaultDisappearingSeconds = prefs[Keys.DEFAULT_DISAPPEARING] ?: 0L,
            inAppSoundsEnabled = prefs[Keys.IN_APP_SOUNDS] ?: true,
            globalWallpaperEncPath = wallpaperPath.takeIf { it.isNotEmpty() },
            globalWallpaperTintHex = prefs[Keys.GLOBAL_WALLPAPER_TINT] ?: 0L,
            selectedAppIcon = appIcon,
            customStickerPaths = customStickers,
            lockCredentialType = lockType,
            lockSaltBase64 = prefs[Keys.LOCK_SALT].orEmpty(),
            lockHashBase64 = prefs[Keys.LOCK_HASH].orEmpty(),
            lockIterations = prefs[Keys.LOCK_ITERATIONS] ?: CryptoEngine.PBKDF2_ITERATIONS_V3,
            lockFailedAttempts = prefs[Keys.LOCK_FAILED_ATTEMPTS] ?: 0,
            lockoutUntilMs = prefs[Keys.LOCKOUT_UNTIL_MS] ?: 0L,
            biometricUnlockEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            batteryNoticeDismissed = prefs[Keys.BATTERY_NOTICE_DISMISSED] ?: false,
            rootWarningDismissed = prefs[Keys.ROOT_WARNING_DISMISSED] ?: false
        )
    }

    private fun derivePrivacyProfile(
        opMode: AppOperatingMode,
        torEnabled: Boolean,
        torKillSwitch: Boolean,
        hostServer: Boolean,
        srvKind: ServerKind
    ): PrivacyProfile {
        return when {
            torEnabled && torKillSwitch -> PrivacyProfile.MAX_PRIVACY_TOR
            hostServer || srvKind == ServerKind.PHONE_HOST || srvKind == ServerKind.CUSTOM_WSS -> PrivacyProfile.OWN_SERVER
            opMode == AppOperatingMode.STRICT_PRIVACY -> PrivacyProfile.LOCAL_ONLY
            else -> PrivacyProfile.FAST_PRIVATE
        }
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
        operatingMode: AppOperatingMode = AppOperatingMode.STANDARD_LAN,
        lockRecord: LockCredentialRecord? = null,
        biometricEnabled: Boolean = false
    ) {
        val profilePreset = if (operatingMode == AppOperatingMode.STRICT_PRIVACY) {
            PrivacyProfile.LOCAL_ONLY
        } else {
            PrivacyProfile.FAST_PRIVATE
        }
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.ONBOARDED] = true
            writeEncrypted(prefs, Keys.ENC_DISPLAY_NAME_C, Keys.ENC_DISPLAY_NAME_I, displayName.trim(), Keys.LEGACY_DISPLAY_NAME)
            writeEncrypted(prefs, Keys.ENC_ABOUT_TEXT_C, Keys.ENC_ABOUT_TEXT_I, aboutText.trim(), Keys.LEGACY_ABOUT_TEXT)
            writeEncrypted(prefs, Keys.ENC_AVATAR_PATH_C, Keys.ENC_AVATAR_PATH_I, avatarEncPath.orEmpty(), Keys.LEGACY_AVATAR_PATH)
            writeEncrypted(prefs, Keys.ENC_KEY_ID_C, Keys.ENC_KEY_ID_I, keyId, Keys.LEGACY_KEY_ID)
            writeEncrypted(prefs, Keys.ENC_PUBLIC_KEY_C, Keys.ENC_PUBLIC_KEY_I, publicKeyBase64, Keys.LEGACY_PUBLIC_KEY)
            writeEncrypted(prefs, Keys.PRIVATE_KEY_CIPHER, Keys.PRIVATE_KEY_IV, privateKeyBase64)
            writeEncrypted(prefs, Keys.PRIVATE_SRV_TOKEN_CIPHER, Keys.PRIVATE_SRV_TOKEN_IV, CryptoEngine.generateRandomToken(8))

            prefs[Keys.PRIVACY_PROFILE] = profilePreset.name
            prefs[Keys.OPERATING_MODE] = operatingMode.name
            prefs[Keys.SERVER_KIND] = ServerKind.NONE_LOCAL.name
            prefs[Keys.FLAG_SECURE] = true
            prefs[Keys.AUTO_PURGE_CACHE] = true
            prefs[Keys.STRIP_EXIF] = true
            prefs[Keys.TOR_PROXY_ENABLED] = false
            prefs[Keys.TOR_KILL_SWITCH] = false
            prefs[Keys.LAN_DISCOVERY] = (operatingMode == AppOperatingMode.STANDARD_LAN)
            prefs[Keys.MIGRATED_ENCRYPTED_PREFS_V2] = true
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

    suspend fun migrateLegacyDefaultsIfNeeded() {
        context.privChatDataStoreV2.edit { prefs ->
            if (prefs[Keys.MIGRATED_ENCRYPTED_PREFS_V2] != true) {
                prefs[Keys.MIGRATED_ENCRYPTED_PREFS_V2] = true
                // Encrypt any remaining plaintext fields in place
                prefs[Keys.LEGACY_DISPLAY_NAME]?.let { writeEncrypted(prefs, Keys.ENC_DISPLAY_NAME_C, Keys.ENC_DISPLAY_NAME_I, it, Keys.LEGACY_DISPLAY_NAME) }
                prefs[Keys.LEGACY_ABOUT_TEXT]?.let { writeEncrypted(prefs, Keys.ENC_ABOUT_TEXT_C, Keys.ENC_ABOUT_TEXT_I, it, Keys.LEGACY_ABOUT_TEXT) }
                prefs[Keys.LEGACY_AVATAR_PATH]?.let { writeEncrypted(prefs, Keys.ENC_AVATAR_PATH_C, Keys.ENC_AVATAR_PATH_I, it, Keys.LEGACY_AVATAR_PATH) }
                prefs[Keys.LEGACY_KEY_ID]?.let { writeEncrypted(prefs, Keys.ENC_KEY_ID_C, Keys.ENC_KEY_ID_I, it, Keys.LEGACY_KEY_ID) }
                prefs[Keys.LEGACY_PUBLIC_KEY]?.let { writeEncrypted(prefs, Keys.ENC_PUBLIC_KEY_C, Keys.ENC_PUBLIC_KEY_I, it, Keys.LEGACY_PUBLIC_KEY) }
                prefs[Keys.LEGACY_RELAY_URL]?.let { writeEncrypted(prefs, Keys.ENC_RELAY_URL_C, Keys.ENC_RELAY_URL_I, it, Keys.LEGACY_RELAY_URL) }
                prefs[Keys.LEGACY_RELAY_TLS_PIN]?.let { writeEncrypted(prefs, Keys.ENC_RELAY_TLS_PIN_C, Keys.ENC_RELAY_TLS_PIN_I, it, Keys.LEGACY_RELAY_TLS_PIN) }
                prefs[Keys.LEGACY_CLIENT_SRV_HOST]?.let { writeEncrypted(prefs, Keys.ENC_CLIENT_SRV_HOST_C, Keys.ENC_CLIENT_SRV_HOST_I, it, Keys.LEGACY_CLIENT_SRV_HOST) }
                prefs[Keys.LEGACY_GLOBAL_WALLPAPER_PATH]?.let { writeEncrypted(prefs, Keys.ENC_WALLPAPER_C, Keys.ENC_WALLPAPER_I, it, Keys.LEGACY_GLOBAL_WALLPAPER_PATH) }
                prefs[Keys.LEGACY_CUSTOM_STICKER_PATHS]?.let { writeEncrypted(prefs, Keys.ENC_STICKERS_C, Keys.ENC_STICKERS_I, it, Keys.LEGACY_CUSTOM_STICKER_PATHS) }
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
            writeEncrypted(prefs, Keys.ENC_DISPLAY_NAME_C, Keys.ENC_DISPLAY_NAME_I, displayName.trim(), Keys.LEGACY_DISPLAY_NAME)
            writeEncrypted(prefs, Keys.ENC_ABOUT_TEXT_C, Keys.ENC_ABOUT_TEXT_I, aboutText.trim(), Keys.LEGACY_ABOUT_TEXT)
            if (avatarEncPath != null) {
                writeEncrypted(prefs, Keys.ENC_AVATAR_PATH_C, Keys.ENC_AVATAR_PATH_I, avatarEncPath, Keys.LEGACY_AVATAR_PATH)
            }
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.privChatDataStoreV2.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setPrivacyProfile(profile: PrivacyProfile) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.PRIVACY_PROFILE] = profile.name
            when (profile) {
                PrivacyProfile.FAST_PRIVATE -> {
                    prefs[Keys.OPERATING_MODE] = AppOperatingMode.STANDARD_LAN.name
                    prefs[Keys.TOR_PROXY_ENABLED] = false
                    prefs[Keys.TOR_KILL_SWITCH] = false
                    prefs[Keys.LAN_DISCOVERY] = true
                }
                PrivacyProfile.MAX_PRIVACY_TOR -> {
                    prefs[Keys.OPERATING_MODE] = AppOperatingMode.STRICT_PRIVACY.name
                    prefs[Keys.TOR_PROXY_ENABLED] = true
                    prefs[Keys.TOR_KILL_SWITCH] = true
                    prefs[Keys.LAN_DISCOVERY] = false
                    prefs[Keys.HOST_PRIVATE_SRV] = false
                }
                PrivacyProfile.LOCAL_ONLY -> {
                    prefs[Keys.OPERATING_MODE] = AppOperatingMode.STRICT_PRIVACY.name
                    prefs[Keys.TOR_PROXY_ENABLED] = false
                    prefs[Keys.TOR_KILL_SWITCH] = false
                    prefs[Keys.LAN_DISCOVERY] = true
                    prefs[Keys.HOST_PRIVATE_SRV] = false
                    prefs[Keys.SERVER_KIND] = ServerKind.NONE_LOCAL.name
                }
                PrivacyProfile.OWN_SERVER -> {
                    prefs[Keys.OPERATING_MODE] = AppOperatingMode.STANDARD_LAN.name
                    prefs[Keys.TOR_PROXY_ENABLED] = false
                    prefs[Keys.TOR_KILL_SWITCH] = false
                    prefs[Keys.LAN_DISCOVERY] = false
                }
            }
        }
    }

    suspend fun setOperatingMode(mode: AppOperatingMode) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.OPERATING_MODE] = mode.name
            prefs[Keys.TOR_KILL_SWITCH] = false
            prefs[Keys.LAN_DISCOVERY] = (mode == AppOperatingMode.STANDARD_LAN)
            if (mode == AppOperatingMode.STRICT_PRIVACY) {
                prefs[Keys.HOST_PRIVATE_SRV] = false
                prefs[Keys.PRIVACY_PROFILE] = PrivacyProfile.LOCAL_ONLY.name
            } else {
                prefs[Keys.PRIVACY_PROFILE] = PrivacyProfile.FAST_PRIVATE.name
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
            if (enabled && killSwitch) {
                prefs[Keys.PRIVACY_PROFILE] = PrivacyProfile.MAX_PRIVACY_TOR.name
            }
        }
    }

    suspend fun setRelayConfig(url: String, tlsPinSha256: String) {
        context.privChatDataStoreV2.edit { prefs ->
            writeEncrypted(prefs, Keys.ENC_RELAY_URL_C, Keys.ENC_RELAY_URL_I, url.trim(), Keys.LEGACY_RELAY_URL)
            writeEncrypted(prefs, Keys.ENC_RELAY_TLS_PIN_C, Keys.ENC_RELAY_TLS_PIN_I, tlsPinSha256.trim(), Keys.LEGACY_RELAY_TLS_PIN)
            prefs[Keys.SERVER_KIND] = if (url.isBlank()) ServerKind.NONE_LOCAL.name else ServerKind.CUSTOM_WSS.name
        }
    }

    suspend fun setRelayUrl(url: String) {
        context.privChatDataStoreV2.edit { prefs ->
            writeEncrypted(prefs, Keys.ENC_RELAY_URL_C, Keys.ENC_RELAY_URL_I, url.trim(), Keys.LEGACY_RELAY_URL)
        }
    }

    suspend fun setHostPrivateServer(enabled: Boolean) {
        context.privChatDataStoreV2.edit { prefs ->
            prefs[Keys.HOST_PRIVATE_SRV] = enabled
            if (enabled) {
                prefs[Keys.SERVER_KIND] = ServerKind.PHONE_HOST.name
                prefs[Keys.PRIVACY_PROFILE] = PrivacyProfile.OWN_SERVER.name
            }
        }
    }

    suspend fun updateOwnServerSettings(
        serverName: String,
        maxClients: Int,
        maxQueueMb: Int,
        requireApproval: Boolean,
        reverseTunnelUrl: String
    ) {
        context.privChatDataStoreV2.edit { prefs ->
            writeEncrypted(prefs, Keys.ENC_SERVER_NAME_C, Keys.ENC_SERVER_NAME_I, serverName.trim().ifBlank { "PrivChat Server" })
            prefs[Keys.SERVER_MAX_CLIENTS] = maxClients.coerceIn(1, 64)
            prefs[Keys.SERVER_MAX_QUEUE_MB] = maxQueueMb.coerceIn(2, 64)
            prefs[Keys.SERVER_REQUIRE_APPROVAL] = requireApproval
            writeEncrypted(prefs, Keys.ENC_REVERSE_TUNNEL_C, Keys.ENC_REVERSE_TUNNEL_I, reverseTunnelUrl.trim())
        }
    }

    suspend fun regeneratePrivateServerToken(): String {
        val fresh = CryptoEngine.generateRandomToken(8)
        context.privChatDataStoreV2.edit { prefs ->
            writeEncrypted(prefs, Keys.PRIVATE_SRV_TOKEN_CIPHER, Keys.PRIVATE_SRV_TOKEN_IV, fresh)
        }
        return fresh
    }

    suspend fun setClientPrivateServer(host: String, port: Int, token: String) {
        context.privChatDataStoreV2.edit { prefs ->
            writeEncrypted(prefs, Keys.ENC_CLIENT_SRV_HOST_C, Keys.ENC_CLIENT_SRV_HOST_I, host.trim(), Keys.LEGACY_CLIENT_SRV_HOST)
            prefs[Keys.CLIENT_SRV_PORT] = port
            writeEncrypted(prefs, Keys.CLIENT_SRV_TOKEN_CIPHER, Keys.CLIENT_SRV_TOKEN_IV, token.trim())
        }
    }

    suspend fun upsertSavedServer(server: SavedServerConfig) {
        context.privChatDataStoreV2.edit { prefs ->
            val current = decodeServers(readEncrypted(prefs, Keys.ENC_SAVED_SERVERS_C, Keys.ENC_SAVED_SERVERS_I))
            val updated = (listOf(server) + current.filterNot { it.id == server.id }).take(25)
            writeEncrypted(prefs, Keys.ENC_SAVED_SERVERS_C, Keys.ENC_SAVED_SERVERS_I, encodeServers(updated))
        }
    }

    suspend fun removeSavedServer(serverId: String) {
        context.privChatDataStoreV2.edit { prefs ->
            val current = decodeServers(readEncrypted(prefs, Keys.ENC_SAVED_SERVERS_C, Keys.ENC_SAVED_SERVERS_I))
            val updated = current.filterNot { it.id == serverId }
            writeEncrypted(prefs, Keys.ENC_SAVED_SERVERS_C, Keys.ENC_SAVED_SERVERS_I, encodeServers(updated))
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
        context.privChatDataStoreV2.edit { prefs ->
            writeEncrypted(prefs, Keys.ENC_WALLPAPER_C, Keys.ENC_WALLPAPER_I, encPath.orEmpty(), Keys.LEGACY_GLOBAL_WALLPAPER_PATH)
            prefs[Keys.GLOBAL_WALLPAPER_TINT] = tintHex
        }
    }

    suspend fun setSelectedAppIcon(style: AppIconStyle) {
        context.privChatDataStoreV2.edit { it[Keys.SELECTED_APP_ICON] = style.name }
    }

    suspend fun addCustomStickerPath(encPath: String) {
        context.privChatDataStoreV2.edit { prefs ->
            val current = readEncrypted(prefs, Keys.ENC_STICKERS_C, Keys.ENC_STICKERS_I, Keys.LEGACY_CUSTOM_STICKER_PATHS)
                .split("|")
                .filter { it.isNotBlank() }
            val updated = (listOf(encPath) + current.filterNot { it == encPath }).take(30)
            writeEncrypted(prefs, Keys.ENC_STICKERS_C, Keys.ENC_STICKERS_I, updated.joinToString("|"), Keys.LEGACY_CUSTOM_STICKER_PATHS)
        }
    }

    suspend fun dismissBatteryNotice() {
        context.privChatDataStoreV2.edit { it[Keys.BATTERY_NOTICE_DISMISSED] = true }
    }

    suspend fun dismissRootWarning() {
        context.privChatDataStoreV2.edit { it[Keys.ROOT_WARNING_DISMISSED] = true }
    }

    suspend fun clearAll() {
        context.privChatDataStoreV2.edit { it.clear() }
    }

    private fun encodeServers(list: List<SavedServerConfig>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("label", s.label)
                    put("type", s.type.name)
                    put("host", s.host)
                    put("port", s.port)
                    put("url", s.url)
                    put("token", s.token)
                    put("tlsPinSha256", s.tlsPinSha256)
                    put("reverseTunnelUrl", s.reverseTunnelUrl)
                    put("trusted", s.trusted)
                    if (s.lastRttMs != null) put("lastRttMs", s.lastRttMs)
                    if (s.lastReachable != null) put("lastReachable", s.lastReachable)
                    put("lastCheckedAt", s.lastCheckedAt)
                    put("lastError", s.lastError)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeServers(raw: String): List<SavedServerConfig> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val type = runCatching {
                        SavedServerType.valueOf(o.optString("type", SavedServerType.FRIEND_SERVER.name))
                    }.getOrDefault(SavedServerType.FRIEND_SERVER)
                    add(
                        SavedServerConfig(
                            id = o.optString("id"),
                            label = o.optString("label"),
                            type = type,
                            host = o.optString("host"),
                            port = o.optInt("port", 9443),
                            url = o.optString("url"),
                            token = o.optString("token"),
                            tlsPinSha256 = o.optString("tlsPinSha256"),
                            reverseTunnelUrl = o.optString("reverseTunnelUrl"),
                            trusted = o.optBoolean("trusted", true),
                            lastRttMs = if (o.has("lastRttMs")) o.optLong("lastRttMs") else null,
                            lastReachable = if (o.has("lastReachable")) o.optBoolean("lastReachable") else null,
                            lastCheckedAt = o.optLong("lastCheckedAt", 0L),
                            lastError = o.optString("lastError")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
