package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.crypto.AppLockManager
import com.example.crypto.LockCredentialType
import com.example.data.AppOperatingMode
import com.example.ui.theme.WaGreenAccent
import com.example.ui.theme.WaTheme

@Composable
fun OnboardingScreen(
    isSubmitting: Boolean = false,
    externalError: String? = null,
    onClearExternalError: () -> Unit = {},
    onCreateIdentity: (
        displayName: String,
        about: String,
        avatarUri: Uri?,
        selfTitle: String,
        mode: AppOperatingMode,
        lockSecret: String,
        lockType: LockCredentialType,
        biometricEnabled: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    val colors = WaTheme.colors
    var displayName by remember { mutableStateOf("") }
    val defaultAbout = stringResource(R.string.onboarding_about_default)
    var aboutText by remember { mutableStateOf(defaultAbout) }
    var avatarUri by remember { mutableStateOf<Uri?>(null) }
    var lockType by remember { mutableStateOf(LockCredentialType.PIN_6) }
    var lockSecret by remember { mutableStateOf("") }
    var lockConfirm by remember { mutableStateOf("") }
    val canBiometric = remember { AppLockManager.canUseStrongBiometric(context) }
    var biometricEnabled by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) avatarUri = uri }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = WaGreenAccent,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            Image(
                painter = painterResource(id = R.drawable.img_onboarding_shield),
                contentDescription = stringResource(R.string.onboarding_title),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(128.dp)
                    .clip(RoundedCornerShape(28.dp))
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(R.string.onboarding_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(50),
                color = colors.chipSelectedBg
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = colors.chipSelectedText,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.onboarding_zero_track_pill),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.chipSelectedText
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(colors.avatarPlaceholderBg)
                    .border(2.dp, WaGreenAccent.copy(alpha = 0.45f), CircleShape)
                    .clickable {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                    .testTag("onboarding_avatar_picker")
            ) {
                if (avatarUri != null) {
                    AsyncImage(
                        model = avatarUri,
                        contentDescription = stringResource(R.string.onboarding_add_photo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AddAPhoto,
                        contentDescription = stringResource(R.string.onboarding_add_photo),
                        tint = WaGreenAccent,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it; errorMessage = null; onClearExternalError() },
                label = { Text(stringResource(R.string.onboarding_name_label)) },
                placeholder = { Text(stringResource(R.string.onboarding_name_hint)) },
                singleLine = true,
                enabled = !isSubmitting,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = WaGreenAccent,
                    focusedLabelColor = WaGreenAccent,
                    cursorColor = WaGreenAccent
                ),
                modifier = Modifier.fillMaxWidth().testTag("onboarding_name_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = aboutText,
                onValueChange = { aboutText = it },
                label = { Text(stringResource(R.string.onboarding_about_label)) },
                singleLine = true,
                enabled = !isSubmitting,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = WaGreenAccent,
                    focusedLabelColor = WaGreenAccent,
                    cursorColor = WaGreenAccent
                ),
                modifier = Modifier.fillMaxWidth().testTag("onboarding_about_input")
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.onboarding_lock_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = lockType == LockCredentialType.PIN_6,
                    onClick = {
                        lockType = LockCredentialType.PIN_6
                        lockSecret = ""
                        lockConfirm = ""
                        errorMessage = null
                        onClearExternalError()
                    },
                    enabled = !isSubmitting,
                    label = { Text(stringResource(R.string.app_lock_pin_label)) }
                )
                FilterChip(
                    selected = lockType == LockCredentialType.PASSPHRASE,
                    onClick = {
                        lockType = LockCredentialType.PASSPHRASE
                        lockSecret = ""
                        lockConfirm = ""
                        errorMessage = null
                        onClearExternalError()
                    },
                    enabled = !isSubmitting,
                    label = { Text(stringResource(R.string.app_lock_passphrase_label)) }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = lockSecret,
                onValueChange = { input ->
                    lockSecret = if (lockType == LockCredentialType.PIN_6) {
                        input.filter { it in '0'..'9' }.take(AppLockManager.PIN_LENGTH)
                    } else input
                    errorMessage = null
                    onClearExternalError()
                },
                label = {
                    Text(
                        if (lockType == LockCredentialType.PIN_6) stringResource(R.string.app_lock_pin_label)
                        else stringResource(R.string.app_lock_passphrase_label)
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (lockType == LockCredentialType.PIN_6) KeyboardType.NumberPassword else KeyboardType.Password
                ),
                singleLine = true,
                enabled = !isSubmitting,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("onboarding_lock_input")
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = lockConfirm,
                onValueChange = { input ->
                    lockConfirm = if (lockType == LockCredentialType.PIN_6) {
                        input.filter { it in '0'..'9' }.take(AppLockManager.PIN_LENGTH)
                    } else input
                    errorMessage = null
                    onClearExternalError()
                },
                label = { Text(stringResource(R.string.onboarding_lock_confirm_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (lockType == LockCredentialType.PIN_6) KeyboardType.NumberPassword else KeyboardType.Password
                ),
                singleLine = true,
                enabled = !isSubmitting,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("onboarding_lock_confirm_input")
            )

            if (canBiometric) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.app_lock_biometric_toggle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary
                    )
                    Switch(checked = biometricEnabled, onCheckedChange = { biometricEnabled = it })
                }
            }

            val displayedError = externalError?.takeIf { it.isNotBlank() } ?: errorMessage
            if (!displayedError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = displayedError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    when {
                        displayName.isBlank() -> errorMessage = context.getString(R.string.onboarding_name_error)
                        !AppLockManager.validateCredential(lockSecret, lockType) ->
                            errorMessage = if (lockType == LockCredentialType.PIN_6) {
                                context.getString(R.string.onboarding_pin_error)
                            } else {
                                context.getString(R.string.onboarding_passphrase_error)
                            }
                        lockSecret != lockConfirm -> errorMessage = context.getString(R.string.onboarding_lock_mismatch)
                        else -> onCreateIdentity(
                            displayName.trim(),
                            aboutText.trim(),
                            avatarUri,
                            context.getString(R.string.note_to_self_title),
                            AppOperatingMode.STANDARD_LAN,
                            lockSecret,
                            lockType,
                            biometricEnabled
                        )
                    }
                },
                enabled = !isSubmitting,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = WaGreenAccent, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(54.dp).testTag("onboarding_submit_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(imageVector = Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.onboarding_start_button),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.onboarding_later_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
