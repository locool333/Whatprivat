package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AppOperatingMode
import com.example.data.CallDirection
import com.example.data.CallType
import com.example.ui.PrivChatViewModel
import com.example.ui.components.EncryptedAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaMissedRed
import com.example.ui.theme.WaTheme

@Composable
fun CallsTabScreen(
    viewModel: PrivChatViewModel,
    onOpenAddPeer: () -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val callRecords by viewModel.callRecords.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val favorites = remember(contacts) { contacts.filter { !it.isSelf && it.isFavorite } }
    val callsBlockedByPolicy = profile.torProxyEnabled ||
        profile.torKillSwitchEnabled ||
        profile.operatingMode == AppOperatingMode.STRICT_PRIVACY

    LazyColumn(
        contentPadding = PaddingValues(bottom = 100.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (callsBlockedByPolicy) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.e2eeBannerBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = colors.e2eeBannerText,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.call_blocked_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.e2eeBannerText
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.call_policy_banner_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.e2eeBannerText
                            )
                        }
                    }
                }
            }
        }
        if (favorites.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.calls_favorites),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    items(favorites, key = { it.keyId }) { fav ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(68.dp)
                                .clickable {
                                    viewModel.startCall(fav.keyId, fav.displayName, fav.avatarEncPath, false, false)
                                }
                        ) {
                            EncryptedAvatar(
                                encPath = fav.avatarEncPath,
                                mediaVault = viewModel.mediaVault,
                                name = fav.displayName,
                                size = 54.dp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = fav.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.calls_recent),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        if (callRecords.isEmpty()) {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 56.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = WaGreenAccent,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.calls_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.calls_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }
            }
        } else {
            items(callRecords, key = { it.callId }) { rec ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.startCall(
                                rec.peerKeyId,
                                rec.peerName,
                                rec.peerAvatarEncPath,
                                rec.callType == CallType.VIDEO,
                                rec.peerKeyId == viewModel.profile.value.keyId
                            )
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    EncryptedAvatar(
                        encPath = rec.peerAvatarEncPath,
                        mediaVault = viewModel.mediaVault,
                        name = rec.peerName,
                        size = 50.dp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rec.peerName,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (rec.direction == CallDirection.MISSED) WaMissedRed else colors.textPrimary
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dirIcon = when (rec.direction) {
                                CallDirection.OUTGOING -> Icons.AutoMirrored.Rounded.CallMade
                                CallDirection.INCOMING -> Icons.AutoMirrored.Rounded.CallReceived
                                CallDirection.MISSED -> Icons.AutoMirrored.Rounded.CallMissed
                            }
                            Icon(
                                imageVector = dirIcon,
                                contentDescription = null,
                                tint = if (rec.direction == CallDirection.MISSED) WaMissedRed else WaGreenAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            val dur = if (rec.durationSeconds > 0) " • ${FormatUtils.formatDurationSeconds(rec.durationSeconds)}" else ""
                            Text(
                                text = "${FormatUtils.formatChatListTime(context, rec.timestamp)}$dur",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            viewModel.startCall(
                                rec.peerKeyId,
                                rec.peerName,
                                rec.peerAvatarEncPath,
                                rec.callType == CallType.VIDEO,
                                rec.peerKeyId == viewModel.profile.value.keyId
                            )
                        }
                    ) {
                        Icon(
                            imageVector = if (rec.callType == CallType.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = stringResource(R.string.cd_voice_call),
                            tint = WaGreenAccent
                        )
                    }
                }
            }
        }
    }
}
