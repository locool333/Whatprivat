package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.example.crypto.QrCodeGenerator
import com.example.data.MediaVaultManager
import com.example.data.MessageDeliveryStatus
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun EncryptedAvatar(
    encPath: String?,
    mediaVault: MediaVaultManager,
    name: String,
    size: Dp = 50.dp,
    isGroup: Boolean = false,
    showOnlineDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = WaTheme.colors
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = encPath) {
        value = if (!encPath.isNullOrBlank()) {
            val bytes = mediaVault.decryptToBytes(encPath)
            withContext(Dispatchers.Default) {
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
        } else null
    }

    Box(modifier = modifier.size(size)) {
        val initials = name.trim().split(" ")
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .take(2)
            .joinToString("")

        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(colors.avatarPlaceholderBg)
            ) {
                when {
                    isGroup -> Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = name,
                        tint = colors.avatarPlaceholderIcon,
                        modifier = Modifier.size(size * 0.56f)
                    )
                    initials.isNotEmpty() -> Text(
                        text = initials,
                        color = if (colors.isDark) Color.White else WaGreenAccent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = (size.value * 0.34f).sp
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = name,
                        tint = colors.avatarPlaceholderIcon,
                        modifier = Modifier.size(size * 0.6f)
                    )
                }
            }
        }

        if (showOnlineDot) {
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(colors.onlineGreen)
                    .border(2.dp, colors.navBarBg, CircleShape)
            )
        }
    }
}

@Composable
fun rememberGifImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }
}

@Composable
fun EncryptedImageView(
    encPath: String?,
    mediaVault: MediaVaultManager,
    contentDescription: String,
    mimeType: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    modifier: Modifier = Modifier
) {
    val isGif = mimeType.equals("image/gif", ignoreCase = true)
    val context = LocalContext.current
    val gifLoader = if (isGif) rememberGifImageLoader() else null

    val gifBytes by produceState<ByteArray?>(initialValue = null, key1 = encPath, key2 = isGif) {
        value = if (isGif && !encPath.isNullOrBlank()) {
            mediaVault.decryptToBytes(encPath)
        } else null
    }

    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = encPath, key2 = isGif) {
        value = if (!isGif && !encPath.isNullOrBlank()) {
            val bytes = mediaVault.decryptToBytes(encPath)
            withContext(Dispatchers.Default) {
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
        } else null
    }
    when {
        isGif && gifBytes != null && gifLoader != null -> {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(gifBytes)
                    .crossfade(false)
                    .build(),
                imageLoader = gifLoader,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = modifier
            )
        }
        bitmap != null -> {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = modifier
            )
        }
        else -> {
            Box(
                modifier = modifier.background(WaTheme.colors.avatarPlaceholderBg)
            )
        }
    }
}

@Composable
fun DeliveryTicksIcon(
    status: MessageDeliveryStatus,
    size: Dp = 16.dp,
    tintOverride: Color? = null,
    modifier: Modifier = Modifier
) {
    val colors = WaTheme.colors
    val (icon, tint) = when (status) {
        MessageDeliveryStatus.PENDING -> Icons.Rounded.Schedule to (tintOverride ?: colors.sentTick)
        MessageDeliveryStatus.SENT -> Icons.Rounded.Done to (tintOverride ?: colors.sentTick)
        MessageDeliveryStatus.DELIVERED -> Icons.Rounded.DoneAll to (tintOverride ?: colors.sentTick)
        MessageDeliveryStatus.READ -> Icons.Rounded.DoneAll to colors.readTick
    }
    Icon(
        imageVector = icon,
        contentDescription = status.name,
        tint = tint,
        modifier = modifier.size(size)
    )
}

@Composable
fun QrCodeCanvas(
    content: String,
    size: Dp = 220.dp,
    modifier: Modifier = Modifier
) {
    val matrix = remember(content) {
        QrCodeGenerator.encode(content)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .padding(14.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val n = matrix.size
            val cellSize = this.size.width / n
            for (y in 0 until n) {
                for (x in 0 until n) {
                    if (matrix[y][x]) {
                        drawRect(
                            color = Color(0xFF111B21),
                            topLeft = Offset(x * cellSize, y * cellSize),
                            size = Size(cellSize + 0.6f, cellSize + 0.6f)
                        )
                    }
                }
            }
        }
    }
}
