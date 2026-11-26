package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.ui.auth.AquaAccountLockManager
import com.example.ui.auth.AquaAuthUiState
import com.example.ui.auth.PasscodeVerifyResult
import com.example.ui.auth.signOutUser
import com.example.ui.components.AquaAdaptiveContainer
import com.example.ui.components.AquaBackdropBox
import com.example.ui.components.AquaGlassCard
import com.example.ui.components.AquaStatusPill
import com.example.ui.theme.AquaTheme
import com.example.wallet.security.BiometricAuthHelper

@Composable
fun AquaLockScreen(
    uid: String,
    userEmail: String,
    authState: AquaAuthUiState
) {
    BackHandler(enabled = true) {
        // Prevent dismissing app lock via system back gesture while locked.
    }

    val c = AquaTheme.colors
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val lockManager = remember(context) { AquaAccountLockManager(context) }
    val biometricAvailable = remember(context) { BiometricAuthHelper.isBiometricAvailable(context) }

    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun submitPasscode() {
        when (val result = lockManager.verifyPasscode(uid, pinInput)) {
            PasscodeVerifyResult.Success -> {
                errorMessage = null
                pinInput = ""
            }
            is PasscodeVerifyResult.Invalid -> {
                errorMessage = "Incorrect Aqua Passcode (${result.remainingAttempts} attempt(s) remaining)"
                pinInput = ""
            }
            is PasscodeVerifyResult.LockedOut -> {
                errorMessage = "Too many attempts. Try again in ${result.retryAfterSeconds}s or sign out."
                pinInput = ""
            }
            PasscodeVerifyResult.NotConfigured -> {
                lockManager.unlockSession(uid, "Passcode Reset")
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accentCyan,
        unfocusedBorderColor = c.borderGlow,
        focusedTextColor = c.textPrimary,
        unfocusedTextColor = c.textPrimary
    )

    AquaBackdropBox(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(20.dp)
    ) {
        AquaAdaptiveContainer(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                AquaGlassCard(
                    borderColor = c.accentCyan.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 480.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AquaStatusPill(label = "AQUA AUTH LOCKED", accent = c.amber)
                            Text(
                                text = authState.aquaId,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.accentCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Image(
                            painter = painterResource(id = R.drawable.img_aqua_vault_emblem),
                            contentDescription = "Aqua AI Vault Lock",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, c.accentCyan.copy(alpha = 0.65f), CircleShape)
                        )

                        Text(
                            text = "Unlock Aqua AI",
                            style = MaterialTheme.typography.headlineSmall,
                            color = c.textPrimary,
                            fontWeight = FontWeight.Bold
                        )

                        if (userEmail.isNotBlank()) {
                            Surface(
                                color = c.elevatedSurface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.border(1.dp, c.borderGlow, RoundedCornerShape(12.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Shield,
                                        contentDescription = null,
                                        tint = c.accentTeal,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = userEmail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textPrimary
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { raw ->
                                val filtered = raw.filter { it.isDigit() }.take(6)
                                pinInput = filtered
                                if (errorMessage != null) errorMessage = null
                            },
                            label = { Text("6-Digit Aqua Passcode") },
                            placeholder = { Text("••••••") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (pinInput.length == 6) submitPasscode() }
                            ),
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("aqua_lock_pin_input")
                        )

                        AnimatedVisibility(visible = errorMessage != null, enter = fadeIn()) {
                            errorMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    color = c.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Button(
                            onClick = { submitPasscode() },
                            enabled = pinInput.length == 6,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.accentCyan,
                                contentColor = c.onAccent
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("aqua_lock_unlock_button")
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Unlock Aqua AI", fontWeight = FontWeight.Bold)
                        }

                        if (authState.biometricEnabled && activity != null && biometricAvailable) {
                            OutlinedButton(
                                onClick = {
                                    BiometricAuthHelper.authenticate(
                                        activity = activity,
                                        title = "Unlock Aqua AI",
                                        subtitle = "Verify device biometrics for ${authState.aquaId}",
                                        negativeButtonText = "Use Passcode",
                                        onSuccess = {
                                            errorMessage = null
                                            lockManager.unlockSession(uid, "Biometric Verification")
                                        },
                                        onError = { err ->
                                            errorMessage = err
                                        }
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("aqua_lock_biometric_button")
                            ) {
                                Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = c.accentTeal, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Unlock with Biometrics", color = c.accentTeal)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    context = context
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("aqua_lock_sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = c.error, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign Out & Switch Account", color = c.error)
                        }
                    }
                }
            }
        }
    }
}
