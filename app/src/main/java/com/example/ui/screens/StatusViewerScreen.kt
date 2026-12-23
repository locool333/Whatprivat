package com.example.ui.screens

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.StatusGroupUi
import com.example.data.StatusType
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.EncryptedImageView
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun StatusViewerScreen(
    group: StatusGroupUi,
    viewModel: PrivChatViewModel,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val ownerAvatarEncPath = remember(group.ownerKeyId, group.isMine, profile.avatarEncPath, contacts) {
        if (group.isMine) profile.avatarEncPath
        else contacts.firstOrNull { it.keyId == group.ownerKeyId }?.avatarEncPath
    }
    var currentIndex by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }

    val statuses = group.statuses
    if (statuses.isEmpty()) {
        onDismiss()
        return
    }
    val safeIndex = currentIndex.coerceIn(0, statuses.lastIndex)
    val status = statuses[safeIndex]

    LaunchedEffect(safeIndex, status.statusId) {
        viewModel.markStatusViewed(status.statusId)
        progress = 0f
        val steps = 100
        repeat(steps) { i ->
            delay(50L)
            progress = (i + 1) / steps.toFloat()
        }
        if (safeIndex < statuses.lastIndex) {
            currentIndex = safeIndex + 1
        } else {
            onDismiss()
        }
    }

    val videoFile by produceState<File?>(initialValue = null, key1 = status.mediaEncPath) {
        value = if (status.type == StatusType.VIDEO) {
            viewModel.mediaVault.decryptToTempFile(status.mediaEncPath, "mp4")
        } else null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (status.type == StatusType.TEXT) Color(status.backgroundColorHex) else Color.Black
            )
            .pointerInput(safeIndex, statuses.size) {
                detectTapGestures { offset ->
                    if (offset.x < size.width / 3f) {
                        if (safeIndex > 0) currentIndex = safeIndex - 1
                    } else {
                        if (safeIndex < statuses.lastIndex) currentIndex = safeIndex + 1 else onDismiss()
                    }
                }
            }
    ) {
        when (status.type) {
            StatusType.TEXT -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp)
                ) {
                    Text(
                        text = status.caption,
                        color = Color.White,
                        fontSize = 26.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }
            StatusType.IMAGE -> {
                EncryptedImageView(
                    encPath = status.mediaEncPath,
                    mediaVault = viewModel.mediaVault,
                    contentDescription = status.caption,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            StatusType.VIDEO -> {
                if (videoFile != null) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(Uri.fromFile(videoFile))
                                setOnPreparedListener { start() }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.Center)
                    )
                }
            }
        }

        // Top overlay gradient + progress bars + header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .align(Alignment.TopCenter)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                statuses.forEachIndexed { idx, _ ->
                    val segProgress = when {
                        idx < safeIndex -> 1f
                        idx == safeIndex -> progress
                        else -> 0f
                    }
                    LinearProgressIndicator(
                        progress = { segProgress },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.35f),
                        modifier = Modifier
                            .weight(1f)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = Color.White)
                }
                EncryptedAvatar(
                    encPath = ownerAvatarEncPath,
                    mediaVault = viewModel.mediaVault,
                    name = group.ownerName,
                    size = 38.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.ownerName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = FormatUtils.formatChatListTime(context, status.timestamp),
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (group.isMine) {
                    IconButton(onClick = {
                        viewModel.deleteStatus(status.statusId)
                        if (statuses.size <= 1) onDismiss()
                    }) {
                        Icon(Icons.Rounded.Delete, stringResource(R.string.status_delete), tint = Color.White)
                    }
                }
            }
        }

        // Bottom caption / E2EE footer
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                    )
                )
                .navigationBarsPadding()
                .padding(16.dp)
                .align(Alignment.BottomCenter)
        ) {
            if (status.type != StatusType.TEXT && status.caption.isNotBlank()) {
                Text(
                    text = status.caption,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(12.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.status_expires_note),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}
