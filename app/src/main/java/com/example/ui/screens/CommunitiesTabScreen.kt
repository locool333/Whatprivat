package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AppOperatingMode
import com.example.network.PrivateRelayServer
import com.example.network.RelayConnectionState
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.QrCodeCanvas
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme

@Composable
fun CommunitiesTabScreen(
    viewModel: PrivChatViewModel,
    onOpenConversation: (String) -> Unit,
    onOpenAddPeer: () -> Unit,
    onOpenCreateGroup: () -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val serverPeers by viewModel.serverPeers.collectAsStateWithLifecycle()
    val localAddr by viewModel.localAddress.collectAsStateWithLifecycle()
    val isLanActive by viewModel.isLanActive.collectAsStateWithLifecycle()
    val serverStatus by viewModel.privateServerStatus.collectAsStateWithLifecycle()
    val clientSrvState by viewModel.privateClientState.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val groups = remember(conversations) { conversations.filter { it.isGroup } }
    var showJoinServerDialog by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 100.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Quick Operating Mode Switcher: Local Mode vs Private Mode
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                val isLocal = profile.operatingMode == AppOperatingMode.STRICT_PRIVACY
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isLocal) colors.chipSelectedBg else colors.searchPillBg,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            if (isLocal) 1.5.dp else 0.dp,
                            if (isLocal) WaGreenAccent else Color.Transparent,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { viewModel.setOperatingMode(AppOperatingMode.STRICT_PRIVACY) }
                        .testTag("switch_mode_local")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PhoneAndroid,
                            null,
                            tint = if (isLocal) WaGreenAccent else colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.mode_local_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isLocal) colors.chipSelectedText else colors.textPrimary,
                            maxLines = 1
                        )
                    }
                }
                val isPrivate = profile.operatingMode == AppOperatingMode.STANDARD_LAN
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isPrivate) colors.chipSelectedBg else colors.searchPillBg,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            if (isPrivate) 1.5.dp else 0.dp,
                            if (isPrivate) WaGreenAccent else Color.Transparent,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { viewModel.setOperatingMode(AppOperatingMode.STANDARD_LAN) }
                        .testTag("switch_mode_private")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Shield,
                            null,
                            tint = if (isPrivate) WaGreenAccent else colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.mode_private_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isPrivate) colors.chipSelectedText else colors.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Built-in Zero-Knowledge Private Relay Server Dashboard
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.searchPillBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    if (serverStatus.isRunning) WaGreenAccent.copy(alpha = 0.2f)
                                    else colors.avatarPlaceholderBg
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = if (serverStatus.isRunning) WaGreenAccent else colors.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.private_server_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                fontSize = 15.sp
                            )
                            Text(
                                text = if (serverStatus.isRunning) {
                                    stringResource(R.string.private_server_running)
                                } else {
                                    stringResource(R.string.private_server_stopped)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (serverStatus.isRunning) WaGreenAccent else colors.textSecondary
                            )
                        }
                        Switch(
                            checked = profile.hostPrivateServerEnabled && serverStatus.isRunning,
                            onCheckedChange = { viewModel.toggleHostPrivateServer(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent),
                            modifier = Modifier.testTag("toggle_private_server")
                        )
                    }

                    if (serverStatus.isRunning) {
                        val inviteCode = remember(serverStatus.host, serverStatus.port, serverStatus.accessToken) {
                            viewModel.privateServer.buildInviteCode()
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${serverStatus.host.ifBlank { "127.0.0.1" }}:${serverStatus.port}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 13.sp,
                            color = WaGreenAccent,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${stringResource(R.string.private_server_token_label)}: ${serverStatus.accessToken}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Server Token", serverStatus.accessToken))
                                Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy_key_id), modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { viewModel.regenerateServerToken() }) {
                                Icon(Icons.Rounded.Refresh, stringResource(R.string.private_server_regen_token), modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(
                            text = stringResource(
                                R.string.private_server_stats,
                                serverStatus.connectedPeersCount,
                                serverStatus.queuedEnvelopesCount,
                                serverStatus.forwardedPacketsCount
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                        if (serverStatus.rejectedPacketsCount > 0L) {
                            Text(
                                text = stringResource(R.string.private_server_rejected, serverStatus.rejectedPacketsCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (inviteCode.isNotBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(vertical = 12.dp)
                            ) {
                                QrCodeCanvas(content = inviteCode, size = 152.dp)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.private_server_scan_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    if (inviteCode.isNotBlank()) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("PrivChat Server Invite", inviteCode))
                                        Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.private_server_copy_invite), maxLines = 1, fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    if (inviteCode.isNotBlank()) {
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, inviteCode)
                                        }
                                        context.startActivity(Intent.createChooser(send, null))
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent, contentColor = Color.White),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.private_server_share_invite), maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.private_server_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        val statusLabel = when (clientSrvState) {
                            RelayConnectionState.CONNECTED -> stringResource(R.string.server_status_connected)
                            RelayConnectionState.CONNECTING -> stringResource(R.string.server_status_connecting)
                            RelayConnectionState.BLOCKED_BY_KILL_SWITCH,
                            RelayConnectionState.ERROR -> stringResource(R.string.server_status_error)
                            RelayConnectionState.DISCONNECTED -> null
                        }
                        if (statusLabel != null) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (clientSrvState == RelayConnectionState.CONNECTED) WaGreenAccent else colors.textSecondary,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showJoinServerDialog = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.join_server_title), maxLines = 1, fontSize = 12.sp)
                            }
                            if (profile.clientServerHost.isNotBlank()) {
                                TextButton(onClick = { viewModel.disconnectClientPrivateServer() }) {
                                    Text(stringResource(R.string.join_server_disconnect), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    if (serverPeers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.private_server_connected_clients, serverPeers.size),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        serverPeers.forEach { peer ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) {
                                EncryptedAvatar(
                                    encPath = null,
                                    mediaVault = viewModel.mediaVault,
                                    name = peer.displayName,
                                    size = 38.dp,
                                    showOnlineDot = true
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    Text(peer.keyId, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary)
                                }
                                Button(
                                    onClick = { viewModel.pairDiscoveredPeer(peer) { convId -> onOpenConversation(convId) } },
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.nearby_connect), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Action row
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Button(
                    onClick = onOpenCreateGroup,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent, contentColor = Color.White),
                    modifier = Modifier.weight(1f).testTag("btn_create_group")
                ) {
                    Icon(Icons.Rounded.GroupAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.create_group_button), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenAddPeer,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).testTag("btn_pair_manual")
                ) {
                    Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.pair_manual_button), maxLines = 1)
                }
            }
        }

        // Local LAN / NSD discovery card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.searchPillBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(WaGreenAccent.copy(alpha = 0.16f))
                        ) {
                            Icon(Icons.Rounded.Wifi, null, tint = WaGreenAccent, modifier = Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.nearby_section_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                fontSize = 15.sp
                            )
                            Text(
                                text = if (isLanActive) stringResource(R.string.nearby_scanning) else stringResource(R.string.nearby_paused),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLanActive) WaGreenAccent else colors.textSecondary
                            )
                        }
                        Switch(
                            checked = profile.lanDiscoveryEnabled,
                            onCheckedChange = { viewModel.setLanDiscovery(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                        )
                    }

                    if (localAddr.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Router, null, tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${stringResource(R.string.local_address_label)}: $localAddr",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = colors.textSecondary
                            )
                        }
                    }

                    if (discoveredPeers.isEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.nearby_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }

        items(discoveredPeers, key = { it.keyId }) { peer ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                EncryptedAvatar(
                    encPath = null,
                    mediaVault = viewModel.mediaVault,
                    name = peer.displayName,
                    size = 48.dp,
                    showOnlineDot = true
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(peer.displayName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    Text(
                        text = "${peer.keyId} • ${peer.host}:${peer.port}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = colors.textSecondary
                    )
                }
                Button(
                    onClick = { viewModel.pairDiscoveredPeer(peer) { convId -> onOpenConversation(convId) } },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(stringResource(R.string.nearby_connect), fontSize = 12.sp)
                }
            }
        }

        item {
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider, modifier = Modifier.padding(vertical = 12.dp))
            Text(
                text = stringResource(R.string.groups_section_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        if (groups.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.groups_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        } else {
            items(groups, key = { it.conversationId }) { group ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenConversation(group.conversationId) }
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    EncryptedAvatar(
                        encPath = group.avatarEncPath,
                        mediaVault = viewModel.mediaVault,
                        name = group.title,
                        size = 50.dp,
                        isGroup = true
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(group.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Text(
                            text = "${group.memberKeyIds.size} members • E2EE",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }

    if (showJoinServerDialog) {
        var host by remember { mutableStateOf(profile.clientServerHost) }
        var port by remember { mutableStateOf(if (profile.clientServerPort > 0) profile.clientServerPort.toString() else PrivateRelayServer.DEFAULT_PORT.toString()) }
        var token by remember { mutableStateOf(profile.clientServerToken) }
        AlertDialog(
            onDismissRequest = { showJoinServerDialog = false },
            title = { Text(stringResource(R.string.join_server_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val raw = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        val invite = PrivateRelayServer.parseInviteCode(raw)
                        if (invite != null) {
                            host = invite.host
                            port = invite.port.toString()
                            token = invite.token
                        }
                    }) {
                        Text(stringResource(R.string.join_server_paste), color = WaGreenAccent)
                    }
                    OutlinedTextField(
                        value = host,
                        onValueChange = { input ->
                            val parsed = PrivateRelayServer.parseInviteCode(input)
                            if (parsed != null) {
                                host = parsed.host
                                port = parsed.port.toString()
                                token = parsed.token
                            } else {
                                host = input
                            }
                        },
                        label = { Text("IP / Host or privchat-srv://") },
                        singleLine = true
                    )
                    OutlinedTextField(value = port, onValueChange = { port = it.filter { ch -> ch in '0'..'9' }.take(5) }, label = { Text("Port") }, singleLine = true)
                    OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text(stringResource(R.string.private_server_token_label)) }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val p = port.toIntOrNull() ?: 0
                        if (host.isNotBlank() && p in 1..65535 && token.isNotBlank()) {
                            viewModel.connectToPrivateServer(host, p, token)
                            showJoinServerDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) {
                    Text(stringResource(R.string.join_server_connect))
                }
            },
            dismissButton = {
                TextButton(onClick = { showJoinServerDialog = false }) { Text(stringResource(R.string.cancel_button)) }
            }
        )
    }
}
