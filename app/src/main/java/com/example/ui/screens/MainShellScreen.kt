package com.example.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.rounded.AddIcCall
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AppOperatingMode
import com.example.data.ServerKind
import com.example.data.StatusGroupUi
import com.example.ui.PrivChatViewModel
import com.example.ui.components.SelfHostedRelaySheet
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaGreenPrimary
import com.example.ui.theme.WaTheme

private enum class MainTab(
    val index: Int,
    val labelRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
) {
    CHATS(0, R.string.tab_chats, Icons.AutoMirrored.Rounded.Chat, Icons.Outlined.Chat),
    UPDATES(1, R.string.tab_updates, Icons.Rounded.Update, Icons.Outlined.Update),
    COMMUNITIES(2, R.string.tab_communities, Icons.Rounded.Groups, Icons.Outlined.Groups),
    CALLS(3, R.string.tab_calls, Icons.Rounded.Call, Icons.Outlined.Call)
}

@Composable
fun MainShellScreen(
    viewModel: PrivChatViewModel,
    onOpenConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenAddPeer: () -> Unit,
    onOpenCreateGroup: () -> Unit,
    onOpenStarred: () -> Unit,
    onOpenStatusViewer: (StatusGroupUi) -> Unit,
    onStartQuickCameraStatus: () -> Unit,
    onOpenPrivacyProof: () -> Unit = {}
) {
    val colors = WaTheme.colors
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showCloudSheet by remember { mutableStateOf(false) }
    var selectedConvIds by remember { mutableStateOf(setOf<String>()) }
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val relayError by viewModel.relayError.collectAsStateWithLifecycle()
    val isRelayActive by viewModel.isRelayActive.collectAsStateWithLifecycle()
    val torProxyReachable by viewModel.torProxyReachable.collectAsStateWithLifecycle()
    val showArchived by viewModel.showArchived.collectAsStateWithLifecycle()
    val allConversations by viewModel.conversations.collectAsStateWithLifecycle()
    val totalUnread by viewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val statusGroups by viewModel.statusGroups.collectAsStateWithLifecycle()
    val hasUnviewedStatus = remember(statusGroups) { statusGroups.any { !it.isMine && it.hasUnviewed } }

    BackHandler(enabled = selectedConvIds.isNotEmpty() || (selectedTab == 0 && showArchived)) {
        if (selectedConvIds.isNotEmpty()) {
            selectedConvIds = emptySet()
        } else if (showArchived) {
            viewModel.setShowArchived(false)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        val mainContent: @Composable (Modifier) -> Unit = { contentMod ->
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    if (selectedConvIds.isNotEmpty() && selectedTab == 0) {
                        val selectedItems = allConversations.filter { it.conversationId in selectedConvIds }
                        val allPinned = selectedItems.isNotEmpty() && selectedItems.all { it.isPinned }
                        val allMuted = selectedItems.isNotEmpty() && selectedItems.all { it.isMuted }
                        val allArchived = selectedItems.isNotEmpty() && selectedItems.all { it.isArchived }
                        val canDelete = selectedItems.any { !it.isSelf }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .height(48.dp)
                        ) {
                            IconButton(
                                onClick = { selectedConvIds = emptySet() },
                                modifier = Modifier.testTag("multiselect_clear_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = colors.textPrimary)
                            }
                            Text(
                                text = selectedConvIds.size.toString(),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f).padding(start = 4.dp)
                            )
                            IconButton(
                                onClick = {
                                    viewModel.pinConversations(selectedConvIds, !allPinned)
                                    selectedConvIds = emptySet()
                                },
                                modifier = Modifier.testTag("multiselect_pin_btn")
                            ) {
                                Icon(Icons.Rounded.PushPin, contentDescription = stringResource(if (allPinned) R.string.action_unpin else R.string.action_pin), tint = colors.textPrimary)
                            }
                            IconButton(
                                onClick = {
                                    viewModel.muteConversations(selectedConvIds, !allMuted)
                                    selectedConvIds = emptySet()
                                },
                                modifier = Modifier.testTag("multiselect_mute_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = stringResource(if (allMuted) R.string.action_unmute else R.string.action_mute), tint = colors.textPrimary)
                            }
                            IconButton(
                                onClick = {
                                    viewModel.archiveConversations(selectedConvIds, !allArchived)
                                    selectedConvIds = emptySet()
                                },
                                modifier = Modifier.testTag("multiselect_archive_btn")
                            ) {
                                Icon(
                                    if (allArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                    contentDescription = stringResource(if (allArchived) R.string.action_unarchive else R.string.action_archive),
                                    tint = colors.textPrimary
                                )
                            }
                            if (canDelete) {
                                IconButton(
                                    onClick = {
                                        viewModel.deleteConversations(selectedItems.filter { !it.isSelf }.map { it.conversationId })
                                        selectedConvIds = emptySet()
                                    },
                                    modifier = Modifier.testTag("multiselect_delete_btn")
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    } else if (selectedTab == 0 && showArchived) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(horizontal = 4.dp, vertical = 8.dp)
                                .height(48.dp)
                        ) {
                            IconButton(
                                onClick = { viewModel.setShowArchived(false) },
                                modifier = Modifier.testTag("archived_back_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = colors.textPrimary)
                            }
                            Text(
                                text = stringResource(R.string.archived_chats),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = colors.textPrimary
                            )
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 6.dp)
                                .height(48.dp)
                        ) {
                            val title = when (selectedTab) {
                                0 -> stringResource(R.string.app_name)
                                1 -> stringResource(R.string.tab_updates)
                                2 -> stringResource(R.string.tab_communities)
                                else -> stringResource(R.string.tab_calls)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (selectedTab == 0) colors.brandTitle else colors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                val isLanOrRelayMode = profile.operatingMode == AppOperatingMode.STANDARD_LAN
                                Surface(
                                    color = colors.searchPillBg,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.testTag("topbar_mode_switch_pill")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(2.dp)
                                    ) {
                                        Surface(
                                            color = if (!isLanOrRelayMode) MaterialTheme.colorScheme.surface else Color.Transparent,
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable { viewModel.setOperatingMode(AppOperatingMode.STRICT_PRIVACY) }
                                                .testTag("switch_local_btn")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Lock,
                                                    contentDescription = null,
                                                    tint = if (!isLanOrRelayMode) colors.textPrimary else colors.textSecondary,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = stringResource(R.string.switch_local),
                                                    fontSize = 11.sp,
                                                    fontWeight = if (!isLanOrRelayMode) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (!isLanOrRelayMode) colors.textPrimary else colors.textSecondary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        Surface(
                                            color = if (isLanOrRelayMode) WaGreenPrimary else Color.Transparent,
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable {
                                                    if (isLanOrRelayMode) {
                                                        showCloudSheet = true
                                                    } else {
                                                        viewModel.setOperatingMode(AppOperatingMode.STANDARD_LAN)
                                                    }
                                                }
                                                .testTag("switch_server_btn")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isRelayActive) Icons.Rounded.CloudDone else Icons.Rounded.Shield,
                                                    contentDescription = null,
                                                    tint = if (isLanOrRelayMode) Color.White else colors.textSecondary,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = stringResource(R.string.switch_server),
                                                    fontSize = 11.sp,
                                                    fontWeight = if (isLanOrRelayMode) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isLanOrRelayMode) Color.White else colors.textSecondary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = onOpenMyQr,
                                modifier = Modifier.testTag("topbar_qr_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCode2,
                                    contentDescription = stringResource(R.string.cd_qr_code),
                                    tint = colors.textPrimary
                                )
                            }
                            IconButton(
                                onClick = onStartQuickCameraStatus,
                                modifier = Modifier.testTag("topbar_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CameraAlt,
                                    contentDescription = stringResource(R.string.cd_camera),
                                    tint = colors.textPrimary
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.testTag("topbar_more_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.cd_more_options),
                                        tint = colors.textPrimary
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                    containerColor = if (colors.isDark) Color(0xFF233138) else Color.White
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_add_contact)) },
                                        onClick = { menuExpanded = false; onOpenAddPeer() }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_new_group)) },
                                        onClick = { menuExpanded = false; onOpenCreateGroup() }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_starred)) },
                                        onClick = { menuExpanded = false; onOpenStarred() }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_my_qr)) },
                                        onClick = { menuExpanded = false; onOpenMyQr() }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.relay_sheet_title)) },
                                        onClick = { menuExpanded = false; showCloudSheet = true }
                                    )
                                    if (profile.isAppLockConfigured) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.app_lock_now_menu)) },
                                            onClick = { menuExpanded = false; viewModel.lockAppNow() }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_settings)) },
                                        onClick = { menuExpanded = false; onOpenSettings() }
                                    )
                                }
                            }
                        }
                    }
                },
                floatingActionButton = {
                    when (selectedTab) {
                        0 -> FloatingActionButton(
                            onClick = onOpenAddPeer,
                            containerColor = colors.fabBg,
                            contentColor = colors.fabContent,
                            shape = RoundedCornerShape(16.dp),
                            elevation = FloatingActionButtonDefaults.elevation(2.dp),
                            modifier = Modifier.testTag("fab_new_chat")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddComment,
                                contentDescription = stringResource(R.string.cd_new_chat)
                            )
                        }
                        1 -> FloatingActionButton(
                            onClick = onStartQuickCameraStatus,
                            containerColor = colors.fabBg,
                            contentColor = colors.fabContent,
                            shape = RoundedCornerShape(16.dp),
                            elevation = FloatingActionButtonDefaults.elevation(2.dp),
                            modifier = Modifier.testTag("fab_new_status")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = stringResource(R.string.cd_camera)
                            )
                        }
                        3 -> FloatingActionButton(
                            onClick = onOpenAddPeer,
                            containerColor = colors.fabBg,
                            contentColor = colors.fabContent,
                            shape = RoundedCornerShape(16.dp),
                            elevation = FloatingActionButtonDefaults.elevation(2.dp),
                            modifier = Modifier.testTag("fab_new_call")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddIcCall,
                                contentDescription = stringResource(R.string.cd_new_call)
                            )
                        }
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        Column(modifier = Modifier.background(colors.navBarBg)) {
                            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .padding(top = 8.dp, bottom = 6.dp)
                            ) {
                                MainTab.entries.forEach { tab ->
                                    val selected = selectedTab == tab.index
                                    val badgeCount = if (tab == MainTab.CHATS) totalUnread else 0
                                    val showDot = tab == MainTab.UPDATES && hasUnviewedStatus
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { selectedTab = tab.index }
                                            .padding(vertical = 4.dp)
                                            .testTag("nav_tab_${tab.name.lowercase()}")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .width(60.dp)
                                                    .height(32.dp)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(
                                                        if (selected) colors.navIndicatorBg else Color.Transparent
                                                    )
                                            ) {
                                                Icon(
                                                    imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                                                    contentDescription = stringResource(tab.labelRes),
                                                    tint = if (selected) colors.navActiveIcon else colors.navInactiveIcon,
                                                    modifier = Modifier.size(23.dp)
                                                )
                                            }
                                            if (badgeCount > 0) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(end = 6.dp)
                                                        .height(17.dp)
                                                        .clip(RoundedCornerShape(50))
                                                        .background(colors.unreadBadgeBg)
                                                        .padding(horizontal = 5.dp)
                                                ) {
                                                    Text(
                                                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                                        color = colors.unreadBadgeText,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            } else if (showDot) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(end = 14.dp, top = 2.dp)
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.unreadBadgeBg)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = stringResource(tab.labelRes),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) colors.textPrimary else colors.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                modifier = contentMod
            ) { innerPadding ->
                Crossfade(
                    targetState = selectedTab,
                    label = "tab_crossfade",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { tab ->
                    when (tab) {
                        0 -> ChatsTabScreen(
                            viewModel = viewModel,
                            selectedConvIds = selectedConvIds,
                            onToggleSelect = { id ->
                                selectedConvIds = if (id in selectedConvIds) selectedConvIds - id else selectedConvIds + id
                            },
                            onOpenConversation = onOpenConversation,
                            onOpenAddPeer = onOpenAddPeer,
                            onOpenMyQr = onOpenMyQr,
                            onOpenPrivacyProof = onOpenPrivacyProof
                        )
                        1 -> UpdatesTabScreen(
                            viewModel = viewModel,
                            onOpenStatusViewer = onOpenStatusViewer
                        )
                        2 -> CommunitiesTabScreen(
                            viewModel = viewModel,
                            onOpenConversation = onOpenConversation,
                            onOpenAddPeer = onOpenAddPeer,
                            onOpenCreateGroup = onOpenCreateGroup
                        )
                        else -> CallsTabScreen(
                            viewModel = viewModel,
                            onOpenAddPeer = onOpenAddPeer
                        )
                    }
                }
            }
        }

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = colors.navBarBg,
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    Spacer(modifier = Modifier.height(16.dp))
                    MainTab.entries.forEach { tab ->
                        val selected = selectedTab == tab.index
                        NavigationRailItem(
                            selected = selected,
                            onClick = { selectedTab = tab.index },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                                    contentDescription = stringResource(tab.labelRes)
                                )
                            },
                            label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                            colors = NavigationRailItemDefaults.colors(
                                indicatorColor = colors.navIndicatorBg,
                                selectedIconColor = colors.navActiveIcon,
                                unselectedIconColor = colors.navInactiveIcon
                            )
                        )
                    }
                }
                mainContent(Modifier.weight(1f))
            }
        } else {
            mainContent(Modifier.fillMaxSize())
        }
        if (showCloudSheet) {
            SelfHostedRelaySheet(
                profile = profile,
                torProxyReachable = torProxyReachable,
                relayError = relayError,
                onDismiss = { showCloudSheet = false },
                onSaveRelayAndTor = { url, pin, torOn, killSwitch, torHost, torPort ->
                    viewModel.setTorConfig(torOn, killSwitch, torHost, torPort)
                    viewModel.setRelayConfig(url, pin)
                    if (url.isNotBlank()) {
                        viewModel.setServerKind(ServerKind.CUSTOM_WSS)
                        viewModel.setOperatingMode(AppOperatingMode.STANDARD_LAN)
                    }
                },
                onProbeTor = { host, port -> viewModel.probeTorProxy(host, port) },
                onOpenAdvancedSettings = onOpenSettings
            )
        }
    }
}
