package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.crypto.AppLockManager
import com.example.crypto.LockCredentialType
import com.example.data.AppOperatingMode
import com.example.data.AppThemeMode
import com.example.data.ServerKind
import com.example.network.RelayConnectionState
import com.example.network.RelayUrlValidationResult
import com.example.network.TorNetworkGuard
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.components.SelfHostedRelaySheet
import com.example.ui.components.WallpaperPickerDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme
import com.example.util.AppIconStyle

@Composable
fun SettingsScreen(
    viewModel: PrivChatViewModel,
    onBack: () -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenPrivacyProof: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val relayState by viewModel.relayState.collectAsStateWithLifecycle()
    val relayError by viewModel.relayError.collectAsStateWithLifecycle()
    val isRelayActive by viewModel.isRelayActive.collectAsStateWithLifecycle()
    val torProxyReachable by viewModel.torProxyReachable.collectAsStateWithLifecycle()
    val vaultSize by viewModel.vaultSizeBytes.collectAsStateWithLifecycle()
    val cacheSize by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val canBiometric = remember(context) { AppLockManager.canUseStrongBiometric(context) }

    var showEditProfile by remember { mutableStateOf(false) }
    var showModeDialog by remember { mutableStateOf(false) }
    var showServerKindDialog by remember { mutableStateOf(false) }
    var showRelaySheet by remember { mutableStateOf(false) }
    var showAppLockDialog by remember { mutableStateOf(false) }
    var showWallpaperDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showNetworkDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingImportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var showLangDialog by remember { mutableStateOf(false) }
    var showWipeDialog by remember { mutableStateOf(false) }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes != null) pendingImportBytes = bytes
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageMetrics()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 4.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
                }
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = 20.sp,
                    color = colors.textPrimary
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        }

        // Profile header
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditProfile = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                EncryptedAvatar(
                    encPath = profile.avatarEncPath,
                    mediaVault = viewModel.mediaVault,
                    name = profile.displayName,
                    size = 62.dp
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(profile.displayName, style = MaterialTheme.typography.titleLarge, fontSize = 19.sp, color = colors.textPrimary)
                    Text(profile.aboutText, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 1)
                    Text(
                        text = profile.keyId,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = WaGreenAccent
                    )
                }
                IconButton(onClick = onOpenMyQr) {
                    Icon(Icons.Rounded.QrCode2, stringResource(R.string.cd_qr_code), tint = WaGreenAccent)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        }

        item {
            SettingsRow(
                icon = Icons.Rounded.VerifiedUser,
                title = stringResource(R.string.privacy_proof_row_title),
                subtitle = stringResource(R.string.privacy_proof_row_sub),
                iconTint = WaGreenAccent,
                modifier = Modifier.testTag("settings_privacy_proof_row"),
                onClick = onOpenPrivacyProof
            )
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            // Operating Mode (Strict Privacy vs Standard LAN/Relay)
            SettingsRow(
                icon = if (profile.operatingMode == AppOperatingMode.STRICT_PRIVACY) Icons.Rounded.Shield else Icons.Rounded.PhoneAndroid,
                title = stringResource(R.string.mode_section_title),
                subtitle = if (profile.operatingMode == AppOperatingMode.STRICT_PRIVACY) {
                    stringResource(R.string.mode_local_title)
                } else {
                    stringResource(R.string.mode_private_title)
                },
                iconTint = WaGreenAccent,
                onClick = { showModeDialog = true }
            )

            // App Lock Credential
            SettingsRow(
                icon = Icons.Rounded.Key,
                title = stringResource(R.string.settings_app_lock_title),
                subtitle = when (profile.lockCredentialType) {
                    LockCredentialType.PIN_6 -> stringResource(R.string.app_lock_pin_label)
                    LockCredentialType.PASSPHRASE -> stringResource(R.string.app_lock_passphrase_label)
                    LockCredentialType.NONE -> stringResource(R.string.app_lock_not_configured)
                },
                iconTint = WaGreenAccent,
                modifier = Modifier.testTag("settings_app_lock_row"),
                onClick = { showAppLockDialog = true }
            )

            if (canBiometric && profile.isAppLockConfigured) {
                SettingsRow(
                    icon = Icons.Rounded.Fingerprint,
                    title = stringResource(R.string.app_lock_biometric_toggle),
                    subtitle = stringResource(R.string.app_lock_biometric_sub),
                    trailing = {
                        Switch(
                            checked = profile.biometricUnlockEnabled,
                            onCheckedChange = { viewModel.setBiometricUnlockEnabled(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                        )
                    },
                    onClick = { viewModel.setBiometricUnlockEnabled(!profile.biometricUnlockEnabled) }
                )
            }

            if (profile.isAppLockConfigured) {
                SettingsRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.app_lock_now_menu),
                    subtitle = stringResource(R.string.app_lock_subtitle),
                    onClick = { viewModel.lockAppNow() }
                )
            }

            // Tor SOCKS5 & Self-Hosted Relay Sheet
            SettingsRow(
                icon = Icons.Rounded.Security,
                title = stringResource(R.string.relay_sheet_title),
                subtitle = when {
                    profile.torProxyEnabled && profile.torKillSwitchEnabled -> stringResource(R.string.tor_status_active_killswitch)
                    profile.torProxyEnabled -> stringResource(R.string.tor_proxy_title)
                    isRelayActive -> stringResource(R.string.relay_status_connected)
                    profile.relayUrl.isNotBlank() -> profile.relayUrl
                    else -> stringResource(R.string.relay_status_disconnected)
                },
                iconTint = if (profile.torProxyEnabled || isRelayActive) WaGreenAccent else colors.textSecondary,
                modifier = Modifier.testTag("settings_tor_relay_row"),
                onClick = { showRelaySheet = true }
            )

            SettingsRow(
                icon = Icons.Rounded.Router,
                title = stringResource(R.string.server_kind_label),
                subtitle = when (profile.serverKind) {
                    ServerKind.NONE_LOCAL -> stringResource(R.string.server_kind_local)
                    ServerKind.PHONE_HOST -> stringResource(R.string.server_kind_phone)
                    ServerKind.CUSTOM_WSS -> stringResource(R.string.server_kind_wss)
                },
                onClick = { showServerKindDialog = true }
            )

            SettingsRow(
                icon = Icons.Rounded.Router,
                title = stringResource(R.string.settings_network_title),
                subtitle = when (relayState) {
                    RelayConnectionState.CONNECTED -> stringResource(R.string.relay_status_connected)
                    RelayConnectionState.CONNECTING -> stringResource(R.string.relay_status_connecting)
                    RelayConnectionState.BLOCKED_BY_KILL_SWITCH -> stringResource(R.string.relay_blocked_kill_switch)
                    RelayConnectionState.ERROR -> stringResource(R.string.server_status_error)
                    RelayConnectionState.DISCONNECTED -> stringResource(R.string.relay_status_disconnected)
                },
                onClick = { showNetworkDialog = true }
            )

            SettingsRow(
                icon = Icons.Rounded.Image,
                title = stringResource(R.string.strip_exif_title),
                subtitle = stringResource(R.string.strip_exif_sub),
                trailing = {
                    Switch(
                        checked = profile.stripExifByDefault,
                        onCheckedChange = { viewModel.setStripExifByDefault(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                    )
                },
                onClick = { viewModel.setStripExifByDefault(!profile.stripExifByDefault) }
            )

            SettingsRow(
                icon = Icons.Rounded.Screenshot,
                title = stringResource(R.string.flag_secure_title),
                subtitle = stringResource(R.string.flag_secure_sub),
                trailing = {
                    Switch(
                        checked = profile.flagSecureEnabled,
                        onCheckedChange = { viewModel.setFlagSecure(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                    )
                },
                onClick = { viewModel.setFlagSecure(!profile.flagSecureEnabled) }
            )

            SettingsRow(
                icon = Icons.Rounded.AutoDelete,
                title = stringResource(R.string.auto_purge_cache_title),
                subtitle = stringResource(R.string.auto_purge_cache_sub),
                trailing = {
                    Switch(
                        checked = profile.autoPurgeCacheOnExit,
                        onCheckedChange = { viewModel.setAutoPurgeCache(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                    )
                },
                onClick = { viewModel.setAutoPurgeCache(!profile.autoPurgeCacheOnExit) }
            )

            SettingsRow(
                icon = Icons.Rounded.Lock,
                title = stringResource(R.string.settings_privacy_title),
                subtitle = stringResource(R.string.read_receipts),
                trailing = {
                    Switch(
                        checked = profile.readReceiptsEnabled,
                        onCheckedChange = { viewModel.setReadReceipts(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                    )
                },
                onClick = { viewModel.setReadReceipts(!profile.readReceiptsEnabled) }
            )

            SettingsRow(
                icon = Icons.Rounded.Wallpaper,
                title = stringResource(R.string.settings_wallpaper_title),
                subtitle = stringResource(R.string.settings_wallpaper_sub),
                onClick = { showWallpaperDialog = true }
            )

            SettingsRow(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.settings_chats_title),
                subtitle = when (profile.themeMode) {
                    AppThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                    AppThemeMode.LIGHT -> stringResource(R.string.theme_light)
                    AppThemeMode.DARK -> stringResource(R.string.theme_dark)
                },
                onClick = { showThemeDialog = true }
            )

            // 6-Style Custom App Icon Switcher
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_icon_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 16.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Text(
                    text = stringResource(R.string.app_icon_section_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    items(AppIconStyle.entries) { style ->
                        val isSelected = profile.selectedAppIcon == style
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(72.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    viewModel.setSelectedAppIcon(style)
                                    Toast.makeText(context, R.string.app_icon_updated, Toast.LENGTH_SHORT).show()
                                }
                                .padding(vertical = 4.dp)
                                .testTag("app_icon_${style.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Brush.linearGradient(listOf(style.bgStartColor, style.bgEndColor)))
                                        .then(
                                            if (isSelected) Modifier.border(2.5.dp, WaGreenAccent, RoundedCornerShape(16.dp))
                                            else Modifier
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = stringResource(style.labelRes),
                                        tint = style.fgTintColor,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(WaGreenAccent)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(style.labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) WaGreenAccent else colors.textSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }
                }
            }

            SettingsRow(
                icon = Icons.Rounded.Save,
                title = stringResource(R.string.export_backup),
                subtitle = "PBKDF2-210k + AES-256-GCM (.pvenc)",
                onClick = { showExportDialog = true }
            )
            SettingsRow(
                icon = Icons.Rounded.Download,
                title = stringResource(R.string.backup_import),
                subtitle = "PBKDF2-210k + AES-256-GCM (.pvenc)",
                onClick = { importBackupLauncher.launch(arrayOf("*/*")) }
            )
            SettingsRow(
                icon = Icons.Rounded.Storage,
                title = stringResource(R.string.vault_size_label),
                subtitle = FormatUtils.formatBytes(vaultSize),
                onClick = { viewModel.refreshStorageMetrics() }
            )
            SettingsRow(
                icon = Icons.Rounded.CleaningServices,
                title = stringResource(R.string.clear_cache),
                subtitle = FormatUtils.formatBytes(cacheSize),
                onClick = {
                    viewModel.clearTempCache()
                    Toast.makeText(context, R.string.cache_cleared, Toast.LENGTH_SHORT).show()
                }
            )
            SettingsRow(
                icon = Icons.Rounded.Language,
                title = stringResource(R.string.settings_language_title),
                subtitle = stringResource(R.string.settings_language_sub),
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        runCatching { context.startActivity(intent) }.onFailure { showLangDialog = true }
                    } else {
                        showLangDialog = true
                    }
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
            SettingsRow(
                icon = Icons.Rounded.DeleteForever,
                title = stringResource(R.string.wipe_data_title),
                subtitle = stringResource(R.string.wipe_data_sub),
                iconTint = MaterialTheme.colorScheme.error,
                onClick = { showWipeDialog = true }
            )
        }
    }

    if (showModeDialog) {
        AlertDialog(
            onDismissRequest = { showModeDialog = false },
            title = { Text(stringResource(R.string.mode_section_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(AppOperatingMode.STRICT_PRIVACY, R.string.mode_local_title, R.string.mode_local_sub),
                        Triple(AppOperatingMode.STANDARD_LAN, R.string.mode_private_title, R.string.mode_private_sub)
                    ).forEach { (mode, titleRes, subRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setOperatingMode(mode); showModeDialog = false }
                                .padding(vertical = 6.dp)
                        ) {
                            RadioButton(
                                selected = profile.operatingMode == mode,
                                onClick = { viewModel.setOperatingMode(mode); showModeDialog = false },
                                colors = RadioButtonDefaults.colors(selectedColor = WaGreenAccent)
                            )
                            Column {
                                Text(stringResource(titleRes), fontWeight = FontWeight.SemiBold)
                                Text(stringResource(subRes), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showAppLockDialog) {
        var selectedType by remember {
            mutableStateOf(
                if (profile.lockCredentialType == LockCredentialType.PASSPHRASE) LockCredentialType.PASSPHRASE
                else LockCredentialType.PIN_6
            )
        }
        var secret by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var bioOn by remember { mutableStateOf(profile.biometricUnlockEnabled) }
        var errMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAppLockDialog = false },
            title = { Text(stringResource(R.string.settings_app_lock_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedType == LockCredentialType.PIN_6,
                            onClick = { selectedType = LockCredentialType.PIN_6; secret = ""; confirm = ""; errMsg = null },
                            label = { Text(stringResource(R.string.app_lock_pin_label)) }
                        )
                        FilterChip(
                            selected = selectedType == LockCredentialType.PASSPHRASE,
                            onClick = { selectedType = LockCredentialType.PASSPHRASE; secret = ""; confirm = ""; errMsg = null },
                            label = { Text(stringResource(R.string.app_lock_passphrase_label)) }
                        )
                    }
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { input ->
                            secret = if (selectedType == LockCredentialType.PIN_6) {
                                input.filter { it in '0'..'9' }.take(AppLockManager.PIN_LENGTH)
                            } else input
                            errMsg = null
                        },
                        label = {
                            Text(
                                if (selectedType == LockCredentialType.PIN_6) stringResource(R.string.app_lock_pin_label)
                                else stringResource(R.string.app_lock_passphrase_label)
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (selectedType == LockCredentialType.PIN_6) KeyboardType.NumberPassword else KeyboardType.Password
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { input ->
                            confirm = if (selectedType == LockCredentialType.PIN_6) {
                                input.filter { it in '0'..'9' }.take(AppLockManager.PIN_LENGTH)
                            } else input
                            errMsg = null
                        },
                        label = { Text(stringResource(R.string.onboarding_lock_confirm_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (selectedType == LockCredentialType.PIN_6) KeyboardType.NumberPassword else KeyboardType.Password
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (canBiometric) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.app_lock_biometric_toggle), modifier = Modifier.weight(1f))
                            Switch(checked = bioOn, onCheckedChange = { bioOn = it })
                        }
                    }
                    if (!errMsg.isNullOrBlank()) {
                        Text(errMsg.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            !AppLockManager.validateCredential(secret, selectedType) ->
                                errMsg = if (selectedType == LockCredentialType.PIN_6) {
                                    context.getString(R.string.onboarding_pin_error)
                                } else {
                                    context.getString(R.string.onboarding_passphrase_error)
                                }
                            secret != confirm -> errMsg = context.getString(R.string.onboarding_lock_mismatch)
                            else -> {
                                viewModel.updateAppLockCredential(secret, selectedType, bioOn) { ok ->
                                    if (ok) {
                                        Toast.makeText(context, R.string.app_lock_updated, Toast.LENGTH_SHORT).show()
                                        showAppLockDialog = false
                                    } else {
                                        errMsg = context.getString(R.string.onboarding_passphrase_error)
                                    }
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) { Text(stringResource(R.string.save_button)) }
            },
            dismissButton = {
                TextButton(onClick = { showAppLockDialog = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    if (showEditProfile) {
        var name by remember { mutableStateOf(profile.displayName) }
        var about by remember { mutableStateOf(profile.aboutText) }
        var pickedUri by remember { mutableStateOf<Uri?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) pickedUri = uri
        }
        AlertDialog(
            onDismissRequest = { showEditProfile = false },
            title = { Text(stringResource(R.string.settings_edit_profile)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Text(stringResource(R.string.onboarding_add_photo), color = WaGreenAccent)
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.onboarding_name_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = about, onValueChange = { about = it }, label = { Text(stringResource(R.string.onboarding_about_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            viewModel.updateMyProfile(name, about, pickedUri)
                            showEditProfile = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) { Text(stringResource(R.string.save_button)) }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfile = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.theme_label)) },
            text = {
                Column {
                    listOf(
                        AppThemeMode.SYSTEM to R.string.theme_system,
                        AppThemeMode.LIGHT to R.string.theme_light,
                        AppThemeMode.DARK to R.string.theme_dark
                    ).forEach { (mode, res) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setThemeMode(mode); showThemeDialog = false }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = profile.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode); showThemeDialog = false },
                                colors = RadioButtonDefaults.colors(selectedColor = WaGreenAccent)
                            )
                            Text(stringResource(res))
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showNetworkDialog) {
        var relayInput by remember { mutableStateOf(profile.relayUrl) }
        val validation = remember(relayInput, profile.torProxyEnabled, profile.torKillSwitchEnabled) {
            if (relayInput.isBlank()) null
            else TorNetworkGuard.validateRelayUrl(relayInput.trim(), profile.torProxyEnabled, profile.torKillSwitchEnabled)
        }
        val invalidReason = (validation as? RelayUrlValidationResult.Invalid)?.reason
        AlertDialog(
            onDismissRequest = { showNetworkDialog = false },
            title = { Text(stringResource(R.string.settings_network_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.lan_discovery_label), fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.lan_discovery_sub), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                        }
                        Switch(
                            checked = profile.lanDiscoveryEnabled,
                            onCheckedChange = { viewModel.setLanDiscovery(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                        )
                    }
                    OutlinedTextField(
                        value = relayInput,
                        onValueChange = { relayInput = it },
                        label = { Text(stringResource(R.string.relay_url_label)) },
                        placeholder = { Text(stringResource(R.string.relay_url_hint)) },
                        isError = invalidReason != null,
                        supportingText = invalidReason?.let { r -> { Text(r) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setRelayUrl(relayInput.trim())
                        showNetworkDialog = false
                    },
                    enabled = invalidReason == null,
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) { Text(stringResource(R.string.save_button)) }
            },
            dismissButton = {
                TextButton(onClick = { showNetworkDialog = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    if (showExportDialog) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.backup_passphrase_title)) },
            text = {
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text(stringResource(R.string.backup_passphrase_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExportDialog = false
                        viewModel.exportEncryptedBackup(pass) {
                            Toast.makeText(context, R.string.backup_exported, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = pass.length >= 6,
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) { Text(stringResource(R.string.save_button)) }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    pendingImportBytes?.let { rawBytes ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingImportBytes = null },
            title = { Text(stringResource(R.string.backup_import)) },
            text = {
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text(stringResource(R.string.backup_passphrase_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingImportBytes = null
                        viewModel.importEncryptedBackup(rawBytes, pass) { count ->
                            if (count >= 0) {
                                Toast.makeText(context, context.getString(R.string.backup_import_success, count), Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, R.string.backup_import_error, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = pass.length >= 6,
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) { Text(stringResource(R.string.backup_import)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportBytes = null }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    if (showLangDialog) {
        AlertDialog(
            onDismissRequest = { showLangDialog = false },
            title = { Text(stringResource(R.string.settings_language_title)) },
            text = { Text(stringResource(R.string.language_hint)) },
            confirmButton = {
                TextButton(onClick = { showLangDialog = false }) { Text(stringResource(R.string.ok_button), color = WaGreenAccent) }
            }
        )
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            title = { Text(stringResource(R.string.wipe_data_title)) },
            text = { Text(stringResource(R.string.wipe_data_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeDialog = false
                        viewModel.wipeAllDataAndReset()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.delete_confirm_button)) }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    if (showServerKindDialog) {
        AlertDialog(
            onDismissRequest = { showServerKindDialog = false },
            title = { Text(stringResource(R.string.server_kind_label)) },
            text = {
                Column {
                    listOf(
                        ServerKind.NONE_LOCAL to R.string.server_kind_local,
                        ServerKind.PHONE_HOST to R.string.server_kind_phone,
                        ServerKind.CUSTOM_WSS to R.string.server_kind_wss
                    ).forEach { (kind, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setServerKind(kind)
                                    showServerKindDialog = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = profile.serverKind == kind,
                                onClick = {
                                    viewModel.setServerKind(kind)
                                    showServerKindDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = WaGreenAccent)
                            )
                            Text(stringResource(labelRes))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showServerKindDialog = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }

    if (showRelaySheet) {
        SelfHostedRelaySheet(
            profile = profile,
            torProxyReachable = torProxyReachable,
            relayError = relayError,
            onDismiss = { showRelaySheet = false },
            onSaveRelayAndTor = { url, pin, torOn, killSwitch, torHost, torPort ->
                viewModel.setTorConfig(torOn, killSwitch, torHost, torPort)
                viewModel.setRelayConfig(url, pin)
                if (url.isNotBlank()) {
                    viewModel.setServerKind(ServerKind.CUSTOM_WSS)
                    viewModel.setOperatingMode(AppOperatingMode.STANDARD_LAN)
                }
            },
            onProbeTor = { host, port -> viewModel.probeTorProxy(host, port) },
            onOpenAdvancedSettings = { showServerKindDialog = true }
        )
    }

    if (showWallpaperDialog) {
        WallpaperPickerDialog(
            currentTintHex = profile.globalWallpaperTintHex,
            hasCustomPhoto = !profile.globalWallpaperEncPath.isNullOrBlank(),
            onDismiss = { showWallpaperDialog = false },
            onSelectTint = { tint -> viewModel.setGlobalWallpaper(null, tint) },
            onSelectPhoto = { uri -> viewModel.setGlobalWallpaper(uri, 0L) },
            onReset = { viewModel.setGlobalWallpaper(null, 0L) }
        )
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = WaTheme.colors.textSecondary,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = WaTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontSize = 16.sp, color = colors.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 1)
        }
        trailing?.invoke()
    }
}
