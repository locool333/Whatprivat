package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MediaVaultManager
import com.example.data.MessageUi
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaGreenPrimary
import com.example.ui.theme.WaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private val TrayEmojis = listOf(
    "😀", "😃", "😄", "😁", "😅", "😂", "🤣", "😊",
    "😍", "🥰", "😘", "😎", "🥳", "🤗", "🤔", "😴",
    "👍", "👎", "👏", "🙌", "🙏", "🤝", "💪", "👋",
    "❤️", "💚", "🧡", "💜", "💖", "💔", "🔥", "✨",
    "🎉", "🎂", "💐", "☕", "☀️", "🌙", "🚀", "🏆",
    "🔒", "🛡️", "🔑", "✅", "💯", "📌", "🎵", "📸"
)

enum class TrayTab {
    EMOJI, STICKERS, GIFS
}

enum class StickerCutShape {
    CIRCLE, ROUNDED
}

@Composable
fun StickerAndGifTray(
    mediaVault: MediaVaultManager,
    customStickerPaths: List<String>,
    recentGifMessages: List<MessageUi>,
    onPickEmoji: (String) -> Unit,
    onSendBuiltinSticker: (String) -> Unit,
    onSendCustomSticker: (String) -> Unit,
    onCreateCustomSticker: (ByteArray) -> Unit,
    onPickGifUri: (Uri) -> Unit,
    onResendExistingGif: (MessageUi) -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    var activeTab by remember { mutableStateOf(TrayTab.EMOJI) }
    var selectedPackIndex by remember { mutableIntStateOf(0) }
    var pendingStickerSourceUri by remember { mutableStateOf<Uri?>(null) }

    val stickerPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pendingStickerSourceUri = uri
    }

    val gifPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickGifUri(uri)
    }

    Surface(
        color = colors.composerPillBg,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top 3-tab selector (Emoji | Stickers | GIFs)
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                listOf(
                    TrayTab.EMOJI to R.string.tray_tab_emoji,
                    TrayTab.STICKERS to R.string.tray_tab_stickers,
                    TrayTab.GIFS to R.string.tray_tab_gif
                ).forEach { (tab, labelRes) ->
                    val selected = activeTab == tab
                    Surface(
                        color = if (selected) colors.chipSelectedBg else Color.Transparent,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { activeTab = tab }
                            .testTag("tray_tab_${tab.name.lowercase()}")
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) colors.chipSelectedText else colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            when (activeTab) {
                TrayTab.EMOJI -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(8),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                    ) {
                        items(TrayEmojis) { emoji ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable { onPickEmoji(emoji) }
                            ) {
                                Text(text = emoji, fontSize = 24.sp)
                            }
                        }
                    }
                }

                TrayTab.STICKERS -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(246.dp)
                    ) {
                        // Pack selector strip + Create Sticker button
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item {
                                Surface(
                                    color = WaGreenPrimary,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            stickerPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                        .testTag("sticker_create_button")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.sticker_create_btn),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            items(StickerCatalog.packs.size) { index ->
                                val pack = StickerCatalog.packs[index]
                                val selected = selectedPackIndex == index
                                Surface(
                                    color = if (selected) colors.chipSelectedBg else colors.searchPillBg,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { selectedPackIndex = index }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(pack.iconEmoji, fontSize = 14.sp)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(pack.titleRes),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) colors.chipSelectedText else colors.textPrimary
                                        )
                                    }
                                }
                            }
                        }

                        val activePack = StickerCatalog.packs[selectedPackIndex.coerceIn(0, StickerCatalog.packs.lastIndex)]
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (selectedPackIndex == 0 && customStickerPaths.isNotEmpty()) {
                                items(customStickerPaths, key = { it }) { encPath ->
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(76.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { onSendCustomSticker(encPath) }
                                    ) {
                                        EncryptedImageView(
                                            encPath = encPath,
                                            mediaVault = mediaVault,
                                            contentDescription = stringResource(R.string.chat_preview_sticker),
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                            items(activePack.stickers, key = { it.id }) { spec ->
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { onSendBuiltinSticker(spec.id) }
                                        .padding(2.dp)
                                        .testTag("sticker_item_${spec.id}")
                                ) {
                                    AnimatedStickerGraphic(stickerId = spec.id, size = 74.dp)
                                }
                            }
                        }
                    }
                }

                TrayTab.GIFS -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(236.dp)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Surface(
                            color = colors.chipSelectedBg,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, null, tint = WaGreenAccent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.gif_zero_track_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.chipSelectedText
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                gifPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = WaGreenPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("gif_pick_device_button")
                        ) {
                            Icon(Icons.Rounded.GifBox, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.gif_pick_device))
                        }
                        if (recentGifMessages.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(recentGifMessages.distinctBy { it.mediaEncPath }, key = { it.messageId }) { gifMsg ->
                                    Box(
                                        modifier = Modifier
                                            .size(84.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, colors.divider, RoundedCornerShape(12.dp))
                                            .clickable { onResendExistingGif(gifMsg) }
                                    ) {
                                        EncryptedImageView(
                                            encPath = gifMsg.mediaEncPath,
                                            mediaVault = mediaVault,
                                            mimeType = gifMsg.mediaMimeType,
                                            contentDescription = "GIF",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingStickerSourceUri?.let { srcUri ->
        PhotoStickerMakerDialog(
            context = context,
            sourceUri = srcUri,
            onDismiss = { pendingStickerSourceUri = null },
            onSaveSticker = { pngBytes ->
                pendingStickerSourceUri = null
                onCreateCustomSticker(pngBytes)
            }
        )
    }
}

@Composable
private fun PhotoStickerMakerDialog(
    context: Context,
    sourceUri: Uri,
    onDismiss: () -> Unit,
    onSaveSticker: (ByteArray) -> Unit
) {
    var shape by remember { mutableStateOf(StickerCutShape.CIRCLE) }
    var whiteBorder by remember { mutableStateOf(true) }

    val previewBitmap by produceState<Bitmap?>(initialValue = null, sourceUri, shape, whiteBorder) {
        value = withContext(Dispatchers.Default) {
            renderStickerPngBitmap(context, sourceUri, shape, whiteBorder)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sticker_maker_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(164.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF1F2C34).copy(alpha = 0.14f))
                ) {
                    previewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = stringResource(R.string.sticker_maker_title),
                            modifier = Modifier.size(144.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = shape == StickerCutShape.CIRCLE,
                        onClick = { shape = StickerCutShape.CIRCLE },
                        label = { Text(stringResource(R.string.sticker_shape_circle)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = WaTheme.colors.chipSelectedBg)
                    )
                    FilterChip(
                        selected = shape == StickerCutShape.ROUNDED,
                        onClick = { shape = StickerCutShape.ROUNDED },
                        label = { Text(stringResource(R.string.sticker_shape_rounded)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = WaTheme.colors.chipSelectedBg)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.sticker_white_border),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = whiteBorder,
                        onCheckedChange = { whiteBorder = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = WaGreenAccent)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val bmp = previewBitmap ?: return@Button
                    val bos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, bos)
                    onSaveSticker(bos.toByteArray())
                },
                enabled = previewBitmap != null,
                colors = ButtonDefaults.buttonColors(containerColor = WaGreenPrimary)
            ) {
                Text(stringResource(R.string.sticker_save_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel_button))
            }
        }
    )
}

private fun renderStickerPngBitmap(
    context: Context,
    uri: Uri,
    shape: StickerCutShape,
    whiteBorder: Boolean
): Bitmap? {
    val raw = runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return null

    val size = 384
    val minSide = minOf(raw.width, raw.height).coerceAtLeast(1)
    val startX = (raw.width - minSide) / 2
    val startY = (raw.height - minSide) / 2
    val square = Bitmap.createBitmap(raw, startX, startY, minSide, minSide)
    val scaled = Bitmap.createScaledBitmap(square, size, size, true)

    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val pad = if (whiteBorder) 14f else 4f
    val rect = RectF(pad, pad, size - pad, size - pad)

    val clipPath = Path().apply {
        if (shape == StickerCutShape.CIRCLE) {
            addOval(rect, Path.Direction.CW)
        } else {
            addRoundRect(rect, 72f, 72f, Path.Direction.CW)
        }
    }

    if (whiteBorder) {
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.FILL
        }
        val outerRect = RectF(2f, 2f, size - 2f, size - 2f)
        val borderPath = Path().apply {
            if (shape == StickerCutShape.CIRCLE) {
                addOval(outerRect, Path.Direction.CW)
            } else {
                addRoundRect(outerRect, 80f, 80f, Path.Direction.CW)
            }
        }
        canvas.drawPath(borderPath, borderPaint)
    }

    canvas.save()
    canvas.clipPath(clipPath)
    canvas.drawBitmap(scaled, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
    return out
}
