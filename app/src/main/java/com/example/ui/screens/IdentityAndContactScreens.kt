package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.crypto.SignalPublicPreKeyBundle
import com.example.data.VaultRepository
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.EncryptedImageView
import com.example.ui.components.FormatUtils
import com.example.ui.components.QrCodeCanvas
import com.example.ui.components.WallpaperPickerDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme

@Composable
fun MyQrIdentityScreen(
    viewModel: PrivChatViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val localAddr by viewModel.localAddress.collectAsStateWithLifecycle()
    var pairingCode by remember { mutableStateOf("") }
    LaunchedEffect(profile, localAddr, viewModel.repository) {
        pairingCode = viewModel.buildPairingCodeAsync(profile, localAddr)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
            }
            Text(
                text = stringResource(R.string.my_identity_title),
                style = MaterialTheme.typography.titleLarge,
                fontSize = 20.sp,
                color = colors.textPrimary
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = colors.searchPillBg,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                EncryptedAvatar(
                    encPath = profile.avatarEncPath,
                    mediaVault = viewModel.mediaVault,
                    name = profile.displayName,
                    size = 64.dp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(profile.displayName, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = profile.keyId,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 14.sp,
                    color = WaGreenAccent,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(18.dp))
                if (pairingCode.isNotBlank()) {
                    QrCodeCanvas(content = pairingCode, size = 216.dp)
                } else {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(216.dp)) {
                        CircularProgressIndicator(color = WaGreenAccent)
                    }
                }
                if (localAddr.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = localAddr,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("PrivChat Key-ID", profile.keyId))
                    Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.copy_key_id), maxLines = 1)
            }
            Button(
                onClick = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, pairingCode)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, null))
                },
                enabled = pairingCode.isNotBlank(),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent, contentColor = Color.White),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.share_pairing_string), maxLines = 1)
            }
        }
    }
}

@Composable
fun AddPeerDialog(
    viewModel: PrivChatViewModel,
    onDismiss: () -> Unit,
    onPeerReady: (String) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var keyId by remember { mutableStateOf("") }
    var pubKey by remember { mutableStateOf("") }
    var hostPort by remember { mutableStateOf("") }
    var parsedBundle by remember { mutableStateOf<SignalPublicPreKeyBundle?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_peer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clipText = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        val parsed = viewModel.repository?.parsePairingCode(clipText)
                        if (parsed != null) {
                            name = parsed.displayName
                            keyId = parsed.keyId
                            pubKey = parsed.publicKeyBase64
                            parsedBundle = parsed.signalBundle
                            if (!parsed.host.isNullOrBlank() && parsed.port > 0) {
                                hostPort = "${parsed.host}:${parsed.port}"
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.paste_pairing_code), color = WaGreenAccent)
                }
                OutlinedTextField(
                    value = keyId,
                    onValueChange = { keyId = it },
                    label = { Text(stringResource(R.string.peer_key_id_label)) },
                    placeholder = { Text("PV-XXXX-XXXX-XXXX") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.peer_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = hostPort,
                    onValueChange = { hostPort = it },
                    label = { Text(stringResource(R.string.peer_host_label)) },
                    placeholder = { Text("192.168.1.42:47123") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pubKey,
                    onValueChange = { pubKey = it },
                    label = { Text(stringResource(R.string.peer_pubkey_label)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.addManualPeer(name, keyId, pubKey, hostPort, signalBundle = parsedBundle) { convId ->
                        onDismiss()
                        onPeerReady(convId)
                    }
                },
                enabled = keyId.isNotBlank() && name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
            ) {
                Text(stringResource(R.string.peer_add_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel_button))
            }
        }
    )
}

@Composable
fun CreateGroupDialog(
    viewModel: PrivChatViewModel,
    onDismiss: () -> Unit,
    onGroupCreated: (String) -> Unit
) {
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val peerContacts = remember(contacts) { contacts.filter { !it.isSelf } }
    var groupName by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_group_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text(stringResource(R.string.group_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (peerContacts.isNotEmpty()) {
                    Text(stringResource(R.string.select_members), style = MaterialTheme.typography.labelMedium)
                    peerContacts.forEach { peer ->
                        val checked = selectedIds.contains(peer.keyId)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedIds.remove(peer.keyId) else selectedIds.add(peer.keyId)
                                }
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selectedIds.remove(peer.keyId) else selectedIds.add(peer.keyId)
                                }
                            )
                            Text(peer.displayName)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.createGroup(groupName, selectedIds.toList()) { convId ->
                        onDismiss()
                        onGroupCreated(convId)
                    }
                },
                enabled = groupName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
            ) {
                Text(stringResource(R.string.create_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel_button))
            }
        }
    )
}

