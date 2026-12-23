package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.components.FormatUtils
import com.example.ui.components.rememberGifImageLoader
import com.example.ui.theme.WaGreenBright
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class CropPreset(val labelRes: Int, val ratio: Float?) {
    FREE(R.string.crop_free, null),
    SQUARE(R.string.crop_square, 1f),
    PORTRAIT(R.string.crop_portrait, 0.8f)
}

@Composable
fun MediaSendPreviewScreen(
    sourceUri: Uri,
    isVideo: Boolean,
    onCancel: () -> Unit,
    onSendEditedImage: (File, String) -> Unit,
    onSendVideo: (Uri, String) -> Unit
) {
    BackHandler(onBack = onCancel)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var caption by remember { mutableStateOf("") }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var cropPreset by remember { mutableStateOf(CropPreset.FREE) }
    var isProcessing by remember { mutableStateOf(false) }
    val isGif = remember(sourceUri, isVideo) {
        !isVideo && context.contentResolver.getType(sourceUri).equals("image/gif", ignoreCase = true)
    }
    val gifLoader = if (isGif) rememberGifImageLoader() else null

    val previewBitmap by produceState<Bitmap?>(initialValue = null, sourceUri, isVideo, isGif, rotationDegrees, cropPreset) {
        value = withContext(Dispatchers.IO) {
            when {
                isGif -> null
                isVideo -> runCatching {
                    val retriever = MediaMetadataRetriever()
                    retriever.setDataSource(context, sourceUri)
                    val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    retriever.release()
                    frame
                }.getOrNull()
                else -> loadAndTransformBitmap(context, sourceUri, rotationDegrees, cropPreset.ratio, maxDim = 1280)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .imePadding()
    ) {
        // Preview Canvas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 80.dp, bottom = 110.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = previewBitmap
            if (isGif && gifLoader != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(sourceUri)
                        .crossfade(false)
                        .build(),
                    imageLoader = gifLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else if (bmp != null) {
                Box(contentAlignment = Alignment.Center) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (cropPreset.ratio != null && !isVideo) {
                                    Modifier.aspectRatio(cropPreset.ratio!!)
                                } else Modifier
                            )
                            .padding(horizontal = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    if (isVideo) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.video_play),
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                }
            } else {
                CircularProgressIndicator(color = WaGreenBright)
            }
        }

        // Top toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("media_editor_close_btn")
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cancel_button),
                    tint = Color.White
                )
            }
            if (!isVideo && !isGif) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CropPreset.entries.forEach { preset ->
                        val active = cropPreset == preset
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (active) WaGreenBright else Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { cropPreset = preset }
                                .testTag("crop_preset_${preset.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (active) {
                                    Icon(Icons.Rounded.Crop, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Text(
                                    text = stringResource(preset.labelRes),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { rotationDegrees = (rotationDegrees + 90) % 360 },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("media_editor_rotate_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = stringResource(R.string.media_editor_rotate),
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // Bottom caption & send bar
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(26.dp),
                color = Color(0xFF202C33)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (caption.isEmpty()) {
                        Text(
                            text = stringResource(R.string.caption_hint),
                            color = Color(0xFF8696A0),
                            fontSize = 16.sp
                        )
                    }
                    BasicTextField(
                        value = caption,
                        onValueChange = { caption = it.take(500) },
                        textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                        cursorBrush = SolidColor(WaGreenBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("media_editor_caption_input")
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            FloatingActionButton(
                onClick = {
                    if (isProcessing) return@FloatingActionButton
                    if (isVideo || isGif) {
                        onSendVideo(sourceUri, caption.trim())
                    } else {
                        isProcessing = true
                        scope.launch {
                            val file = withContext(Dispatchers.IO) {
                                val bmp = loadAndTransformBitmap(context, sourceUri, rotationDegrees, cropPreset.ratio, maxDim = 1080)
                                    ?: return@withContext null
                                val out = File(context.cacheDir, "edited_${System.currentTimeMillis()}.jpg")
                                // Compress under ~420 KB so it also transmits smoothly over Cloud Server Mode
                                var quality = 85
                                do {
                                    FileOutputStream(out).use { fos ->
                                        bmp.compress(Bitmap.CompressFormat.JPEG, quality, fos)
                                    }
                                    quality -= 12
                                } while (out.length() > 420_000L && quality >= 35)
                                out
                            }
                            isProcessing = false
                            if (file != null) {
                                onSendEditedImage(file, caption.trim())
                            } else {
                                onCancel()
                            }
                        }
                    }
                },
                containerColor = WaGreenBright,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier
                    .size(52.dp)
                    .testTag("media_editor_send_btn")
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.media_editor_send)
                    )
                }
            }
        }
    }
}

@Composable
fun FullScreenVideoPlayer(
    videoFile: File,
    caption: String,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    var isPlaying by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<android.media.MediaPlayer?>(null) }

    LaunchedEffect(isPlaying, videoViewRef) {
        while (true) {
            val vv = videoViewRef
            if (vv != null && vv.isPlaying) {
                currentPosMs = vv.currentPosition.toLong()
            }
            delay(250L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoPath(videoFile.absolutePath)
                    setMediaController(null)
                    setOnPreparedListener { mp ->
                        mediaPlayerRef = mp
                        mp.isLooping = false
                        durationMs = mp.duration.toLong().coerceAtLeast(1L)
                        start()
                        isPlaying = true
                    }
                    setOnCompletionListener {
                        isPlaying = false
                        currentPosMs = durationMs
                    }
                    videoViewRef = this
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .align(Alignment.Center)
                .clickable {
                    val vv = videoViewRef ?: return@clickable
                    if (vv.isPlaying) {
                        vv.pause()
                        isPlaying = false
                    } else {
                        if (currentPosMs >= durationMs - 200L) vv.seekTo(0)
                        vv.start()
                        isPlaying = true
                    }
                }
        )

        // Top controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("video_player_close_btn")
            ) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
            }
            IconButton(
                onClick = {
                    val nextMute = !isMuted
                    isMuted = nextMute
                    val vol = if (nextMute) 0f else 1f
                    runCatching { mediaPlayerRef?.setVolume(vol, vol) }
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("video_player_mute_btn")
            ) {
                Icon(
                    if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = stringResource(if (isMuted) R.string.video_unmute else R.string.video_mute),
                    tint = Color.White
                )
            }
        }

        // Bottom controls & scrubber
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (caption.isNotBlank()) {
                Text(
                    text = caption,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val vv = videoViewRef ?: return@IconButton
                        if (vv.isPlaying) {
                            vv.pause()
                            isPlaying = false
                        } else {
                            if (currentPosMs >= durationMs - 200L) vv.seekTo(0)
                            vv.start()
                            isPlaying = true
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("video_player_play_pause_btn")
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (isPlaying) R.string.video_pause else R.string.video_play),
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Slider(
                    value = (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction ->
                        val target = (fraction * durationMs).toLong()
                        currentPosMs = target
                        videoViewRef?.seekTo(target.toInt())
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = WaGreenBright,
                        activeTrackColor = WaGreenBright,
                        inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${FormatUtils.formatDurationMs(currentPosMs)} / ${FormatUtils.formatDurationMs(durationMs)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

private fun loadAndTransformBitmap(
    context: Context,
    uri: Uri,
    rotationDegrees: Int,
    targetRatio: Float?,
    maxDim: Int
): Bitmap? {
    val raw = runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return null

    // Apply rotation
    val rotated = if (rotationDegrees % 360 != 0) {
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    } else raw

    // Apply aspect crop if requested
    val cropped = if (targetRatio != null && rotated.width > 0 && rotated.height > 0) {
        val curRatio = rotated.width.toFloat() / rotated.height.toFloat()
        if (curRatio > targetRatio) {
            val newW = (rotated.height * targetRatio).toInt().coerceAtLeast(1)
            val startX = (rotated.width - newW) / 2
            Bitmap.createBitmap(rotated, startX, 0, newW, rotated.height)
        } else {
            val newH = (rotated.width / targetRatio).toInt().coerceAtLeast(1)
            val startY = (rotated.height - newH) / 2
            Bitmap.createBitmap(rotated, 0, startY, rotated.width, newH)
        }
    } else rotated

    // Scale down to maxDim
    val maxSide = maxOf(cropped.width, cropped.height)
    return if (maxSide > maxDim) {
        val scale = maxDim.toFloat() / maxSide.toFloat()
        Bitmap.createScaledBitmap(
            cropped,
            (cropped.width * scale).toInt().coerceAtLeast(1),
            (cropped.height * scale).toInt().coerceAtLeast(1),
            true
        )
    } else cropped
}
