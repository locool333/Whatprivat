package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.MediaVaultManager
import com.example.data.MessageType
import com.example.data.MessageUi
import com.example.media.VoicePlaybackState
import com.example.ui.components.AnimatedStickerGraphic
import com.example.ui.components.DeliveryTicksIcon
import com.example.ui.components.EncryptedImageView
import com.example.ui.components.FormatUtils
import com.example.ui.components.StickerCatalog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaStarAmber
import com.example.ui.theme.WaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubbleRow(
    message: MessageUi,
    isSelected: Boolean,
    isFirstInGroup: Boolean = true,
    mediaVault: MediaVaultManager,
    playbackState: VoicePlaybackState,
    onSelectToggle: () -> Unit,
    onOpenMedia: (MessageUi) -> Unit,
    onToggleVoicePlay: (MessageUi) -> Unit,
    onCycleVoiceSpeed: () -> Unit,
    onSeekVoice: (Float) -> Unit,
    onSwipeReply: (MessageUi) -> Unit = {}
) {
    val colors = WaTheme.colors
    val isMe = message.isFromMe
    val bubbleBg = if (isMe) colors.outgoingBubble else colors.incomingBubble
    val bubbleShape = RoundedCornerShape(
        topStart = if (!isMe && isFirstInGroup) 2.dp else 12.dp,
        topEnd = if (isMe && isFirstInGroup) 2.dp else 12.dp,
        bottomStart = 12.dp,
        bottomEnd = 12.dp
    )
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val triggerPx = with(density) { 54.dp.toPx() }
    val maxDragPx = with(density) { 78.dp.toPx() }
    var dragOffsetPx by remember(message.messageId) { mutableFloatStateOf(0f) }
    var triggeredHaptic by remember(message.messageId) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) WaGreenAccent.copy(alpha = 0.22f) else Color.Transparent)
            .combinedClickable(
                onClick = { if (isSelected) onSelectToggle() },
                onLongClick = onSelectToggle
            )
            .pointerInput(message.messageId, message.isDeleted) {
                if (message.isDeleted) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragOffsetPx >= triggerPx) {
                            onSwipeReply(message)
                        }
                        dragOffsetPx = 0f
                        triggeredHaptic = false
                    },
                    onDragCancel = {
                        dragOffsetPx = 0f
                        triggeredHaptic = false
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (dragOffsetPx + dragAmount).coerceIn(0f, maxDragPx)
                        dragOffsetPx = next
                        if (next >= triggerPx && !triggeredHaptic) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            triggeredHaptic = true
                        } else if (next < triggerPx) {
                            triggeredHaptic = false
                        }
                    }
                )
            }
            .padding(horizontal = 10.dp, vertical = 2.dp)
    ) {
        if (dragOffsetPx > 6f) {
            val alpha = (dragOffsetPx / triggerPx).coerceIn(0f, 1f)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(32.dp)
                    .graphicsLayer {
                        this.alpha = alpha
                        scaleX = 0.7f + 0.3f * alpha
                        scaleY = 0.7f + 0.3f * alpha
                    }
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.22f))
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = stringResource(R.string.action_reply),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
        ) {
        Box {
            if (message.type == MessageType.STICKER && !message.isDeleted && message.replyToMessageId.isNullOrBlank()) {
                Column(
                    horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    if (message.text.startsWith(StickerCatalog.PREFIX)) {
                        AnimatedStickerGraphic(stickerId = message.text, size = 148.dp)
                    } else {
                        EncryptedImageView(
                            encPath = message.mediaEncPath,
                            mediaVault = mediaVault,
                            mimeType = message.mediaMimeType ?: "image/png",
                            contentDescription = stringResource(R.string.chat_preview_sticker),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(148.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = Color.Black.copy(alpha = 0.42f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            if (message.isStarred) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = WaStarAmber,
                                    modifier = Modifier.size(11.dp).padding(end = 2.dp)
                                )
                            }
                            if (message.isEdited) {
                                Text(
                                    text = stringResource(R.string.message_edited_badge),
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                            }
                            Text(
                                text = FormatUtils.formatTime(message.timestamp),
                                color = Color.White,
                                fontSize = 10.5.sp
                            )
                            if (isMe) {
                                Spacer(modifier = Modifier.width(3.dp))
                                DeliveryTicksIcon(
                                    status = message.deliveryStatus,
                                    size = 14.dp,
                                    tintOverride = Color.White
                                )
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.padding(
                        start = if (!isMe) 6.dp else 0.dp,
                        end = if (isMe) 6.dp else 0.dp
                    )
                ) {
                    if (isFirstInGroup) {
                        Canvas(
                            modifier = Modifier
                                .align(if (isMe) Alignment.TopEnd else Alignment.TopStart)
                                .offset(x = if (isMe) 6.dp else (-6).dp)
                                .size(width = 8.dp, height = 11.dp)
                        ) {
                            val p = Path().apply {
                                if (isMe) {
                                    moveTo(0f, 0f)
                                    lineTo(size.width, 0f)
                                    lineTo(0f, size.height)
                                    close()
                                } else {
                                    moveTo(size.width, 0f)
                                    lineTo(0f, 0f)
                                    lineTo(size.width, size.height)
                                    close()
                                }
                            }
                            drawPath(path = p, color = bubbleBg)
                        }
                    }
                    Surface(
                        color = bubbleBg,
                        shape = bubbleShape,
                        shadowElevation = 0.8.dp,
                        modifier = Modifier.widthIn(min = 76.dp, max = 300.dp)
                    ) {
                        Column(modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 5.dp)) {
                    // Reply quote strip
                    if (!message.replyToMessageId.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 5.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = if (colors.isDark) 0.26f else 0.06f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(42.dp)
                                    .background(WaGreenAccent)
                            )
                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(
                                    text = message.replyToSenderName ?: "",
                                    color = WaGreenAccent,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                                Text(
                                    text = message.replyToPreview,
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (message.isDeleted) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Block,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.message_deleted),
                                fontStyle = FontStyle.Italic,
                                color = colors.textSecondary,
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        when (message.type) {
                            MessageType.TEXT, MessageType.SYSTEM -> {
                                Text(
                                    text = FormatUtils.parseWhatsAppFormattedText(
                                        message.text,
                                        codeBgColor = Color.Black.copy(alpha = if (colors.isDark) 0.28f else 0.08f)
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isMe) colors.outgoingBubbleText else colors.incomingBubbleText
                                )
                            }

                            MessageType.STICKER -> {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                ) {
                                    if (message.text.startsWith(StickerCatalog.PREFIX)) {
                                        AnimatedStickerGraphic(stickerId = message.text, size = 126.dp)
                                    } else {
                                        EncryptedImageView(
                                            encPath = message.mediaEncPath,
                                            mediaVault = mediaVault,
                                            mimeType = message.mediaMimeType ?: "image/png",
                                            contentDescription = stringResource(R.string.chat_preview_sticker),
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.size(126.dp)
                                        )
                                    }
                                }
                            }

                            MessageType.IMAGE -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenMedia(message) }
                                ) {
                                    EncryptedImageView(
                                        encPath = message.mediaEncPath,
                                        mediaVault = mediaVault,
                                        mimeType = message.mediaMimeType,
                                        contentDescription = stringResource(R.string.chat_preview_photo),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (message.text.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        text = FormatUtils.parseWhatsAppFormattedText(
                                            message.text,
                                            codeBgColor = Color.Black.copy(alpha = if (colors.isDark) 0.28f else 0.08f)
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isMe) colors.outgoingBubbleText else colors.incomingBubbleText
                                    )
                                }
                            }

                            MessageType.VIDEO -> {
                                val thumb by produceState<Bitmap?>(initialValue = null, key1 = message.mediaEncPath) {
                                    value = mediaVault.extractVideoThumbnail(message.mediaEncPath)
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(190.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF1A252C))
                                        .clickable { onOpenMedia(message) }
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb!!.asImageBitmap(),
                                            contentDescription = stringResource(R.string.chat_preview_video),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(R.string.chat_preview_video),
                                            tint = Color.White,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                    if (message.mediaDurationMs > 0L) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.6f),
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = FormatUtils.formatDurationMs(message.mediaDurationMs),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                if (message.text.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        text = FormatUtils.parseWhatsAppFormattedText(
                                            message.text,
                                            codeBgColor = Color.Black.copy(alpha = if (colors.isDark) 0.28f else 0.08f)
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isMe) colors.outgoingBubbleText else colors.incomingBubbleText
                                    )
                                }
                            }

                            MessageType.VOICE -> {
                                val isThisActive = playbackState.playingMessageId == message.messageId
                                val isPlaying = isThisActive && playbackState.isPlaying
                                val progress = if (isThisActive) playbackState.progress else 0f
                                val bars = remember(message.waveform) {
                                    if (message.waveform.size >= 16) message.waveform
                                    else listOf(0.25f, 0.5f, 0.7f, 0.4f, 0.8f, 0.6f, 0.3f, 0.75f, 0.9f, 0.5f, 0.35f, 0.65f, 0.85f, 0.45f, 0.3f, 0.6f, 0.5f, 0.7f, 0.4f, 0.25f)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .widthIn(min = 230.dp)
                                        .padding(vertical = 2.dp)
                                ) {
                                    IconButton(
                                        onClick = { onToggleVoicePlay(message) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("voice_play_button_${message.messageId}")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(R.string.chat_preview_voice),
                                            tint = if (colors.isDark) Color.White else colors.textSecondary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(34.dp)
                                                .pointerInput(message.messageId) {
                                                    detectTapGestures { offset ->
                                                        if (size.width > 0) {
                                                            onSeekVoice((offset.x / size.width).coerceIn(0f, 1f))
                                                        }
                                                    }
                                                }
                                                .pointerInput(message.messageId) {
                                                    detectHorizontalDragGestures { change, _ ->
                                                        if (size.width > 0) {
                                                            onSeekVoice((change.position.x / size.width).coerceIn(0f, 1f))
                                                        }
                                                    }
                                                }
                                        ) {
                                            bars.forEachIndexed { idx, amp ->
                                                val barFrac = idx.toFloat() / bars.size
                                                val active = barFrac <= progress
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height((6 + amp * 22).dp)
                                                        .clip(RoundedCornerShape(50))
                                                        .background(
                                                            if (active) WaGreenAccent
                                                            else colors.textSecondary.copy(alpha = 0.42f)
                                                        )
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        val timeStr = if (isThisActive && playbackState.positionMs > 0L) {
                                            FormatUtils.formatDurationMs(playbackState.positionMs)
                                        } else {
                                            FormatUtils.formatDurationMs(message.mediaDurationMs)
                                        }
                                        Text(
                                            text = timeStr,
                                            fontSize = 11.sp,
                                            color = colors.textSecondary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = Color.Black.copy(alpha = if (colors.isDark) 0.25f else 0.08f),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(50))
                                            .clickable { onCycleVoiceSpeed() }
                                            .testTag("voice_speed_button_${message.messageId}")
                                    ) {
                                        Text(
                                            text = "${if (playbackState.speed % 1f == 0f) playbackState.speed.toInt().toString() else playbackState.speed}x",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            MessageType.DOCUMENT -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = if (colors.isDark) 0.2f else 0.06f))
                                        .padding(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Description, null, tint = WaGreenAccent, modifier = Modifier.size(30.dp))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = message.mediaFileName ?: stringResource(R.string.chat_preview_document),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = FormatUtils.formatBytes(message.mediaSizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                            }

                            MessageType.CONTACT_KEY -> {
                                val parts = message.text.split("|")
                                val cardName = parts.getOrNull(0).orEmpty().ifBlank { "PrivChat Peer" }
                                val cardKeyId = parts.getOrNull(1).orEmpty()
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = if (colors.isDark) 0.2f else 0.06f))
                                        .padding(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Badge, null, tint = WaGreenAccent, modifier = Modifier.size(30.dp))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(cardName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text(
                                            text = cardKeyId,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bottom-right timestamp + star + delivery ticks
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 2.dp)
                    ) {
                        if (message.isStarred) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = WaStarAmber,
                                modifier = Modifier.size(12.dp).padding(end = 2.dp)
                            )
                        }
                        if (message.isEdited) {
                            Text(
                                text = stringResource(R.string.message_edited_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary.copy(alpha = 0.85f),
                                fontStyle = FontStyle.Italic,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
                        Text(
                            text = FormatUtils.formatTime(message.timestamp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary.copy(alpha = 0.9f),
                            fontSize = 10.5.sp
                        )
                        if (isMe && !message.isDeleted) {
                            Spacer(modifier = Modifier.width(3.dp))
                            DeliveryTicksIcon(status = message.deliveryStatus, size = 15.dp)
                        }
                    }
                }
            }
                }
            }

            // Emoji reactions chip
            if (message.reactions.isNotEmpty() && !message.isDeleted) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (colors.isDark) Color(0xFF202C33) else Color.White,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(top = 4.dp, end = 6.dp)
                ) {
                    Text(
                        text = message.reactions.values.distinct().joinToString(" "),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        }
    }
}

@Composable
fun FullScreenMediaViewer(
    message: MessageUi,
    mediaVault: MediaVaultManager,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val videoFile by produceState<File?>(initialValue = null, key1 = message.mediaEncPath) {
        value = if (message.type == MessageType.VIDEO) {
            mediaVault.decryptToTempFile(message.mediaEncPath, "mp4")
        } else null
    }
    val isGif = message.mediaMimeType.equals("image/gif", ignoreCase = true)
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = message.mediaEncPath, key2 = isGif) {
        value = if (message.type == MessageType.IMAGE && !isGif) {
            val bytes = mediaVault.decryptToBytes(message.mediaEncPath)
            withContext(Dispatchers.Default) {
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
        } else null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (message.type == MessageType.VIDEO && videoFile != null) {
            FullScreenVideoPlayer(
                videoFile = videoFile!!,
                caption = message.text,
                onDismiss = onDismiss
            )
            return
        } else if (isGif) {
            EncryptedImageView(
                encPath = message.mediaEncPath,
                mediaVault = mediaVault,
                mimeType = message.mediaMimeType,
                contentDescription = message.text,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            if (newScale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    }
            )
        } else if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = message.text,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            if (newScale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    }
            )
        }

        // Top close bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.4f))
                .padding(4.dp)
                .align(Alignment.TopStart)
        ) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = Color.White
                )
            }
            Text(
                text = FormatUtils.formatTime(message.timestamp),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (message.text.isNotBlank()) {
            Text(
                text = message.text,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(16.dp)
            )
        }
    }
}