@Composable
fun ContactInfoScreen(
    peerKeyId: String,
    viewModel: PrivChatViewModel,
    onBack: () -> Unit
) {
    val colors = WaTheme.colors
    val contact by viewModel.observeContact(peerKeyId).collectAsStateWithLifecycle(initialValue = null)
    val convId = remember(contact) {
        if (contact?.isSelf == true) VaultRepository.selfConversationId(peerKeyId)
        else VaultRepository.peerConversationId(peerKeyId)
    }
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val currentDisappearing = remember(conversations, convId) {
        conversations.firstOrNull { it.conversationId == convId }?.disappearingSeconds ?: 0L
    }
    val media by viewModel.observeMedia(convId).collectAsStateWithLifecycle(initialValue = emptyList())
    var showSafetyDialog by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showWallpaperDialog by remember { mutableStateOf(false) }
    val convObj = remember(conversations, convId) { conversations.firstOrNull { it.conversationId == convId } }

    val c = contact ?: return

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
                modifier = Modifier.fillMaxWidth().padding(4.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
                }
            }
        }

        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                EncryptedAvatar(
                    encPath = c.avatarEncPath,
                    mediaVault = viewModel.mediaVault,
                    name = c.displayName,
                    size = 112.dp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(c.displayName, style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = c.keyId,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    color = WaGreenAccent
                )
                if (c.aboutText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(c.aboutText, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { viewModel.startCall(c.keyId, c.displayName, c.avatarEncPath, false, c.isSelf) }
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Rounded.Call, null, tint = WaGreenAccent, modifier = Modifier.size(26.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(stringResource(R.string.tab_calls), style = MaterialTheme.typography.labelMedium)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { viewModel.startCall(c.keyId, c.displayName, c.avatarEncPath, true, c.isSelf) }
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Rounded.Videocam, null, tint = WaGreenAccent, modifier = Modifier.size(26.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Video", style = MaterialTheme.typography.labelMedium)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showSafetyDialog = true }
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = WaGreenAccent, modifier = Modifier.size(26.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("E2EE", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (media.isNotEmpty()) {
            item {
                HorizontalDivider(thickness = 8.dp, color = colors.searchPillBg, modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = stringResource(R.string.media_section),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    items(media, key = { it.messageId }) { item ->
                        EncryptedImageView(
                            encPath = item.mediaEncPath,
                            mediaVault = viewModel.mediaVault,
                            contentDescription = item.text,
                            modifier = Modifier
                                .size(82.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(thickness = 8.dp, color = colors.searchPillBg, modifier = Modifier.padding(vertical = 8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showSafetyDialog = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.Lock, null, tint = WaGreenAccent)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.safety_number_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (c.isVerified) stringResource(R.string.verified_badge) else stringResource(R.string.unverified_badge),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (c.isVerified) WaGreenAccent else colors.textSecondary
                    )
                }
            }
            val timerLabel = when (currentDisappearing) {
                86_400L -> stringResource(R.string.timer_24h)
                604_800L -> stringResource(R.string.timer_7d)
                7_776_000L -> stringResource(R.string.timer_90d)
                else -> stringResource(R.string.timer_off)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showTimerDialog = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.Timer, null, tint = colors.textSecondary)
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(stringResource(R.string.disappearing_messages), style = MaterialTheme.typography.titleMedium)
                    Text(timerLabel, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showWallpaperDialog = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.Wallpaper, null, tint = colors.textSecondary)
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(stringResource(R.string.wallpaper_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.wallpaper_apply_chat), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                }
            }
            if (!c.isSelf) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setContactBlocked(c.keyId, !c.isBlocked) }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Icon(Icons.Rounded.Block, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = if (c.isBlocked) stringResource(R.string.unblock_action) else stringResource(R.string.block_action),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }

    if (showSafetyDialog) {
        var safetyNum by remember(c.publicKeyBase64, c.keyId) {
            mutableStateOf(viewModel.safetyNumberFor(c.publicKeyBase64, c.keyId))
        }
        LaunchedEffect(c.publicKeyBase64, c.keyId) {
            val resolved = viewModel.loadSafetyNumber(c.publicKeyBase64, c.keyId)
            if (resolved.isNotBlank()) {
                safetyNum = resolved
            }
        }
        AlertDialog(
            onDismissRequest = { showSafetyDialog = false },
            title = { Text(stringResource(R.string.safety_number_title)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    QrCodeCanvas(content = safetyNum.ifBlank { c.keyId }, size = 180.dp)
                    Text(
                        text = safetyNum.ifBlank { c.keyId },
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.safety_number_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setContactVerified(c.keyId, true)
                        showSafetyDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) {
                    Text(stringResource(R.string.mark_verified))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSafetyDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
    if (showTimerDialog) {
        val options = listOf(
            0L to R.string.timer_off,
            86_400L to R.string.timer_24h,
            604_800L to R.string.timer_7d,
            7_776_000L to R.string.timer_90d
        )
        AlertDialog(
            onDismissRequest = { showTimerDialog = false },
            title = { Text(stringResource(R.string.disappearing_messages)) },
            text = {
                Column {
                    options.forEach { (seconds, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setDisappearingTimer(convId, seconds)
                                    showTimerDialog = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = currentDisappearing == seconds,
                                onClick = {
                                    viewModel.setDisappearingTimer(convId, seconds)
                                    showTimerDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimerDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
    if (showWallpaperDialog) {
        WallpaperPickerDialog(
            currentTintHex = convObj?.wallpaperTintHex ?: 0L,
            hasCustomPhoto = !convObj?.wallpaperEncPath.isNullOrBlank(),
            onDismiss = { showWallpaperDialog = false },
            onSelectTint = { tint -> viewModel.setConversationWallpaper(convId, null, tint) },
            onSelectPhoto = { uri -> viewModel.setConversationWallpaper(convId, uri, 0L) },
            onReset = { viewModel.setConversationWallpaper(convId, null, 0L) }
        )
    }
}

@Composable
fun StarredMessagesScreen(
    viewModel: PrivChatViewModel,
    onBack: () -> Unit,
    onOpenConversation: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val starred by viewModel.observeStarred().collectAsStateWithLifecycle(initialValue = emptyList())
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
            }
            Text(
                text = stringResource(R.string.menu_starred),
                style = MaterialTheme.typography.titleLarge,
                fontSize = 20.sp,
                color = colors.textPrimary
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

        if (starred.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.StarOutline,
                        contentDescription = null,
                        tint = WaGreenAccent.copy(alpha = 0.7f),
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = stringResource(R.string.starred_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(starred, key = { it.messageId }) { msg ->
                    val convTitle = conversations.firstOrNull { it.conversationId == msg.conversationId }?.title.orEmpty()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenConversation(msg.conversationId) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = convTitle.ifBlank { msg.senderKeyId },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WaGreenAccent,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = FormatUtils.formatChatListTime(context, msg.timestamp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = msg.text.ifBlank { msg.mediaFileName ?: msg.type.name },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { viewModel.toggleStar(msg) }) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = stringResource(R.string.action_unstar),
                                tint = WaGreenAccent
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                }
            }
        }
    }
}
