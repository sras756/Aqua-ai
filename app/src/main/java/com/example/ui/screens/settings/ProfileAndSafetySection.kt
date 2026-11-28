package com.example.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.UserSettings
import com.example.domain.AgeTier
import com.example.domain.UserGender
import com.example.domain.UserProfilePolicy
import com.example.ui.auth.AquaAccountLockManager
import com.example.ui.auth.AquaOwnAccountSummary
import com.example.ui.auth.AquaOwnAuthManager
import com.example.ui.auth.PasscodeVerifyResult
import com.example.ui.components.AquaGlassCard
import com.example.ui.components.AquaProfileTierPill
import com.example.ui.components.AquaStatusPill
import com.example.ui.theme.AquaTheme
import com.example.wallet.security.BiometricAuthHelper
import com.google.firebase.auth.FirebaseUser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AccountSignOutCard(
    currentUser: FirebaseUser?,
    onSignOut: () -> Unit,
    onCopyAquaId: ((String) -> Unit)? = null,
    ownAccount: AquaOwnAccountSummary? = null,
    onLinkGoogleCloud: (() -> Unit)? = null
) {
    val c = AquaTheme.colors
    val context = LocalContext.current
    val uid = currentUser?.uid ?: ownAccount?.uid.orEmpty()
    val displayTitle = currentUser?.displayName?.takeIf { it.isNotBlank() }
        ?: ownAccount?.displayName
        ?: "Authenticated Operator"
    val displaySubtitle = currentUser?.email?.takeIf { it.isNotBlank() }
        ?: ownAccount?.identifier?.takeIf { it.isNotBlank() }
        ?: uid
    val isGoogleLinked = currentUser != null

    val lockManager = remember(context) { AquaAccountLockManager(context) }
    val ownAuthManager = remember(context) { AquaOwnAuthManager(context) }
    val authState by AquaAccountLockManager.authUiState.collectAsStateWithLifecycle()
    val biometricSupported = remember(context) { BiometricAuthHelper.isBiometricAvailable(context) }

    LaunchedEffect(uid) {
        if (uid.isNotBlank()) lockManager.refreshSharedState(uid)
    }

    val aquaId = remember(uid, authState.aquaId, ownAccount?.aquaId) {
        ownAccount?.aquaId?.takeIf { it.isNotBlank() }
            ?: authState.aquaId.ifBlank { AquaAccountLockManager.deriveAquaId(uid) }
    }

    var showPasscodeDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showAuditLog by remember { mutableStateOf(false) }
    var pinEntry by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var currentPinForDisable by remember { mutableStateOf("") }
    var dialogMode by remember { mutableStateOf("setup") } // "setup" or "disable"
    var dialogError by remember { mutableStateOf<String?>(null) }

    var currentPwInput by remember { mutableStateOf("") }
    var newPwInput by remember { mutableStateOf("") }
    var confirmPwInput by remember { mutableStateOf("") }
    var pwDialogError by remember { mutableStateOf<String?>(null) }
    var pwFeedback by remember { mutableStateOf<String?>(null) }

    AquaGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = c.accentCyan)
                    Column {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary
                        )
                        Text(
                            text = displaySubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                }
                AquaStatusPill(
                    label = when {
                        authState.appLockEnabled -> "LOCK ARMED"
                        isGoogleLinked -> "GOOGLE + AQUA"
                        else -> "AQUA OWN AUTH"
                    },
                    accent = if (authState.appLockEnabled) c.success else c.accentCyan
                )
            }

            Surface(
                color = c.elevatedSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, c.borderGlow, RoundedCornerShape(12.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Aqua AI Identity Passport", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Text(
                            text = aquaId,
                            style = MaterialTheme.typography.labelLarge,
                            color = c.accentCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (onCopyAquaId != null) {
                        IconButton(
                            onClick = { onCopyAquaId(aquaId) },
                            modifier = Modifier.testTag("aqua_copy_id_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Aqua ID", tint = c.accentCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        dialogMode = "setup"
                        pinEntry = ""
                        pinConfirm = ""
                        dialogError = null
                        showPasscodeDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("aqua_set_passcode_button")
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = c.accentCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (authState.appLockEnabled) "Change PIN" else "Set Aqua PIN",
                        color = c.accentCyan
                    )
                }

                if (authState.appLockEnabled) {
                    OutlinedButton(
                        onClick = { lockManager.lockSession(uid) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("aqua_lock_now_button")
                    ) {
                        Icon(Icons.Filled.LockOpen, contentDescription = null, tint = c.amber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Lock Now", color = c.amber)
                    }
                }
            }

            if (ownAccount != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            currentPwInput = ""
                            newPwInput = ""
                            confirmPwInput = ""
                            pwDialogError = null
                            showChangePasswordDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("aqua_change_password_button")
                    ) {
                        Text("Change Password", color = c.accentCyan)
                    }

                    if (!isGoogleLinked && onLinkGoogleCloud != null) {
                        OutlinedButton(
                            onClick = onLinkGoogleCloud,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("aqua_link_google_sync_button")
                        ) {
                            Text("Link Google Sync", color = c.accentTeal)
                        }
                    }
                }

                if (biometricSupported) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = c.accentCyan, modifier = Modifier.size(20.dp))
                            Column {
                                Text("Biometric Sign-In", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                                Text(
                                    text = "Sign back into ${ownAccount.identifier} using biometrics",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted
                                )
                            }
                        }
                        Switch(
                            checked = ownAccount.biometricEnabled,
                            onCheckedChange = { ownAuthManager.setBiometricQuickSignIn(ownAccount.uid, it) },
                            modifier = Modifier.testTag("aqua_own_biometric_switch")
                        )
                    }
                }
                pwFeedback?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = c.success)
                }
            }

            if (authState.appLockEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = c.accentTeal, modifier = Modifier.size(20.dp))
                        Column {
                            Text("Biometric App Unlock", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                            Text(
                                text = if (biometricSupported) "Fingerprint / Face unlock for Aqua AI" else "Hardware biometrics unavailable",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = authState.biometricEnabled,
                        enabled = biometricSupported && uid.isNotBlank(),
                        onCheckedChange = { lockManager.setBiometricEnabled(uid, it) },
                        modifier = Modifier.testTag("aqua_app_lock_biometric_switch")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showAuditLog = !showAuditLog },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("aqua_auth_audit_toggle_button")
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, tint = c.accentTeal, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (showAuditLog) "Hide Auth Log" else "Auth Log (${authState.auditEntries.size})", color = c.accentTeal)
                }

                if (authState.appLockEnabled) {
                    OutlinedButton(
                        onClick = {
                            dialogMode = "disable"
                            currentPinForDisable = ""
                            dialogError = null
                            showPasscodeDialog = true
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("aqua_disable_passcode_button")
                    ) {
                        Text("Disable Lock", color = c.textMuted)
                    }
                }

                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = c.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sign Out", color = c.error)
                }
            }

            if (showAuditLog) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (authState.auditEntries.isEmpty()) {
                        Text("No auth events recorded yet.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    } else {
                        authState.auditEntries.take(5).forEach { entry ->
                            val timeStr = remember(entry.timestampMs) {
                                SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(entry.timestampMs))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.action, style = MaterialTheme.typography.labelMedium, color = c.textPrimary)
                                    Text(entry.detail, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                }
                                Text(timeStr, style = MaterialTheme.typography.labelSmall, color = c.accentCyan)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPasscodeDialog && uid.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { showPasscodeDialog = false },
            title = {
                Text(
                    if (dialogMode == "disable") "Disable Aqua App Lock"
                    else if (authState.appLockEnabled) "Change 6-Digit Aqua Passcode"
                    else "Enable Aqua App Lock"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (dialogMode == "disable") {
                        Text(
                            "Enter your current 6-digit Aqua Passcode to disable app lock.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = currentPinForDisable,
                            onValueChange = { currentPinForDisable = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("Current 6-Digit Passcode") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            "Passcodes are PBKDF2-HMAC-SHA256 salted & hashed locally. You can always sign out & re-verify with Google if forgotten.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = pinEntry,
                            onValueChange = { pinEntry = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("New 6-Digit Passcode") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = pinConfirm,
                            onValueChange = { pinConfirm = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("Confirm 6-Digit Passcode") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    dialogError?.let { err ->
                        Text(err, color = c.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (dialogMode == "disable") {
                            when (val res = lockManager.verifyPasscode(uid, currentPinForDisable)) {
                                PasscodeVerifyResult.Success -> {
                                    lockManager.disablePasscode(uid)
                                    showPasscodeDialog = false
                                }
                                is PasscodeVerifyResult.Invalid -> {
                                    dialogError = "Incorrect passcode (${res.remainingAttempts} left)"
                                }
                                is PasscodeVerifyResult.LockedOut -> {
                                    dialogError = "Cooldown active (${res.retryAfterSeconds}s)"
                                }
                                PasscodeVerifyResult.NotConfigured -> showPasscodeDialog = false
                            }
                        } else {
                            if (!lockManager.isValidPasscodeFormat(pinEntry)) {
                                dialogError = "Enter exactly 6 digits."
                            } else if (pinEntry != pinConfirm) {
                                dialogError = "Passcodes do not match."
                            } else {
                                lockManager.setPasscode(uid, pinEntry)
                                showPasscodeDialog = false
                            }
                        }
                    }
                ) {
                    Text(if (dialogMode == "disable") "Disable" else "Save Passcode")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasscodeDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showChangePasswordDialog && ownAccount != null) {
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            title = { Text("Change Aqua Account Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Update the PBKDF2-HMAC-SHA256 password for ${ownAccount.identifier}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = currentPwInput,
                        onValueChange = { currentPwInput = it },
                        label = { Text("Current Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPwInput,
                        onValueChange = { newPwInput = it },
                        label = { Text("New Password (8+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPwInput,
                        onValueChange = { confirmPwInput = it },
                        label = { Text("Confirm New Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    pwDialogError?.let { err ->
                        Text(err, color = c.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPwInput != confirmPwInput) {
                            pwDialogError = "New passwords do not match."
                            return@Button
                        }
                        ownAuthManager.changePassword(ownAccount.uid, currentPwInput, newPwInput)
                            .onSuccess {
                                pwFeedback = "Aqua AI password updated."
                                showChangePasswordDialog = false
                            }
                            .onFailure { err ->
                                pwDialogError = err.localizedMessage ?: "Failed to update password."
                            }
                    }
                ) {
                    Text("Update Password")
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun ProfileAgeAndGenderCard(
    settings: UserSettings,
    onSaveProfile: (ageYears: Int, genderId: String) -> Unit
) {
    val c = AquaTheme.colors
    var ageInput by remember(settings.ageYears) {
        mutableStateOf(if (settings.ageYears > 0) settings.ageYears.toString() else "")
    }
    var selectedGenderId by remember(settings.gender) {
        mutableStateOf(UserGender.fromId(settings.gender).id)
    }

    val parsedAge = ageInput.toIntOrNull()?.coerceIn(0, UserProfilePolicy.MAX_VALID_AGE) ?: 0
    val previewTier = UserProfilePolicy.resolveAgeTier(parsedAge, confirmed = parsedAge > 0)
    val previewGender = UserGender.fromId(selectedGenderId)

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accentCyan,
        unfocusedBorderColor = c.borderGlow,
        focusedTextColor = c.textPrimary,
        unfocusedTextColor = c.textPrimary
    )

    AquaGlassCard(
        borderColor = when (previewTier) {
            AgeTier.UNDER_13_BLOCKED -> c.error.copy(alpha = 0.65f)
            AgeTier.TEEN_13_17 -> c.amber.copy(alpha = 0.6f)
            AgeTier.ADULT_18_PLUS -> c.success.copy(alpha = 0.5f)
            AgeTier.UNSET -> c.accentCyan.copy(alpha = 0.45f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = c.accentCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("Profile, Age (13+) & Gender", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                }
                AquaProfileTierPill(ageTier = previewTier, gender = previewGender)
            }

            Surface(
                color = when (previewTier) {
                    AgeTier.UNDER_13_BLOCKED -> c.error.copy(alpha = 0.14f)
                    AgeTier.TEEN_13_17 -> c.amber.copy(alpha = 0.14f)
                    AgeTier.ADULT_18_PLUS -> c.success.copy(alpha = 0.12f)
                    AgeTier.UNSET -> c.deepSurface
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = previewTier.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = when (previewTier) {
                        AgeTier.UNDER_13_BLOCKED -> c.error
                        AgeTier.TEEN_13_17 -> c.amber
                        AgeTier.ADULT_18_PLUS -> c.success
                        AgeTier.UNSET -> c.textMuted
                    },
                    modifier = Modifier.padding(10.dp)
                )
            }

            OutlinedTextField(
                value = ageInput,
                onValueChange = { raw ->
                    ageInput = raw.filter { it.isDigit() }.take(3)
                },
                label = { Text("Age in Years (13+ Required)") },
                placeholder = { Text("Enter age (e.g. 16 or 25)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fieldColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_age_input")
            )

            Text(
                text = "Gender Preference (Optional — guides respectful assistant pronouns):",
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UserGender.entries.forEach { g ->
                    val selected = selectedGenderId == g.id
                    FilterChip(
                        selected = selected,
                        onClick = { selectedGenderId = g.id },
                        label = { Text(g.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.accentCyan.copy(alpha = 0.22f),
                            selectedLabelColor = c.accentCyan,
                            labelColor = c.textMuted
                        ),
                        modifier = Modifier.testTag("settings_gender_${g.id}")
                    )
                }
            }

            Button(
                onClick = { onSaveProfile(parsedAge, selectedGenderId) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (previewTier == AgeTier.UNDER_13_BLOCKED) c.error else c.accentCyan,
                    contentColor = c.onAccent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_save_profile_button")
            ) {
                Text("Save Profile & Age Tier", fontWeight = FontWeight.Bold)
            }
        }
    }
}
