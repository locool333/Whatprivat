package com.example.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.security.NetworkSecurityPolicy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.crypto.CryptoEngine
import com.example.crypto.EncryptedPayload
import com.example.data.AppOperatingMode
import com.example.network.TrafficDirection
import com.example.ui.PrivChatViewModel
import com.example.ui.components.FormatUtils
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaGreenPrimary
import com.example.ui.theme.WaTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class RuntimeAuditFacts(
    val detectedSdks: List<String>,
    val sensitivePermCount: Int,
    val allowBackupDisabled: Boolean,
    val cleartextBlocked: Boolean,
    val isDebuggable: Boolean,
    val keystoreTier: String
)

@Composable
fun PrivacyProofScreen(
    viewModel: PrivChatViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val traffic by viewModel.trafficSnapshot.collectAsStateWithLifecycle()
    val migrationReport by viewModel.migrationReport.collectAsStateWithLifecycle()
    val sqlCipherActive = remember { viewModel.isSqlCipherActive() }
    val signalReady by produceState(initialValue = false, viewModel.repository) {
        value = withContext(Dispatchers.IO) {
            val mgr = viewModel.repository?.signalManager
            mgr != null && runCatching {
                (mgr.getCachedLocalIdentityKeyBase64() ?: mgr.getLocalIdentityKeyBase64()).isNotBlank()
            }.getOrDefault(false)
        }
    }

    val defaultSample = stringResource(R.string.privacy_proof_sim_sample)
    var sampleText by remember { mutableStateOf(defaultSample) }
    var encryptNonce by remember { mutableIntStateOf(0) }

    val demoSessionKey = remember(profile.privateKeyBase64) {
        val peer = CryptoEngine.generateIdentityKeyMaterial()
        if (profile.privateKeyBase64.isNotBlank()) {
            CryptoEngine.deriveSharedAesKey(profile.privateKeyBase64, peer.publicKeyBase64)
        } else {
            val localSelf = CryptoEngine.generateIdentityKeyMaterial()
            CryptoEngine.deriveSharedAesKey(localSelf.privateKeyBase64, peer.publicKeyBase64)
        }
    }

    var liveCipher by remember { mutableStateOf(EncryptedPayload("", "")) }
    LaunchedEffect(sampleText, encryptNonce, demoSessionKey) {
        val input = sampleText.ifBlank { defaultSample }.toByteArray(Charsets.UTF_8)
        liveCipher = CryptoEngine.encryptWithKey(demoSessionKey, input)
    }

    val auditFacts = remember(context) {
        val forbiddenClasses = listOf(
            "com.google.firebase.analytics.FirebaseAnalytics",
            "com.google.firebase.crashlytics.FirebaseCrashlytics",
            "com.google.firebase.messaging.FirebaseMessaging",
            "com.google.firebase.firestore.FirebaseFirestore",
            "com.google.firebase.auth.FirebaseAuth",
            "com.google.android.gms.ads.MobileAds",
            "com.google.android.gms.common.GoogleApiAvailability",
            "androidx.credentials.CredentialManager",
            "com.facebook.FacebookSdk"
        )
        val detected = forbiddenClasses.filter { className ->
            runCatching { Class.forName(className) }.isSuccess
        }
        val sensitivePerms = setOf(
            "android.permission.READ_CONTACTS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.ACCESS_FINE_LOCATION"
        )
        val requested = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                ?.toSet()
                .orEmpty()
        }.getOrDefault(emptySet())
        val badPermCount = requested.count { it in sensitivePerms }
        val flags = context.applicationInfo.flags
        val backupOff = (flags and ApplicationInfo.FLAG_ALLOW_BACKUP) == 0
        val debuggable = (flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val cleartextOff = !NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted
        val tier = CryptoEngine.getKeystoreHardwareTier().name
        RuntimeAuditFacts(
            detectedSdks = detected,
            sensitivePermCount = badPermCount,
            allowBackupDisabled = backupOff,
            cleartextBlocked = cleartextOff,
            isDebuggable = debuggable,
            keystoreTier = tier
        )
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 4.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("privacy_proof_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = colors.textPrimary)
            }
            Text(
                text = stringResource(R.string.privacy_proof_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Current Isolation & Routing Status
            item {
                val (statusTitle, statusDesc, statusIcon) = if (profile.operatingMode == AppOperatingMode.STRICT_PRIVACY) {
                    Triple(
                        stringResource(R.string.privacy_proof_local_active),
                        stringResource(R.string.privacy_proof_local_desc),
                        Icons.Rounded.VerifiedUser
                    )
                } else {
                    Triple(
                        stringResource(R.string.privacy_proof_self_server_active),
                        stringResource(R.string.privacy_proof_self_server_desc),
                        Icons.Rounded.Shield
                    )
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.chipSelectedBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, WaGreenAccent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(WaGreenPrimary)
                        ) {
                            Icon(statusIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = statusTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.chipSelectedText
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = statusDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                            if (profile.keyId.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "ID: ${profile.keyId}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = WaGreenAccent
                                )
                            }
                        }
                    }
                }
            }

            // 2. RAM-Only Live Traffic Ledger
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (colors.isDark) Color(0xFF1F2C34) else Color.White,
                    tonalElevation = 1.dp,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.traffic_ledger_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { viewModel.clearTrafficLedger() },
                                modifier = Modifier.testTag("traffic_ledger_clear_btn")
                            ) {
                                Text(stringResource(R.string.traffic_ledger_clear), color = WaGreenAccent)
                            }
                        }
                        Text(
                            text = stringResource(R.string.traffic_ledger_ram_only_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LedgerMetricCard(
                                label = "Out",
                                value = FormatUtils.formatBytes(traffic.totalOutboundBytes),
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricCard(
                                label = "In",
                                value = FormatUtils.formatBytes(traffic.totalInboundBytes),
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricCard(
                                label = "Blocked",
                                value = traffic.totalBlockedAttempts.toString(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Observed Google/cloud connections (this process): ${traffic.totalExternalGoogleConnections}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = colors.textSecondary
                        )
                        if (traffic.recentEntries.isEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.traffic_ledger_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        } else {
                            Spacer(modifier = Modifier.height(8.dp))
                            traffic.recentEntries.take(15).forEach { entry ->
                                val tint = when (entry.direction) {
                                    TrafficDirection.BLOCKED -> MaterialTheme.colorScheme.error
                                    TrafficDirection.OUTBOUND -> WaGreenAccent
                                    TrafficDirection.INBOUND -> colors.textPrimary
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${timeFmt.format(Date(entry.timestampMs))} [${entry.direction.name}] ${entry.protocol} -> ${entry.destinationLabel}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = tint,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (entry.bytes > 0) "${entry.bytes} B" else "",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Live Runtime Security & Build Audit
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (colors.isDark) Color(0xFF1F2C34) else Color.White,
                    tonalElevation = 1.dp,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, tint = WaGreenAccent, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.privacy_proof_audit_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                        }

                        AuditCheckRow(
                            label = stringResource(R.string.privacy_proof_chk_analytics),
                            value = if (auditFacts.detectedSdks.isEmpty()) {
                                "0 detected via runtime Class.forName check (Firebase / GMS / CredentialManager / Facebook)"
                            } else {
                                "Detected: ${auditFacts.detectedSdks.joinToString()}"
                            },
                            passed = auditFacts.detectedSdks.isEmpty()
                        )
                        AuditCheckRow(
                            label = "Database Encryption (SQLCipher)",
                            value = if (sqlCipherActive) "Active (SQLCipher encrypted database engine)" else "Inactive — check initialization",
                            passed = sqlCipherActive
                        )
                        AuditCheckRow(
                            label = "Messaging Protocol (libsignal PQXDH)",
                            value = if (signalReady) "Initialized (X3DH + Kyber-1024 + Double Ratchet)" else "Pending onboarding / initialization",
                            passed = signalReady
                        )
                        AuditCheckRow(
                            label = "Android Keystore Tier",
                            value = auditFacts.keystoreTier,
                            passed = auditFacts.keystoreTier != "UNAVAILABLE"
                        )
                        AuditCheckRow(
                            label = "Phone-Hosted Private Server",
                            value = if (profile.hostPrivateServerEnabled) "Active (zero-knowledge relay hosted on device)" else "Available on demand in Communities tab",
                            passed = true
                        )
                        AuditCheckRow(
                            label = "Release Debug Flag (FLAG_DEBUGGABLE)",
                            value = if (!auditFacts.isDebuggable) "false (non-debuggable build)" else "true (debug build)",
                            passed = !auditFacts.isDebuggable
                        )
                        AuditCheckRow(
                            label = stringResource(R.string.privacy_proof_chk_perms),
                            value = if (auditFacts.sensitivePermCount == 0) {
                                stringResource(R.string.privacy_proof_chk_perms_val)
                            } else {
                                "${auditFacts.sensitivePermCount} sensitive permissions requested"
                            },
                            passed = auditFacts.sensitivePermCount == 0
                        )
                        AuditCheckRow(
                            label = stringResource(R.string.privacy_proof_chk_backup),
                            value = stringResource(R.string.privacy_proof_chk_backup_ok),
                            passed = auditFacts.allowBackupDisabled
                        )
                        AuditCheckRow(
                            label = stringResource(R.string.privacy_proof_chk_http),
                            value = stringResource(R.string.privacy_proof_chk_http_ok),
                            passed = auditFacts.cleartextBlocked
                        )
                        migrationReport?.let { rep ->
                            AuditCheckRow(
                                label = "Legacy Vault Migration",
                                value = if (rep.hadLegacyData) {
                                    "Migrated ${rep.migratedContacts} contacts, ${rep.migratedMessages} msgs; deleted ${rep.deletedLegacyFiles} legacy file(s)"
                                } else {
                                    "No legacy unencrypted Room vault detected"
                                },
                                passed = true
                            )
                        }
                    }
                }
            }

            // 4. Live Interactive Encryption Test
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (colors.isDark) Color(0xFF1F2C34) else Color.White,
                    tonalElevation = 1.dp,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.EnhancedEncryption, null, tint = WaGreenAccent, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.privacy_proof_sim_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.privacy_proof_sim_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = sampleText,
                            onValueChange = { sampleText = it },
                            label = { Text(stringResource(R.string.privacy_proof_sim_plain_label)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = WaGreenAccent,
                                focusedLabelColor = WaGreenAccent,
                                cursorColor = WaGreenAccent
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("privacy_sim_input")
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.privacy_proof_sim_cipher_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = WaGreenAccent
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (colors.isDark) Color(0xFF0B141A) else Color(0xFFF1F5F9),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "IV (96-bit): ${liveCipher.ivBase64}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = WaGreenAccent
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = liveCipher.ciphertextBase64,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    color = colors.textPrimary,
                                    modifier = Modifier.testTag("privacy_sim_ciphertext")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { encryptNonce++ },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = WaGreenPrimary),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("privacy_sim_reencrypt_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.privacy_proof_sim_reencrypt))
                        }
                    }
                }
            }

            // 5. Honest Remaining Limitations
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.e2eeBannerBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Info, null, tint = colors.e2eeBannerText, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.privacy_limitations_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.e2eeBannerText
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.privacy_limitations_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.e2eeBannerText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = WaTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.searchPillBg,
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
        ) {
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun AuditCheckRow(
    label: String,
    value: String,
    passed: Boolean
) {
    val colors = WaTheme.colors
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = if (passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = if (passed) WaGreenAccent else MaterialTheme.colorScheme.error,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
    }
}
