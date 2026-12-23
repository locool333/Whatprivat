package com.example

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.crypto.AppLockManager
import com.example.data.StatusGroupUi
import com.example.ui.PrivChatViewModel
import com.example.ui.screens.AddPeerDialog
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.CallScreen
import com.example.ui.screens.ChatThreadScreen
import com.example.ui.screens.ContactInfoScreen
import com.example.ui.screens.CreateGroupDialog
import com.example.ui.screens.MainShellScreen
import com.example.ui.screens.MyQrIdentityScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PrivacyProofScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StarredMessagesScreen
import com.example.ui.screens.StatusViewerScreen
import com.example.ui.theme.PrivChatTheme
import com.example.ui.theme.WaGreenAccent

private object Routes {
    const val MAIN = "main"
    const val CHAT = "chat/{conversationId}"
    const val CONTACT = "contact/{peerKeyId}"
    const val SETTINGS = "settings"
    const val MY_QR = "my_qr"
    const val STARRED = "starred"
    const val PRIVACY_PROOF = "privacy_proof"

    fun chat(conversationId: String) = "chat/${Uri.encode(conversationId)}"
    fun contact(peerKeyId: String) = "contact/${Uri.encode(peerKeyId)}"
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: PrivChatViewModel = viewModel()
            val profile by viewModel.profile.collectAsStateWithLifecycle()
            val isLoaded by viewModel.isProfileLoaded.collectAsStateWithLifecycle()
            val isUnlocked by viewModel.isAppUnlocked.collectAsStateWithLifecycle()
            val lockError by viewModel.lockError.collectAsStateWithLifecycle()
            val onboardingInProgress by viewModel.onboardingInProgress.collectAsStateWithLifecycle()
            val onboardingError by viewModel.onboardingError.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current

            val biometricAvailable = remember(profile.biometricUnlockEnabled) {
                profile.biometricUnlockEnabled && AppLockManager.canUseStrongBiometric(this@MainActivity)
            }

            LaunchedEffect(profile.flagSecureEnabled) {
                if (profile.flagSecureEnabled) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP) {
                        viewModel.purgeCacheIfPrivateMode()
                        viewModel.lockAppNow()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            PrivChatTheme(themeMode = profile.themeMode) {
                if (!isLoaded) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        CircularProgressIndicator(color = WaGreenAccent)
                    }
                } else if (!profile.isOnboarded) {
                    OnboardingScreen(
                        isSubmitting = onboardingInProgress,
                        externalError = onboardingError,
                        onClearExternalError = { viewModel.clearOnboardingError() },
                        onCreateIdentity = { name, about, avatarUri, selfTitle, mode, secret, lockType, bio ->
                            viewModel.completeOnboarding(name, about, avatarUri, selfTitle, mode, secret, lockType, bio)
                        }
                    )
                } else if (profile.isAppLockConfigured && !isUnlocked) {
                    AppLockScreen(
                        credentialType = profile.lockCredentialType,
                        lockoutUntilMs = profile.lockoutUntilMs,
                        errorText = lockError,
                        biometricAvailable = biometricAvailable,
                        onUnlockWithSecret = { viewModel.unlockWithSecret(it) },
                        onTriggerBiometric = {
                            AppLockManager.showBiometricPrompt(
                                activity = this@MainActivity,
                                title = getString(R.string.app_lock_title),
                                subtitle = getString(R.string.app_lock_subtitle),
                                negativeButtonText = getString(R.string.cancel_button),
                                onSuccess = { viewModel.unlockWithBiometricSuccess() },
                                onError = {}
                            )
                        }
                    )
                } else {
                    PrivChatAppRoot(viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun PrivChatAppRoot(viewModel: PrivChatViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val callPolicyNotice by viewModel.callPolicyNotice.collectAsStateWithLifecycle()
    val uiNotice by viewModel.uiNotice.collectAsStateWithLifecycle()
    var activeStatusGroup by remember { mutableStateOf<StatusGroupUi?>(null) }
    var showAddPeerDialog by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiNotice) {
        val msg = uiNotice
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearUiNotice()
        }
    }

    val quickStatusMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.postMediaStatus(uri, "")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = Routes.MAIN,
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() }
        ) {
            composable(Routes.MAIN) {
                MainShellScreen(
                    viewModel = viewModel,
                    onOpenConversation = { convId -> navController.navigate(Routes.chat(convId)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenMyQr = { navController.navigate(Routes.MY_QR) },
                    onOpenAddPeer = { showAddPeerDialog = true },
                    onOpenCreateGroup = { showCreateGroupDialog = true },
                    onOpenStarred = { navController.navigate(Routes.STARRED) },
                    onOpenStatusViewer = { group -> activeStatusGroup = group },
                    onStartQuickCameraStatus = {
                        quickStatusMediaPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    onOpenPrivacyProof = { navController.navigate(Routes.PRIVACY_PROOF) }
                )
            }

            composable(
                route = Routes.CHAT,
                arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
            ) { entry ->
                val convId = entry.arguments?.getString("conversationId").orEmpty()
                ChatThreadScreen(
                    conversationId = convId,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenContactInfo = { peerKeyId ->
                        navController.navigate(Routes.contact(peerKeyId))
                    },
                    onOpenPrivacyProof = { navController.navigate(Routes.PRIVACY_PROOF) }
                )
            }

            composable(
                route = Routes.CONTACT,
                arguments = listOf(navArgument("peerKeyId") { type = NavType.StringType })
            ) { entry ->
                val peerKeyId = entry.arguments?.getString("peerKeyId").orEmpty()
                ContactInfoScreen(
                    peerKeyId = peerKeyId,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenMyQr = { navController.navigate(Routes.MY_QR) },
                    onOpenPrivacyProof = { navController.navigate(Routes.PRIVACY_PROOF) }
                )
            }

            composable(Routes.PRIVACY_PROOF) {
                PrivacyProofScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.MY_QR) {
                MyQrIdentityScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.STARRED) {
                StarredMessagesScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenConversation = { convId -> navController.navigate(Routes.chat(convId)) }
                )
            }
        }

        activeStatusGroup?.let { group ->
            StatusViewerScreen(
                group = group,
                viewModel = viewModel,
                onDismiss = { activeStatusGroup = null }
            )
        }

        activeCall?.let { session ->
            CallScreen(
                session = session,
                viewModel = viewModel
            )
        }
    }

    if (showAddPeerDialog) {
        AddPeerDialog(
            viewModel = viewModel,
            onDismiss = { showAddPeerDialog = false },
            onPeerReady = { convId -> navController.navigate(Routes.chat(convId)) }
        )
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            viewModel = viewModel,
            onDismiss = { showCreateGroupDialog = false },
            onGroupCreated = { convId -> navController.navigate(Routes.chat(convId)) }
        )
    }

    callPolicyNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissCallPolicyNotice() },
            title = { Text(stringResource(R.string.call_blocked_title)) },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissCallPolicyNotice() }) {
                    Text(stringResource(R.string.ok_button))
                }
            }
        )
    }
}
