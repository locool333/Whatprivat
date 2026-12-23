package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.StatusGroupUi
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.theme.StatusBackgroundPalette
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme

@Composable
fun UpdatesTabScreen(
    viewModel: PrivChatViewModel,
    onOpenStatusViewer: (StatusGroupUi) -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val statusGroups by viewModel.statusGroups.collectAsStateWithLifecycle()

    val myGroup = remember(statusGroups) { statusGroups.firstOrNull { it.isMine } }
    val peerGroupsRecent = remember(statusGroups) { statusGroups.filter { !it.isMine && it.hasUnviewed } }
    val peerGroupsViewed = remember(statusGroups) { statusGroups.filter { !it.isMine && !it.hasUnviewed } }

    var showTextStatusDialog by remember { mutableStateOf(false) }
    var pendingMediaUri by remember { mutableStateOf<Uri?>(null) }

    val statusMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingMediaUri = uri
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 100.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        item {
            Text(
                text = stringResource(R.string.updates_status_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        // My Status Row
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (myGroup != null) {
                            onOpenStatusViewer(myGroup)
                        } else {
                            showTextStatusDialog = true
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("my_status_row")
            ) {
                Box(modifier = Modifier.size(56.dp)) {
                    EncryptedAvatar(
                        encPath = profile.avatarEncPath,
                        mediaVault = viewModel.mediaVault,
                        name = profile.displayName,
                        size = 54.dp,
                        modifier = if (myGroup != null) {
                            Modifier
                                .border(2.5.dp, WaGreenAccent, CircleShape)
                                .padding(3.dp)
                        } else Modifier
                    )
                    if (myGroup == null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(22.dp)
                                .align(Alignment.BottomEnd)
                                .clip(CircleShape)
                                .background(WaGreenAccent)
                                .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.my_status_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = if (myGroup == null) {
                            stringResource(R.string.my_status_subtitle_empty)
                        } else {
                            stringResource(R.string.my_status_subtitle_active, myGroup.statuses.size)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }
            }
        }

        // Quick action pills to post Text or Photo/Video Status
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                OutlinedButton(
                    onClick = { showTextStatusDialog = true },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_new_text_status")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.status_new_text), maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        statusMediaPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_new_media_status")
                ) {
                    Icon(Icons.Rounded.PermMedia, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.status_new_media), maxLines = 1)
                }
            }
        }

        if (peerGroupsRecent.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.recent_updates),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            items(peerGroupsRecent, key = { it.ownerKeyId }) { group ->
                val avatarPath = contacts.firstOrNull { it.keyId == group.ownerKeyId }?.avatarEncPath
                StatusGroupRow(
                    group = group,
                    avatarEncPath = avatarPath,
                    isUnviewed = true,
                    viewModel = viewModel,
                    timeText = FormatUtils.formatChatListTime(context, group.statuses.last().timestamp),
                    onClick = { onOpenStatusViewer(group) }
                )
            }
        }

        if (peerGroupsViewed.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.viewed_updates),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            items(peerGroupsViewed, key = { "v_${it.ownerKeyId}" }) { group ->
                val avatarPath = contacts.firstOrNull { it.keyId == group.ownerKeyId }?.avatarEncPath
                StatusGroupRow(
                    group = group,
                    avatarEncPath = avatarPath,
                    isUnviewed = false,
                    viewModel = viewModel,
                    timeText = FormatUtils.formatChatListTime(context, group.statuses.last().timestamp),
                    onClick = { onOpenStatusViewer(group) }
                )
            }
        }

        if (peerGroupsRecent.isEmpty() && peerGroupsViewed.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.searchPillBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = WaGreenAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.status_empty_peers),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider, modifier = Modifier.padding(vertical = 12.dp))
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(13.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.status_e2ee_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
        }
    }

    if (showTextStatusDialog) {
        var text by remember { mutableStateOf("") }
        var selectedColor by remember { mutableLongStateOf(StatusBackgroundPalette.first()) }
        AlertDialog(
            onDismissRequest = { showTextStatusDialog = false },
            title = { Text(stringResource(R.string.status_new_text)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(selectedColor))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = text.ifBlank { stringResource(R.string.status_text_hint) },
                            color = Color.White.copy(alpha = if (text.isBlank()) 0.7f else 1f),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text(stringResource(R.string.status_text_hint)) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(StatusBackgroundPalette) { hex ->
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .border(
                                        width = if (selectedColor == hex) 3.dp else 1.dp,
                                        color = if (selectedColor == hex) WaGreenAccent else Color.White.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = hex }
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.status_expires_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.postTextStatus(text, selectedColor)
                        showTextStatusDialog = false
                    },
                    enabled = text.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) {
                    Text(stringResource(R.string.status_post))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTextStatusDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
    pendingMediaUri?.let { uri ->
        var caption by remember(uri) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingMediaUri = null },
            title = { Text(stringResource(R.string.status_new_media)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = caption,
                        onValueChange = { caption = it },
                        label = { Text(stringResource(R.string.status_add_caption)) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(R.string.status_expires_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.postMediaStatus(uri, caption.trim())
                        pendingMediaUri = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent)
                ) {
                    Text(stringResource(R.string.status_post))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingMediaUri = null }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
}

@Composable
private fun StatusGroupRow(
    group: StatusGroupUi,
    avatarEncPath: String?,
    isUnviewed: Boolean,
    viewModel: PrivChatViewModel,
    timeText: String,
    onClick: () -> Unit
) {
    val colors = WaTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        EncryptedAvatar(
            encPath = avatarEncPath,
            mediaVault = viewModel.mediaVault,
            name = group.ownerName,
            size = 54.dp,
            modifier = Modifier
                .border(
                    width = 2.5.dp,
                    color = if (isUnviewed) WaGreenAccent else colors.textSecondary.copy(alpha = 0.5f),
                    shape = CircleShape
                )
                .padding(3.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(group.ownerName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(timeText, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
    }
}
