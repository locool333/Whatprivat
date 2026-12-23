package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.media.ActiveCallSession
import com.example.media.ActiveCallStatus
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.theme.WaCallGradientBottom
import com.example.ui.theme.WaCallGradientTop
import com.example.ui.theme.WaCallRed
import com.example.ui.theme.WaGreenAccent

@Composable
fun CallScreen(
    session: ActiveCallSession,
    viewModel: PrivChatViewModel
) {
    BackHandler { viewModel.endActiveCall() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCamPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasMicPerm = results[Manifest.permission.RECORD_AUDIO] ?: hasMicPerm
        hasCamPerm = results[Manifest.permission.CAMERA] ?: hasCamPerm
    }

    LaunchedEffect(Unit) {
        val needed = buildList {
            if (!hasMicPerm) add(Manifest.permission.RECORD_AUDIO)
            if (session.isVideo && !hasCamPerm) add(Manifest.permission.CAMERA)
        }
        if (needed.isNotEmpty()) permLauncher.launch(needed.toTypedArray())
    }

    val pulse = rememberInfiniteTransition(label = "ring_pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(WaCallGradientTop, WaCallGradientBottom))
            )
    ) {
        // Real CameraX preview for Video Calls when camera enabled
        var activeCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
        DisposableEffect(session.isVideo, session.isCameraEnabled, hasCamPerm) {
            onDispose {
                runCatching { activeCameraProvider?.unbindAll() }
            }
        }
        if (session.isVideo && session.isCameraEnabled && hasCamPerm) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                },
                update = { previewView ->
                    val providerFuture = ProcessCameraProvider.getInstance(context)
                    providerFuture.addListener({
                        runCatching {
                            val provider = providerFuture.get()
                            activeCameraProvider = provider
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            val selector = if (session.useFrontCamera) {
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            } else {
                                CameraSelector.DEFAULT_BACK_CAMERA
                            }
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, selector, preview)
                        }
                    }, ContextCompat.getMainExecutor(context))
                },
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f))
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            // Top E2EE badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.call_e2ee_label),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Spacer(modifier = Modifier.height(34.dp))

            Text(
                text = session.peerName,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            val statusText = when (session.status) {
                ActiveCallStatus.WAITING_PEER -> stringResource(R.string.call_waiting_peer)
                ActiveCallStatus.INCOMING_RINGING -> stringResource(R.string.call_ringing)
                ActiveCallStatus.CONNECTED -> "${stringResource(R.string.call_connected)} • ${FormatUtils.formatDurationSeconds(session.elapsedSeconds)}"
                ActiveCallStatus.SELF_TEST_ACTIVE -> "${stringResource(R.string.call_self_preview)} • ${FormatUtils.formatDurationSeconds(session.elapsedSeconds)}"
                else -> stringResource(R.string.call_ended)
            }
            Text(
                text = statusText,
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(modifier = Modifier.weight(1f))

            // Avatar pulse when audio call or camera off
            if (!session.isVideo || !session.isCameraEnabled || !hasCamPerm) {
                Box(contentAlignment = Alignment.Center) {
                    if (session.status == ActiveCallStatus.WAITING_PEER || session.status == ActiveCallStatus.INCOMING_RINGING) {
                        Box(
                            modifier = Modifier
                                .size(176.dp)
                                .scale(ringScale)
                                .clip(CircleShape)
                                .background(WaGreenAccent.copy(alpha = 0.16f))
                        )
                    }
                    EncryptedAvatar(
                        encPath = session.peerAvatarEncPath,
                        mediaVault = viewModel.mediaVault,
                        name = session.peerName,
                        size = 136.dp
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Bottom WhatsApp Call Controls Bar
            Surface(
                color = Color(0xFF1A262D).copy(alpha = 0.9f),
                shape = RoundedCornerShape(32.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                ) {
                    if (session.status == ActiveCallStatus.INCOMING_RINGING) {
                        CallControlCircle(
                            icon = Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.cd_end_call),
                            bgColor = WaCallRed,
                            onClick = { viewModel.endActiveCall() }
                        )
                        CallControlCircle(
                            icon = Icons.Rounded.Call,
                            contentDescription = stringResource(R.string.cd_accept_call),
                            bgColor = WaGreenAccent,
                            onClick = { viewModel.acceptIncomingCall(hasMicPerm) }
                        )
                    } else {
                        CallControlCircle(
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = stringResource(R.string.cd_speaker),
                            bgColor = if (session.isSpeakerOn) Color.White else Color(0xFF2D3B42),
                            iconTint = if (session.isSpeakerOn) Color(0xFF111B21) else Color.White,
                            onClick = { viewModel.callEngine.toggleSpeaker() }
                        )
                        CallControlCircle(
                            icon = if (session.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                            contentDescription = stringResource(R.string.cd_toggle_camera),
                            bgColor = if (session.isCameraEnabled) Color.White else Color(0xFF2D3B42),
                            iconTint = if (session.isCameraEnabled) Color(0xFF111B21) else Color.White,
                            onClick = { viewModel.callEngine.toggleCamera() }
                        )
                        if (session.isVideo && session.isCameraEnabled) {
                            CallControlCircle(
                                icon = Icons.Rounded.Cameraswitch,
                                contentDescription = stringResource(R.string.cd_flip_camera),
                                bgColor = Color(0xFF2D3B42),
                                onClick = { viewModel.callEngine.flipCamera() }
                            )
                        }
                        CallControlCircle(
                            icon = if (session.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            contentDescription = stringResource(R.string.cd_mute),
                            bgColor = if (session.isMuted) Color.White else Color(0xFF2D3B42),
                            iconTint = if (session.isMuted) Color(0xFF111B21) else Color.White,
                            onClick = { viewModel.callEngine.toggleMute() }
                        )
                        CallControlCircle(
                            icon = Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.cd_end_call),
                            bgColor = WaCallRed,
                            onClick = { viewModel.endActiveCall() },
                            modifier = Modifier.testTag("call_end_button")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallControlCircle(
    icon: ImageVector,
    contentDescription: String,
    bgColor: Color,
    iconTint: Color = Color.White,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(25.dp)
        )
    }
}
