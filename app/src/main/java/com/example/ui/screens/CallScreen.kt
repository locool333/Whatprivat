package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

@Composable
fun CallScreen(
    session: ActiveCallSession,
    viewModel: PrivChatViewModel
) {
    BackHandler { viewModel.endActiveCall() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val remoteVideoFrame by viewModel.remoteVideoFrame.collectAsStateWithLifecycle()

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

    LaunchedEffect(hasMicPerm) {
        viewModel.updateCallMicPermission(hasMicPerm)
    }

    val pulse = rememberInfiniteTransition(label = "ring_pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "scale"
    )

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var activeCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeCameraProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    val shouldStreamVideo = session.isVideo &&
        session.isCameraEnabled &&
        hasCamPerm &&
        (session.status == ActiveCallStatus.CONNECTED || session.status == ActiveCallStatus.SELF_TEST_ACTIVE)

    LaunchedEffect(
        previewViewRef,
        session.isVideo,
        session.isCameraEnabled,
        session.useFrontCamera,
        shouldStreamVideo,
        hasCamPerm
    ) {
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!session.isVideo || !session.isCameraEnabled || !hasCamPerm) {
            runCatching { activeCameraProvider?.unbindAll() }
            return@LaunchedEffect
        }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                activeCameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(pv.surfaceProvider)
                }
                val selector = if (session.useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                if (shouldStreamVideo) {
                    var lastFrameSentMs = 0L
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()
                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        try {
                            val now = System.currentTimeMillis()
                            if (now - lastFrameSentMs >= 130L) {
                                lastFrameSentMs = now
                                val jpeg = encodeImageProxyToJpeg(imageProxy)
                                if (jpeg != null && jpeg.isNotEmpty()) {
                                    viewModel.sendCallVideoFrame(jpeg)
                                }
                            }
                        } finally {
                            imageProxy.close()
                        }
                    }
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                } else {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview)
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(WaCallGradientTop, WaCallGradientBottom))
            )
    ) {
        // Remote participant decrypted video stream (full-screen when received)
        val remoteBitmap = remoteVideoFrame
        if (session.isVideo && remoteBitmap != null) {
            Image(
                bitmap = remoteBitmap.asImageBitmap(),
                contentDescription = session.peerName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.18f))
            )
        }

        // Local CameraX preview (full-screen until remote frame arrives, then compact PiP)
        if (session.isVideo && session.isCameraEnabled && hasCamPerm) {
            val isPip = remoteBitmap != null
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        previewViewRef = this
                    }
                },
                update = { pv ->
                    if (previewViewRef !== pv) previewViewRef = pv
                },
                modifier = if (isPip) {
                    Modifier
                        .zIndex(2f)
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 56.dp, end = 16.dp)
                        .width(108.dp)
                        .height(152.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                } else {
                    Modifier.fillMaxSize()
                }
            )
            if (!isPip) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f))
                )
            }
        } else {
            previewViewRef = null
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

            // Avatar pulse when audio call or neither camera/remote video is active
            if ((!session.isVideo || !session.isCameraEnabled || !hasCamPerm) && remoteBitmap == null) {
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

private fun encodeImageProxyToJpeg(image: ImageProxy, maxDim: Int = 240, quality: Int = 45): ByteArray? {
    if (image.format != ImageFormat.YUV_420_888 || image.planes.size < 3) return null
    val width = image.width
    val height = image.height
    val yPlane = image.planes[0]
    val uPlane = image.planes[1]
    val vPlane = image.planes[2]

    val nv21 = ByteArray(width * height * 3 / 2)

    val yBuf = yPlane.buffer
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    var pos = 0
    for (row in 0 until height) {
        val rowOffset = row * yRowStride
        if (yPixelStride == 1) {
            yBuf.position(rowOffset)
            yBuf.get(nv21, pos, width)
            pos += width
        } else {
            for (col in 0 until width) {
                nv21[pos++] = yBuf.get(rowOffset + col * yPixelStride)
            }
        }
    }

    val uvWidth = width / 2
    val uvHeight = height / 2
    val uBuf = uPlane.buffer
    val vBuf = vPlane.buffer
    val uRowStride = uPlane.rowStride
    val vRowStride = vPlane.rowStride
    val uPixelStride = uPlane.pixelStride
    val vPixelStride = vPlane.pixelStride

    for (row in 0 until uvHeight) {
        val uRowOff = row * uRowStride
        val vRowOff = row * vRowStride
        for (col in 0 until uvWidth) {
            nv21[pos++] = vBuf.get(vRowOff + col * vPixelStride)
            nv21[pos++] = uBuf.get(uRowOff + col * uPixelStride)
        }
    }

    val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
    val rawJpegOut = ByteArrayOutputStream()
    if (!yuvImage.compressToJpeg(Rect(0, 0, width, height), 60, rawJpegOut)) return null
    val rawBytes = rawJpegOut.toByteArray()

    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
    val rot = image.imageInfo.rotationDegrees
    val rotated = if (rot != 0) {
        val m = Matrix().apply { postRotate(rot.toFloat()) }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }

    val curMax = maxOf(rotated.width, rotated.height)
    val scaled = if (curMax > maxDim) {
        val scale = maxDim.toFloat() / curMax.toFloat()
        val targetW = (rotated.width * scale).toInt().coerceAtLeast(16)
        val targetH = (rotated.height * scale).toInt().coerceAtLeast(16)
        Bitmap.createScaledBitmap(rotated, targetW, targetH, true).also {
            if (it !== rotated) rotated.recycle()
        }
    } else {
        rotated
    }

    val finalOut = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, quality, finalOut)
    scaled.recycle()
    return finalOut.toByteArray()
}
