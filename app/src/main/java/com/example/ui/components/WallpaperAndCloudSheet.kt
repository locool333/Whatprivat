package com.example.ui.components

import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.UserProfile
import com.example.network.RelayUrlValidationResult
import com.example.network.TorNetworkGuard
import com.example.ui.theme.WaGreenBright
import com.example.ui.theme.WaGreenPrimary
import com.example.ui.theme.WaTheme

val CuratedWallpaperTintsLight = listOf(
    0xFFEFEAE2L, 0xFFD9EBDDL, 0xFFDBEAF7L, 0xFFF4E1D2L,
    0xFFEBE0F4L, 0xFFFCE8D5L, 0xFFD7F0EBL, 0xFFE4E6EBL
)

val CuratedWallpaperTintsDark = listOf(
    0xFF0B141AL, 0xFF102420L, 0xFF111D2BL, 0xFF231922L,
    0xFF1D1A2BL, 0xFF261E14L, 0xFF0E2326L, 0xFF1F2429L
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelfHostedRelaySheet(
    profile: UserProfile,
    torProxyReachable: Boolean?,
    relayError: String?,
    onDismiss: () -> Unit,
    onSaveRelayAndTor: (url: String, pinSha256: String, torEnabled: Boolean, killSwitch: Boolean, torHost: String, torPort: Int) -> Unit,
    onProbeTor: (host: String, port: Int) -> Unit,
    onOpenAdvancedSettings: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var relayUrl by remember(profile.relayUrl) { mutableStateOf(profile.relayUrl) }
    var tlsPin by remember(profile.relayTlsPinSha256) { mutableStateOf(profile.relayTlsPinSha256) }
    var torEnabled by remember(profile.torProxyEnabled) { mutableStateOf(profile.torProxyEnabled) }
    var killSwitch by remember(profile.torKillSwitchEnabled) { mutableStateOf(profile.torKillSwitchEnabled) }
    var torHost by remember(profile.torProxyHost) { mutableStateOf(profile.torProxyHost) }
    var torPortText by remember(profile.torProxyPort) { mutableStateOf(profile.torProxyPort.toString()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = WaGreenPrimary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.relay_sheet_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = WaTheme.colors.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.relay_sheet_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = WaTheme.colors.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = relayUrl,
                onValueChange = { relayUrl = it; validationError = null },
                label = { Text(stringResource(R.string.relay_url_label)) },
                placeholder = { Text("wss://relay.example.org/ws or ws://...onion:8080/ws") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("relay_url_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = tlsPin,
                onValueChange = { tlsPin = it },
                label = { Text(stringResource(R.string.relay_pin_label)) },
                placeholder = { Text("sha256/...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("relay_pin_input")
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.tor_proxy_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.tor_proxy_desc), style = MaterialTheme.typography.bodySmall, color = WaTheme.colors.textSecondary)
                }
                Switch(checked = torEnabled, onCheckedChange = { torEnabled = it }, modifier = Modifier.testTag("relay_tor_switch"))
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.tor_kill_switch_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.tor_kill_switch_desc), style = MaterialTheme.typography.bodySmall, color = WaTheme.colors.textSecondary)
                }
                Switch(checked = killSwitch, onCheckedChange = { killSwitch = it }, modifier = Modifier.testTag("relay_kill_switch"))
            }

            if (torEnabled) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = torHost,
                        onValueChange = { torHost = it },
                        label = { Text("SOCKS5 Host") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = torPortText,
                        onValueChange = { torPortText = it.filter { ch -> ch in '0'..'9' }.take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onProbeTor(torHost, torPortText.toIntOrNull() ?: 9050) },
                    modifier = Modifier.fillMaxWidth().testTag("relay_probe_tor_btn")
                ) {
                    Text(
                        when (torProxyReachable) {
                            true -> stringResource(R.string.tor_status_reachable)
                            false -> stringResource(R.string.tor_status_unreachable)
                            null -> stringResource(R.string.tor_probe_button)
                        }
                    )
                }
            }

            val err = validationError ?: relayError
            if (!err.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    val trimmedUrl = relayUrl.trim()
                    if (trimmedUrl.isNotEmpty()) {
                        val res = TorNetworkGuard.validateRelayUrl(trimmedUrl, torEnabled, killSwitch)
                        if (res is RelayUrlValidationResult.Invalid) {
                            validationError = res.reason
                            return@Button
                        }
                    }
                    onSaveRelayAndTor(
                        trimmedUrl,
                        tlsPin.trim(),
                        torEnabled,
                        killSwitch,
                        torHost.trim().ifBlank { "127.0.0.1" },
                        torPortText.toIntOrNull()?.takeIf { it in 1..65535 } ?: 9050
                    )
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("relay_save_button"),
                shape = RoundedCornerShape(25.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WaGreenPrimary)
            ) {
                Text(stringResource(R.string.save_button))
            }

            if (profile.relayUrl.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onSaveRelayAndTor("", "", torEnabled, killSwitch, torHost, torPortText.toIntOrNull() ?: 9050)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("relay_disconnect_button")
                ) {
                    Text(stringResource(R.string.relay_clear_button))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = {
                    onDismiss()
                    onOpenAdvancedSettings()
                },
                modifier = Modifier.testTag("relay_advanced_settings_link")
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.relay_advanced_server),
                    style = MaterialTheme.typography.labelLarge,
                    color = WaTheme.colors.textSecondary
                )
            }
        }
    }
}

@Composable
fun WallpaperPickerDialog(
    currentTintHex: Long,
    hasCustomPhoto: Boolean,
    onDismiss: () -> Unit,
    onSelectTint: (Long) -> Unit,
    onSelectPhoto: (Uri) -> Unit,
    onReset: () -> Unit
) {
    val tints = if (WaTheme.colors.isDark) CuratedWallpaperTintsDark else CuratedWallpaperTintsLight
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSelectPhoto(uri)
            onDismiss()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Text(
                    text = stringResource(R.string.wallpaper_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = WaTheme.colors.textPrimary
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.wallpaper_solid),
                    style = MaterialTheme.typography.labelLarge,
                    color = WaTheme.colors.textSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    modifier = Modifier.height(124.dp)
                ) {
                    items(tints) { tint ->
                        val selected = !hasCustomPhoto && currentTintHex == tint
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(tint))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) WaGreenBright else WaTheme.colors.divider,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onSelectTint(tint)
                                    onDismiss()
                                }
                                .testTag("wallpaper_tint_${tint.toString(16)}"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = WaGreenBright,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("wallpaper_pick_photo_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenPrimary),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.wallpaper_photo))
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = {
                            onReset()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("wallpaper_reset_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.wallpaper_reset))
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel_button))
                    }
                }
            }
        }
    }
}
