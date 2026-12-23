package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ConversationUi
import com.example.data.MessageType
import com.example.ui.ChatFilterChip
import com.example.ui.PrivChatViewModel
import com.example.ui.components.DeliveryTicksIcon
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme

@Composable
fun ChatsTabScreen(
    viewModel: PrivChatViewModel,
    selectedConvIds: Set<String> = emptySet(),
    onToggleSelect: (String) -> Unit = {},
    onOpenConversation: (String) -> Unit,
    onOpenAddPeer: () -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenPrivacyProof: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val conversations by viewModel.filteredConversations.collectAsStateWithLifecycle()
    val allConversations by viewModel.conversations.collectAsStateWithLifecycle()
    val archivedCount by viewModel.archivedCount.collectAsStateWithLifecycle()
    val archivedUnread by viewModel.archivedUnreadCount.collectAsStateWithLifecycle()
    val showArchived by viewModel.showArchived.collectAsStateWithLifecycle()
    val typingPeers by viewModel.typingPeerKeyIds.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedChatFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.chatSearchQuery.collectAsStateWithLifecycle()
    var actionTarget by remember { mutableStateOf<ConversationUi?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 96.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1:1 WhatsApp pill search bar
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .height(46.dp)
                    .clip(RoundedCornerShape(50))
                    .background(colors.searchPillBg)
                    .padding(horizontal = 16.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.cd_search),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textSecondary
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.setChatSearchQuery(it) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 15.sp
                        ),
                        cursorBrush = SolidColor(WaGreenAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chats_search_input")
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setChatSearchQuery("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cancel_button),
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Filter chip strip (hidden inside Archived folder)
        if (!showArchived) {
            item {
                val chips = listOf(
                    ChatFilterChip.ALL to R.string.filter_all,
                    ChatFilterChip.UNREAD to R.string.filter_unread,
                    ChatFilterChip.FAVORITES to R.string.filter_favorites,
                    ChatFilterChip.GROUPS to R.string.filter_groups
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    items(chips) { (chip, labelRes) ->
                        val selected = selectedFilter == chip
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) colors.chipSelectedBg else colors.chipUnselectedBg,
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { viewModel.setSelectedFilter(chip) }
                                .testTag("filter_chip_${chip.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) colors.chipSelectedText else colors.chipUnselectedText,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
            if (archivedCount > 0) {
                item(key = "archived_folder_row") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setShowArchived(true) }
                            .padding(horizontal = 20.dp, vertical = 13.dp)
                            .testTag("archived_folder_row")
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Archive,
                                contentDescription = stringResource(R.string.archived_chats),
                                tint = WaGreenAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(18.dp))
                        Text(
                            text = stringResource(R.string.archived_chats),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (archivedUnread > 0) {
                            Text(
                                text = archivedUnread.toString(),
                                color = WaGreenAccent,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }

        if (conversations.isEmpty()) {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = WaGreenAccent,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (allConversations.isEmpty()) {
                            stringResource(R.string.empty_chats_title)
                        } else {
                            stringResource(R.string.empty_filter_title)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    if (allConversations.isEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.empty_chats_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        } else {
            items(conversations, key = { it.conversationId }) { conv ->
                val isSelected = conv.conversationId in selectedConvIds
                val isTyping = conv.peerKeyId != null && conv.peerKeyId in typingPeers
                ChatRowItem(
                    conv = conv,
                    viewModel = viewModel,
                    isSelected = isSelected,
                    isTyping = isTyping,
                    timeLabel = FormatUtils.formatChatListTime(context, conv.lastMessageAt),
                    onClick = {
                        if (selectedConvIds.isNotEmpty()) {
                            onToggleSelect(conv.conversationId)
                        } else {
                            onOpenConversation(conv.conversationId)
                        }
                    },
                    onLongClick = { onToggleSelect(conv.conversationId) }
                )
            }
        }

        // Quick action pairing hint when only self chat exists
        if (allConversations.size <= 1) {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenAddPeer,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.pair_manual_button), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenMyQr,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.cd_qr_code), maxLines = 1)
                    }
                }
            }
        }

        // E2EE Footer (1:1 WhatsApp bottom note)
        item {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.divider,
                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenPrivacyProof() }
                    .padding(horizontal = 24.dp, vertical = 10.dp)
                    .testTag("chats_e2ee_footer")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                val footerText = buildAnnotatedString {
                    append(stringResource(R.string.e2ee_footer_prefix))
                    withStyle(SpanStyle(color = WaGreenAccent, fontWeight = FontWeight.Medium)) {
                        append(stringResource(R.string.e2ee_footer_link))
                    }
                }
                Text(
                    text = footerText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
        }
    }

    // Long-press quick conversation actions dialog
    actionTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            title = { Text(target.title) },
            text = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.togglePin(target); actionTarget = null }
                            .padding(vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.PushPin, contentDescription = null, tint = colors.textSecondary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(if (target.isPinned) "Unpin" else "Pin")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleFavorite(target); actionTarget = null }
                            .padding(vertical = 12.dp)
                    ) {
                        Icon(
                            if (target.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = WaGreenAccent
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(stringResource(R.string.favorite_action))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleMute(target); actionTarget = null }
                            .padding(vertical = 12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, tint = colors.textSecondary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(stringResource(R.string.mute_action))
                    }
                    if (!target.isSelf) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.deleteConversation(target.conversationId); actionTarget = null }
                                .padding(vertical = 12.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.delete_chat), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionTarget = null }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRowItem(
    conv: ConversationUi,
    viewModel: PrivChatViewModel,
    isSelected: Boolean,
    isTyping: Boolean,
    timeLabel: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colors = WaTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 16.dp, vertical = 11.dp)
            .testTag("chat_row_${conv.conversationId}")
    ) {
        Box {
            EncryptedAvatar(
                encPath = conv.avatarEncPath,
                mediaVault = viewModel.mediaVault,
                name = conv.title,
                size = 52.dp,
                isGroup = conv.isGroup,
                showOnlineDot = conv.isOnline && !conv.isSelf && !isSelected
            )
            if (isSelected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(WaGreenAccent)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = conv.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (conv.unreadCount > 0) WaGreenAccent else colors.textSecondary,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(3.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isTyping) {
                    Text(
                        text = stringResource(R.string.status_typing),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = WaGreenAccent,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                } else if (conv.draftText.isNotBlank()) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = WaGreenAccent, fontWeight = FontWeight.Medium)) {
                                append(stringResource(R.string.draft_prefix))
                            }
                            append(conv.draftText)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    if (conv.lastMessageFromMe && conv.lastMessagePreview.isNotEmpty() || (conv.lastMessageFromMe && conv.lastMessageType != MessageType.TEXT)) {
                        DeliveryTicksIcon(
                            status = conv.lastMessageStatus,
                            size = 16.dp,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    when (conv.lastMessageType) {
                        MessageType.IMAGE -> Icon(Icons.Rounded.PhotoCamera, null, tint = colors.textSecondary, modifier = Modifier.size(16.dp).padding(end = 3.dp))
                        MessageType.VIDEO -> Icon(Icons.Rounded.Videocam, null, tint = colors.textSecondary, modifier = Modifier.size(16.dp).padding(end = 3.dp))
                        MessageType.VOICE -> Icon(Icons.Rounded.Mic, null, tint = WaGreenAccent, modifier = Modifier.size(16.dp).padding(end = 3.dp))
                        MessageType.STICKER -> Icon(Icons.Rounded.StickyNote2, null, tint = WaGreenAccent, modifier = Modifier.size(16.dp).padding(end = 3.dp))
                        MessageType.DOCUMENT -> Icon(Icons.Rounded.Description, null, tint = colors.textSecondary, modifier = Modifier.size(16.dp).padding(end = 3.dp))
                        MessageType.CONTACT_KEY -> Icon(Icons.Rounded.Badge, null, tint = colors.textSecondary, modifier = Modifier.size(16.dp).padding(end = 3.dp))
                        else -> Unit
                    }
                    val previewText = when {
                        conv.lastMessageType == MessageType.STICKER -> stringResource(R.string.chat_preview_sticker)
                        conv.lastMessagePreview.isNotBlank() -> conv.lastMessagePreview
                        conv.lastMessageType == MessageType.IMAGE -> stringResource(R.string.chat_preview_photo)
                        conv.lastMessageType == MessageType.VIDEO -> stringResource(R.string.chat_preview_video)
                        conv.lastMessageType == MessageType.VOICE -> stringResource(R.string.chat_preview_voice)
                        conv.lastMessageType == MessageType.DOCUMENT -> stringResource(R.string.chat_preview_document)
                        conv.lastMessageType == MessageType.CONTACT_KEY -> stringResource(R.string.chat_preview_contact)
                        conv.isSelf -> stringResource(R.string.note_to_self_subtitle)
                        else -> stringResource(R.string.chat_preview_empty)
                    }
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                if (conv.isMuted) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = stringResource(R.string.mute_action),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(17.dp).padding(end = 4.dp)
                    )
                }
                if (conv.isPinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp).padding(end = 4.dp)
                    )
                }
                if (conv.unreadCount > 0) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(21.dp)
                            .clip(CircleShape)
                            .background(colors.unreadBadgeBg)
                    ) {
                        Text(
                            text = if (conv.unreadCount > 99) "99" else conv.unreadCount.toString(),
                            color = colors.unreadBadgeText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
