package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.InsertEmoticon
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.MessageType
import com.example.data.MessageUi
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaRecordingRed
import com.example.ui.theme.WaTheme
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import com.example.ui.components.StickerAndGifTray
import com.example.ui.components.WallpaperPickerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val QuickReactions = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(
    conversationId: String,
    viewModel: PrivChatViewModel,
    onBack: () -> Unit,
    onOpenContactInfo: (String) -> Unit,
    onOpenPrivacyProof: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val conv = remember(conversations, conversationId) {
        conversations.firstOrNull { it.conversationId == conversationId }
    }
    val messages by viewModel.observeMessages(conversationId).collectAsStateWithLifecycle(initialValue = emptyList())
    val recordingState by viewModel.voiceRecordingState.collectAsStateWithLifecycle()
    val playbackState by viewModel.voicePlaybackState.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()

    LaunchedEffect(voiceError) {
        val err = voiceError
        if (!err.isNullOrBlank()) {
            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
            viewModel.clearVoiceError()
        }
    }

    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val typingPeers by viewModel.typingPeerKeyIds.collectAsStateWithLifecycle()
    val isPeerTyping = conv?.peerKeyId != null && conv.peerKeyId in typingPeers

    var inputText by remember(conversationId) { mutableStateOf("") }
    var draftHydrated by remember(conversationId) { mutableStateOf(false) }
    val latestInputText by rememberUpdatedState(inputText)
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<MessageUi?>(null) }
    var editingMessage by remember { mutableStateOf<MessageUi?>(null) }
    var showForwardDialogForMessage by remember { mutableStateOf<MessageUi?>(null) }
    var selectedMessage by remember { mutableStateOf<MessageUi?>(null) }
    var mediaViewerTarget by remember { mutableStateOf<MessageUi?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showEmojiTray by remember { mutableStateOf(false) }
    var showWallpaperDialog by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var pendingMediaPreview by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }

    val displayedMessages = remember(messages, isSearching, searchQuery) {
        if (!isSearching || searchQuery.isBlank()) {
            messages
        } else {
            val q = searchQuery.trim().lowercase()
            messages.filter { msg ->
                !msg.isDeleted && (
                    msg.text.lowercase().contains(q) ||
                        msg.mediaFileName.orEmpty().lowercase().contains(q)
                    )
            }
        }
    }

    val recentGifMessages = remember(messages) {
        messages.filter {
            it.type == MessageType.IMAGE &&
                it.mediaMimeType.equals("image/gif", ignoreCase = true) &&
                !it.isDeleted
        }.takeLast(12).reversed()
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val showScrollToBottom by remember {
        derivedStateOf { listState.canScrollForward }
    }

    LaunchedEffect(conv?.conversationId, conv?.draftText) {
        if (!draftHydrated && conv != null) {
            if (inputText.isEmpty() && conv.draftText.isNotEmpty()) {
                inputText = conv.draftText
            }
            draftHydrated = true
        }
    }

    DisposableEffect(conversationId) {
        viewModel.setActiveConversation(conversationId)
        onDispose {
            viewModel.setActiveConversation(null)
            viewModel.saveDraft(conversationId, latestInputText)
            viewModel.voiceHelper.stopPlayback()
        }
    }

    LaunchedEffect(messages.size, isSearching) {
        if (!isSearching && messages.isNotEmpty()) {
            val targetIdx = messages.lastIndex + 1
            if (targetIdx >= 0) {
                runCatching { listState.animateScrollToItem(targetIdx) }
            }
        }
    }

    BackHandler(enabled = selectedMessage != null || showEmojiTray || isSearching || editingMessage != null || showForwardDialogForMessage != null) {
        when {
            selectedMessage != null -> selectedMessage = null
            showForwardDialogForMessage != null -> showForwardDialogForMessage = null
            editingMessage != null -> {
                editingMessage = null
                inputText = ""
            }
            showEmojiTray -> showEmojiTray = false
            isSearching -> {
                isSearching = false
                searchQuery = ""
            }
        }
    }

    // Launchers (zero broad storage permissions — Play Policy compliant!)
    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val isVid = mime.startsWith("video/")
            pendingMediaPreview = uri to isVid
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.sendMediaFromUri(conversationId, uri, forcedType = MessageType.DOCUMENT)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        if (success && file != null && file.exists()) {
            val previewUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingMediaPreview = previewUri to false
        } else {
            file?.delete()
        }
        pendingCameraFile = null
    }

    val launchCamera: () -> Unit = {
        val file = viewModel.mediaVault.createCameraCaptureFile("jpg")
        pendingCameraFile = file
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        cameraLauncher.launch(uri)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(context, R.string.permission_camera_required, Toast.LENGTH_SHORT).show()
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startVoiceRecording()
        else Toast.makeText(context, R.string.permission_mic_required, Toast.LENGTH_SHORT).show()
    }

    val triggerCamera: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCamera()
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val triggerVoiceRecord: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            viewModel.startVoiceRecording()
        } else {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    pendingMediaPreview?.let { (previewUri, isVideo) ->
        MediaSendPreviewScreen(
            sourceUri = previewUri,
            isVideo = isVideo,
            onCancel = { pendingMediaPreview = null },
            onSendEditedImage = { editedFile, caption ->
                viewModel.sendCapturedMediaFile(conversationId, editedFile, isVideo = false, caption = caption)
                pendingMediaPreview = null
            },
            onSendVideo = { uri, caption ->
                val mime = context.contentResolver.getType(uri).orEmpty()
                val forced = if (mime.startsWith("video/")) MessageType.VIDEO else MessageType.IMAGE
                viewModel.sendMediaFromUri(conversationId, uri, forcedType = forced, caption = caption)
                pendingMediaPreview = null
            }
        )
        return
    }

    if (mediaViewerTarget != null) {
        FullScreenMediaViewer(
            message = mediaViewerTarget!!,
            mediaVault = viewModel.mediaVault,
            onDismiss = { mediaViewerTarget = null }
        )
        return
    }

    val effectiveWallpaperPath = conv?.wallpaperEncPath?.takeIf { it.isNotBlank() }
        ?: profile.globalWallpaperEncPath?.takeIf { it.isNotBlank() }
    val effectiveWallpaperTint = conv?.wallpaperTintHex?.takeIf { it != 0L }
        ?: profile.globalWallpaperTintHex.takeIf { it != 0L }
        ?: 0L

    val customWallpaperBitmap by produceState<Bitmap?>(initialValue = null, effectiveWallpaperPath) {
        value = if (effectiveWallpaperPath != null) {
            val bytes = viewModel.mediaVault.decryptToBytes(effectiveWallpaperPath)
            withContext(Dispatchers.Default) {
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
        } else null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Custom photo -> solid tint -> classic WhatsApp doodle wallpaper
        when {
            customWallpaperBitmap != null -> Image(
                bitmap = customWallpaperBitmap!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            effectiveWallpaperTint != 0L -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(effectiveWallpaperTint))
            )
            else -> Image(
                painter = painterResource(
                    id = if (colors.isDark) R.drawable.img_wallpaper_dark else R.drawable.img_wallpaper_light
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            // Top bar (morphs into Contextual Selection Bar on long press)
            Surface(
                color = if (colors.isDark) Color(0xFF1F2C34) else Color.White,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                val sel = selectedMessage
                if (sel != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .height(60.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        IconButton(onClick = { selectedMessage = null }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = { replyTarget = sel; selectedMessage = null }) {
                            Icon(Icons.AutoMirrored.Rounded.Reply, stringResource(R.string.action_reply), tint = colors.textPrimary)
                        }
                        IconButton(onClick = { viewModel.toggleStar(sel); selectedMessage = null }) {
                            Icon(
                                if (sel.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                stringResource(R.string.action_star),
                                tint = colors.textPrimary
                            )
                        }
                        if (sel.text.isNotBlank()) {
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("PrivChat", sel.text))
                                Toast.makeText(context, R.string.message_copied, Toast.LENGTH_SHORT).show()
                                selectedMessage = null
                            }) {
                                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy), tint = colors.textPrimary)
                            }
                        }
                        if (sel.isFromMe && sel.type == MessageType.TEXT && !sel.isDeleted) {
                            IconButton(onClick = {
                                editingMessage = sel
                                inputText = sel.text
                                selectedMessage = null
                            }) {
                                Icon(Icons.Rounded.Edit, stringResource(R.string.action_edit), tint = colors.textPrimary)
                            }
                        }
                        IconButton(onClick = {
                            showForwardDialogForMessage = sel
                            selectedMessage = null
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.action_forward), tint = colors.textPrimary)
                        }
                        IconButton(onClick = { viewModel.deleteMessage(sel.messageId); selectedMessage = null }) {
                            Icon(Icons.Rounded.Delete, stringResource(R.string.action_delete), tint = colors.textPrimary)
                        }
                    }
                } else if (isSearching) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .height(60.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        IconButton(onClick = { isSearching = false; searchQuery = "" }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
                        }
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.in_chat_search_hint),
                                    color = colors.textSecondary,
                                    fontSize = 16.sp
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = colors.textPrimary, fontSize = 16.sp),
                                cursorBrush = SolidColor(WaGreenAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("in_chat_search_input")
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, stringResource(R.string.recording_cancel), tint = colors.textSecondary)
                            }
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .height(60.dp)
                            .padding(end = 2.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("chat_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { conv?.peerKeyId?.let { onOpenContactInfo(it) } }
                                .padding(vertical = 4.dp)
                        ) {
                            EncryptedAvatar(
                                encPath = conv?.avatarEncPath,
                                mediaVault = viewModel.mediaVault,
                                name = conv?.title.orEmpty(),
                                size = 40.dp,
                                isGroup = conv?.isGroup == true
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = conv?.title.orEmpty(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val lastSeenTs = conv?.peerLastSeenAt?.takeIf { it > 0L }
                                val isOnlineNow = conv?.isOnline == true
                                val subtitle = when {
                                    conv?.isSelf == true -> stringResource(R.string.status_self_vault)
                                    isPeerTyping -> stringResource(R.string.status_typing)
                                    isOnlineNow -> stringResource(R.string.status_online)
                                    lastSeenTs != null && lastSeenTs > 0L -> stringResource(
                                        R.string.status_last_seen_prefix,
                                        FormatUtils.formatChatListTime(context, lastSeenTs)
                                    )
                                    else -> stringResource(R.string.status_offline)
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if ((isPeerTyping || isOnlineNow) && conv?.isSelf != true) WaGreenAccent else colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                conv?.let {
                                    viewModel.startCall(it.peerKeyId ?: it.conversationId, it.title, it.avatarEncPath, true, it.isSelf)
                                }
                            },
                            modifier = Modifier.testTag("chat_video_call_button")
                        ) {
                            Icon(Icons.Rounded.Videocam, stringResource(R.string.cd_video_call), tint = colors.textPrimary)
                        }
                        IconButton(
                            onClick = {
                                conv?.let {
                                    viewModel.startCall(it.peerKeyId ?: it.conversationId, it.title, it.avatarEncPath, false, it.isSelf)
                                }
                            },
                            modifier = Modifier.testTag("chat_voice_call_button")
                        ) {
                            Icon(Icons.Rounded.Call, stringResource(R.string.cd_voice_call), tint = colors.textPrimary)
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Rounded.MoreVert, stringResource(R.string.cd_more_options), tint = colors.textPrimary)
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.cd_search)) },
                                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { menuExpanded = false; isSearching = true }
                                )
                                if (conv?.peerKeyId != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_view_contact)) },
                                        onClick = { menuExpanded = false; onOpenContactInfo(conv.peerKeyId) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.wallpaper_title)) },
                                    leadingIcon = { Icon(Icons.Rounded.Wallpaper, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { menuExpanded = false; showWallpaperDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_clear_chat)) },
                                    onClick = { menuExpanded = false; viewModel.clearConversation(conversationId) }
                                )
                            }
                        }
                    }
                }
            }

            // Quick emoji reaction bar when a message is selected
            AnimatedVisibility(visible = selectedMessage != null) {
                selectedMessage?.let { sel ->
                    Surface(
                        color = if (colors.isDark) Color(0xFF202C33) else Color.White,
                        shape = RoundedCornerShape(50),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            QuickReactions.forEach { emoji ->
                                Text(
                                    text = emoji,
                                    fontSize = 24.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            viewModel.toggleReaction(sel.messageId, emoji)
                                            selectedMessage = null
                                        }
                                        .padding(6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Message list + floating Scroll-to-Bottom pill
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // E2EE Info Banner (tappable for Live Zero-Tracking Proof)
                    item {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 8.dp)
                        ) {
                            Surface(
                                color = colors.e2eeBannerBg,
                                shape = RoundedCornerShape(10.dp),
                                shadowElevation = 0.5.dp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenPrivacyProof() }
                                    .testTag("chat_e2ee_banner")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = colors.e2eeBannerText,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (conv?.isSelf == true) {
                                            stringResource(R.string.chat_self_banner)
                                        } else {
                                            stringResource(R.string.chat_e2ee_banner)
                                        },
                                        color = colors.e2eeBannerText,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    items(displayedMessages.size, key = { displayedMessages[it].messageId }) { idx ->
                        val msg = displayedMessages[idx]
                        val showDateHeader = idx == 0 || !FormatUtils.isSameDayTimestamp(displayedMessages[idx - 1].timestamp, msg.timestamp)
                        if (showDateHeader) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Surface(
                                    color = colors.datePillBg,
                                    shape = RoundedCornerShape(8.dp),
                                    shadowElevation = 0.5.dp
                                ) {
                                    Text(
                                        text = FormatUtils.formatDateHeader(context, msg.timestamp),
                                        color = colors.textSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        val isFirstInGroup = idx == 0 ||
                            showDateHeader ||
                            displayedMessages[idx - 1].isFromMe != msg.isFromMe ||
                            displayedMessages[idx - 1].type == MessageType.STICKER
                        MessageBubbleRow(
                            message = msg,
                            isSelected = selectedMessage?.messageId == msg.messageId,
                            isFirstInGroup = isFirstInGroup,
                            mediaVault = viewModel.mediaVault,
                            playbackState = playbackState,
                            onSelectToggle = {
                                selectedMessage = if (selectedMessage?.messageId == msg.messageId) null else msg
                            },
                            onOpenMedia = { mediaViewerTarget = it },
                            onToggleVoicePlay = { viewModel.toggleVoicePlayback(it) },
                            onCycleVoiceSpeed = { viewModel.cyclePlaybackSpeed() },
                            onSeekVoice = { frac -> viewModel.seekVoice(msg.messageId, frac) },
                            onSwipeReply = { replyTarget = it }
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 12.dp)
                ) {
                    Surface(
                        color = if (colors.isDark) Color(0xFF202C33) else Color.White,
                        shape = CircleShape,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable {
                                coroutineScope.launch {
                                    if (displayedMessages.isNotEmpty()) {
                                        listState.animateScrollToItem(displayedMessages.lastIndex + 1)
                                    }
                                }
                            }
                            .testTag("scroll_to_bottom_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.scroll_to_bottom_cd),
                                tint = colors.textSecondary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }

            // Edit preview bar
            AnimatedVisibility(visible = editingMessage != null) {
                editingMessage?.let { editMsg ->
                    Surface(
                        color = colors.composerPillBg,
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(34.dp)
                                    .background(WaGreenAccent, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.editing_message_title),
                                    color = WaGreenAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = editMsg.text,
                                    color = colors.textSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = {
                                editingMessage = null
                                inputText = ""
                            }) {
                                Icon(Icons.Rounded.Close, null, tint = colors.textSecondary)
                            }
                        }
                    }
                }
            }

            // Reply preview bar
            AnimatedVisibility(visible = replyTarget != null) {
                replyTarget?.let { rep ->
                    Surface(
                        color = colors.composerPillBg,
                        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(34.dp)
                                    .background(WaGreenAccent, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.replying_to),
                                    color = WaGreenAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = rep.text.ifBlank { rep.type.name },
                                    color = colors.textSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { replyTarget = null }) {
                                Icon(Icons.Rounded.Close, null, tint = colors.textSecondary)
                            }
                        }
                    }
                }
            }

            // Bottom WhatsApp Composer Bar
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                if (recordingState.isRecording) {
                    // Active voice recording strip
                    Surface(
                        color = colors.composerPillBg,
                        shape = RoundedCornerShape(50),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(WaRecordingRed)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = FormatUtils.formatDurationMs(recordingState.elapsedMs),
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                fontSize = 14.sp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                recordingState.amplitudes.takeLast(18).forEach { amp ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height((5 + amp * 18).dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(WaGreenAccent)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { viewModel.finishVoiceRecording(conversationId, cancel = true) },
                                modifier = Modifier.testTag("voice_cancel_button")
                            ) {
                                Icon(Icons.Rounded.Delete, stringResource(R.string.recording_cancel), tint = WaRecordingRed)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = WaGreenAccent,
                        shape = CircleShape,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .clickable { viewModel.finishVoiceRecording(conversationId, cancel = false) }
                            .testTag("voice_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.recording_send), tint = Color.White)
                        }
                    }
                } else {
                    Surface(
                        color = colors.composerPillBg,
                        shape = RoundedCornerShape(26.dp),
                        shadowElevation = 1.dp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 1.dp)
                        ) {
                            IconButton(onClick = { showEmojiTray = !showEmojiTray }) {
                                Icon(Icons.Rounded.InsertEmoticon, stringResource(R.string.cd_emoji), tint = colors.textSecondary)
                            }
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 13.dp)
                            ) {
                                if (inputText.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.composer_hint),
                                        color = colors.textSecondary,
                                        fontSize = 16.sp
                                    )
                                }
                                BasicTextField(
                                    value = inputText,
                                    onValueChange = {
                                        inputText = it
                                        if (conv?.isSelf == false && conv.peerKeyId != null) {
                                            viewModel.setTypingTo(if (it.isNotBlank()) conv.peerKeyId else null)
                                        }
                                    },
                                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 16.sp),
                                    cursorBrush = SolidColor(WaGreenAccent),
                                    maxLines = 5,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("chat_composer_input")
                                )
                            }
                            IconButton(
                                onClick = { showAttachSheet = true },
                                modifier = Modifier.testTag("chat_attach_button")
                            ) {
                                Icon(Icons.Rounded.AttachFile, stringResource(R.string.cd_attach), tint = colors.textSecondary)
                            }
                            if (inputText.isBlank()) {
                                IconButton(
                                    onClick = triggerCamera,
                                    modifier = Modifier.testTag("chat_camera_button")
                                ) {
                                    Icon(Icons.Rounded.CameraAlt, stringResource(R.string.cd_camera), tint = colors.textSecondary)
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = WaGreenAccent,
                        shape = CircleShape,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .clickable {
                                val editMsg = editingMessage
                                if (editMsg != null) {
                                    if (inputText.isNotBlank()) {
                                        viewModel.editMessage(editMsg.messageId, inputText)
                                        inputText = ""
                                        editingMessage = null
                                    }
                                } else if (inputText.isNotBlank()) {
                                    viewModel.sendTextMessage(conversationId, inputText, replyTarget)
                                    inputText = ""
                                    replyTarget = null
                                } else {
                                    triggerVoiceRecord()
                                }
                            }
                            .testTag(if (inputText.isNotBlank()) "chat_send_button" else "chat_mic_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (inputText.isNotBlank()) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Mic,
                                contentDescription = stringResource(
                                    if (inputText.isNotBlank()) R.string.cd_send else R.string.cd_voice_record
                                ),
                                tint = Color.White,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }
                }
            }

            // Emoji, Offline Stickers & Device GIF Tray
            AnimatedVisibility(visible = showEmojiTray) {
                StickerAndGifTray(
                    mediaVault = viewModel.mediaVault,
                    customStickerPaths = profile.customStickerPaths,
                    recentGifMessages = recentGifMessages,
                    onPickEmoji = { emoji -> inputText += emoji },
                    onSendBuiltinSticker = { stickerId ->
                        viewModel.sendBuiltinSticker(conversationId, stickerId, replyTarget)
                        replyTarget = null
                        showEmojiTray = false
                    },
                    onSendCustomSticker = { encPath ->
                        viewModel.sendCustomSticker(conversationId, encPath, replyTarget)
                        replyTarget = null
                        showEmojiTray = false
                    },
                    onCreateCustomSticker = { pngBytes ->
                        viewModel.createAndSendCustomSticker(conversationId, pngBytes, replyTarget)
                        replyTarget = null
                        showEmojiTray = false
                    },
                    onPickGifUri = { gifUri ->
                        showEmojiTray = false
                        pendingMediaPreview = gifUri to false
                    },
                    onResendExistingGif = { gifMsg ->
                        viewModel.resendExistingMediaMessage(conversationId, gifMsg)
                        showEmojiTray = false
                    }
                )
            }
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            containerColor = if (colors.isDark) Color(0xFF1F2C34) else Color.White
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
            ) {
                AttachOptionItem(
                    icon = Icons.Rounded.PhotoLibrary,
                    label = stringResource(R.string.attach_photo_video),
                    bgColor = Color(0xFFAC44CF)
                ) {
                    showAttachSheet = false
                    mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                AttachOptionItem(
                    icon = Icons.Rounded.CameraAlt,
                    label = stringResource(R.string.attach_camera),
                    bgColor = Color(0xFFEC407A)
                ) {
                    showAttachSheet = false
                    triggerCamera()
                }
                AttachOptionItem(
                    icon = Icons.Rounded.Description,
                    label = stringResource(R.string.attach_document),
                    bgColor = Color(0xFF5C6BC0)
                ) {
                    showAttachSheet = false
                    documentPicker.launch(arrayOf("*/*"))
                }
                AttachOptionItem(
                    icon = Icons.Rounded.Badge,
                    label = stringResource(R.string.attach_my_key),
                    bgColor = WaGreenAccent
                ) {
                    showAttachSheet = false
                    viewModel.sendKeyCard(conversationId)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showWallpaperDialog) {
        WallpaperPickerDialog(
            currentTintHex = conv?.wallpaperTintHex ?: 0L,
            hasCustomPhoto = !conv?.wallpaperEncPath.isNullOrBlank(),
            onDismiss = { showWallpaperDialog = false },
            onSelectTint = { tint -> viewModel.setConversationWallpaper(conversationId, null, tint) },
            onSelectPhoto = { uri -> viewModel.setConversationWallpaper(conversationId, uri, 0L) },
            onReset = { viewModel.setConversationWallpaper(conversationId, null, 0L) }
        )
    }

    val forwardTargetMsg = showForwardDialogForMessage
    if (forwardTargetMsg != null) {
        val otherConversations = conversations.filter { it.conversationId != conversationId }
        ModalBottomSheet(
            onDismissRequest = { showForwardDialogForMessage = null },
            containerColor = if (colors.isDark) Color(0xFF1F2C34) else Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.forward_to_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                if (otherConversations.isEmpty()) {
                    Text(
                        text = stringResource(R.string.empty_chats_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(otherConversations, key = { it.conversationId }) { targetConv ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.forwardMessage(forwardTargetMsg, targetConv.conversationId)
                                        Toast.makeText(context, R.string.message_forwarded_toast, Toast.LENGTH_SHORT).show()
                                        showForwardDialogForMessage = null
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp)
                            ) {
                                EncryptedAvatar(
                                    encPath = targetConv.avatarEncPath,
                                    mediaVault = viewModel.mediaVault,
                                    name = targetConv.title,
                                    size = 44.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = targetConv.title,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        fontSize = 15.sp
                                    )
                                    Text(
                                        text = targetConv.lastMessagePreview.ifBlank { stringResource(R.string.action_forward) },
                                        color = colors.textSecondary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun AttachOptionItem(
    icon: ImageVector,
    label: String,
    bgColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(bgColor)
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = WaTheme.colors.textSecondary
        )
    }
}
