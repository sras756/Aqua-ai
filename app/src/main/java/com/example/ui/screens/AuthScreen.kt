package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.auth.AquaAccountLockManager
import com.example.ui.auth.AquaOwnAccountSummary
import com.example.ui.auth.AquaOwnAuthManager
import com.example.ui.auth.AquaRecoveryResult
import com.example.ui.auth.AquaRegisterResult
import com.example.ui.auth.AquaSignInResult
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.inspectAuthReadiness
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.components.AquaAdaptiveContainer
import com.example.ui.components.AquaAnimatedEntrance
import com.example.ui.components.AquaBackdropBox
import com.example.ui.components.AquaGlassCard
import com.example.ui.components.AquaStatusPill
import com.example.ui.components.AquaStatusPulseDot
import com.example.ui.components.aquaPressScale
import com.example.ui.theme.AquaTheme
import com.example.wallet.security.BiometricAuthHelper

private const val AQUA_PORTAL_URL = "https://sras756.github.io/Aqua-ai/"

private enum class AquaAuthMode(val id: String, val label: String) {
    SIGN_IN("signin", "Sign In"),
    REGISTER("register", "Create Account"),
    RECOVER("recover", "Recover")
}

private data class PendingRecoveryKeyReveal(
    val account: AquaOwnAccountSummary,
    val recoveryKey: String,
    val isPasswordReset: Boolean
)

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit
) {
    val c = AquaTheme.colors
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val ownAuthManager = remember(context) { AquaOwnAuthManager(context).also { it.syncFromSavedState() } }
    val lockManager = remember(context) { AquaAccountLockManager(context) }
    val savedAccounts by AquaOwnAuthManager.accountsFlow.collectAsStateWithLifecycle()
    val readiness = remember(context) { inspectAuthReadiness(context) }
    val biometricSupported = remember(context) { BiometricAuthHelper.isBiometricAvailable(context) }

    var authMode by rememberSaveable { mutableStateOf(AquaAuthMode.SIGN_IN) }
    var isGoogleLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    // Sign-In state
    var signInIdentifier by rememberSaveable { mutableStateOf("") }
    var signInPassword by remember { mutableStateOf("") }
    var signInPwVisible by remember { mutableStateOf(false) }

    // Registration state
    var regName by rememberSaveable { mutableStateOf("") }
    var regIdentifier by rememberSaveable { mutableStateOf("") }
    var regPassword by remember { mutableStateOf("") }
    var regConfirmPassword by remember { mutableStateOf("") }
    var regPwVisible by remember { mutableStateOf(false) }
    var regEnableBiometric by rememberSaveable { mutableStateOf(biometricSupported) }
    var regOptionalPin by remember { mutableStateOf("") }

    // Recovery state
    var recIdentifier by rememberSaveable { mutableStateOf("") }
    var recKey by remember { mutableStateOf("") }
    var recNewPassword by remember { mutableStateOf("") }
    var recPwVisible by remember { mutableStateOf(false) }

    // One-time Recovery Key reveal dialog (shown before activating session so user can copy key)
    var pendingRecoveryReveal by remember { mutableStateOf<PendingRecoveryKeyReveal?>(null) }
    var recoveryCopied by remember { mutableStateOf(false) }

    val signInInteraction = remember { MutableInteractionSource() }
    val googleInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
            scope = scope
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accentCyan,
        unfocusedBorderColor = c.borderGlow,
        focusedTextColor = c.textPrimary,
        unfocusedTextColor = c.textPrimary,
        focusedLabelColor = c.accentCyan,
        unfocusedLabelColor = c.textMuted
    )

    val matchingSavedForBiometric = remember(savedAccounts, signInIdentifier) {
        val q = signInIdentifier.trim().lowercase()
        when {
            q.isNotBlank() -> savedAccounts.firstOrNull {
                it.biometricEnabled && (it.identifier == q || it.email == q)
            }
            savedAccounts.size == 1 -> savedAccounts.firstOrNull { it.biometricEnabled }
            else -> null
        }
    }

    AquaBackdropBox(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .padding(20.dp)
    ) {
        AquaAdaptiveContainer(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) { spec ->
            val useSplitHero = spec.availableWidth >= 820.dp

            val heroBannerCard: @Composable (Modifier) -> Unit = { bannerModifier ->
                AquaAnimatedEntrance(index = 0) {
                    Box(
                        modifier = bannerModifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(28.dp))
                            .border(1.dp, c.borderGlow, RoundedCornerShape(28.dp))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_aqua_aurora_backdrop),
                            contentDescription = "Aqua AI Neural Core Banner",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0xFF030B16).copy(alpha = 0.92f))
                                    )
                                )
                        )
                        Image(
                            painter = painterResource(id = R.drawable.img_aqua_vault_emblem),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(16.dp)
                                .size(if (useSplitHero) 72.dp else 56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, c.accentCyan.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(20.dp)
                        ) {
                            Surface(
                                color = c.accentCyan.copy(alpha = 0.18f),
                                shape = CircleShape,
                                modifier = Modifier.border(1.dp, c.accentCyan.copy(alpha = 0.5f), CircleShape)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AquaStatusPulseDot(color = c.accentCyan, size = 7.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = c.accentCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "AQUA AI IDENTITY SYSTEM",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.accentCyan
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "AQUA AI",
                                style = MaterialTheme.typography.displaySmall,
                                color = Color(0xFFEAF6FF)
                            )
                            Text(
                                text = "First-Party Aqua Accounts • PBKDF2 Vault • Optional Google Cloud Sync",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFB4D0E8)
                            )
                        }
                    }
                }
            }

            val authFormColumn: @Composable (Modifier) -> Unit = { colModifier ->
                Column(
                    modifier = colModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Own Aqua AI Auth Card
                    AquaAnimatedEntrance(index = 1) {
                        AquaGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Filled.Shield, contentDescription = null, tint = c.accentCyan, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "Aqua AI Account Auth",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = c.textPrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    AquaStatusPill(label = "PBKDF2 + AES-GCM", accent = c.accentTeal)
                                }

                                // Mode Selector Tabs
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AquaAuthMode.entries.forEach { mode ->
                                        val selected = authMode == mode
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                authMode = mode
                                                errorMessage = null
                                                infoMessage = null
                                            },
                                            label = { Text(mode.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = c.accentCyan.copy(alpha = 0.22f),
                                                selectedLabelColor = c.accentCyan,
                                                labelColor = c.textMuted
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("auth_tab_${mode.id}")
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = errorMessage != null, enter = fadeIn()) {
                                    errorMessage?.let { msg ->
                                        Surface(
                                            color = c.error.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = msg,
                                                color = c.error,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = infoMessage != null, enter = fadeIn()) {
                                    infoMessage?.let { msg ->
                                        Surface(
                                            color = c.success.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = msg,
                                                color = c.success,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                }

                                when (authMode) {
                                    AquaAuthMode.SIGN_IN -> {
                                        if (savedAccounts.isNotEmpty()) {
                                            Text(
                                                text = "Saved Aqua Accounts on Device:",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = c.textMuted
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                savedAccounts.forEach { acc ->
                                                    val active = signInIdentifier.equals(acc.identifier, ignoreCase = true) ||
                                                        signInIdentifier.equals(acc.email, ignoreCase = true)
                                                    FilterChip(
                                                        selected = active,
                                                        onClick = {
                                                            signInIdentifier = acc.identifier
                                                            errorMessage = null
                                                        },
                                                        label = { Text("${acc.displayName} (${acc.identifier})") },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = c.accentTeal.copy(alpha = 0.22f),
                                                            selectedLabelColor = c.accentTeal,
                                                            labelColor = c.textMuted
                                                        )
                                                    )
                                                }
                                            }
                                        }

                                        OutlinedTextField(
                                            value = signInIdentifier,
                                            onValueChange = {
                                                signInIdentifier = it
                                                errorMessage = null
                                            },
                                            label = { Text("Email or @handle") },
                                            placeholder = { Text("you@domain.com or @handle") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_signin_identifier_input")
                                        )

                                        OutlinedTextField(
                                            value = signInPassword,
                                            onValueChange = {
                                                signInPassword = it
                                                errorMessage = null
                                            },
                                            label = { Text("Aqua Password") },
                                            singleLine = true,
                                            visualTransformation = if (signInPwVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            trailingIcon = {
                                                IconButton(onClick = { signInPwVisible = !signInPwVisible }) {
                                                    Icon(
                                                        imageVector = if (signInPwVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                        contentDescription = if (signInPwVisible) "Hide password" else "Show password",
                                                        tint = c.textMuted
                                                    )
                                                }
                                            },
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_signin_password_input")
                                        )

                                        Button(
                                            onClick = {
                                                errorMessage = null
                                                when (val res = ownAuthManager.signInWithPassword(signInIdentifier, signInPassword)) {
                                                    is AquaSignInResult.Success -> {
                                                        signInPassword = ""
                                                        onAuthSuccess()
                                                    }
                                                    is AquaSignInResult.InvalidCredentials -> {
                                                        errorMessage = "Incorrect password (${res.remainingAttempts} attempt(s) remaining before cooldown)."
                                                    }
                                                    is AquaSignInResult.LockedOut -> {
                                                        errorMessage = "Too many failed attempts. Try again in ${res.retryAfterSeconds}s or use Recovery Key."
                                                    }
                                                    is AquaSignInResult.Error -> {
                                                        errorMessage = res.message
                                                    }
                                                }
                                            },
                                            interactionSource = signInInteraction,
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = c.accentCyan,
                                                contentColor = c.onAccent
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(52.dp)
                                                .aquaPressScale(signInInteraction)
                                                .testTag("aqua_own_signin_button")
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Sign In to Aqua AI", fontWeight = FontWeight.Bold)
                                        }

                                        if (biometricSupported && matchingSavedForBiometric != null && activity != null) {
                                            OutlinedButton(
                                                onClick = {
                                                    errorMessage = null
                                                    BiometricAuthHelper.authenticate(
                                                        activity = activity,
                                                        title = "Aqua AI Biometric Sign-In",
                                                        subtitle = "Verify identity for ${matchingSavedForBiometric.identifier}",
                                                        negativeButtonText = "Use Password",
                                                        onSuccess = {
                                                            when (val res = ownAuthManager.signInWithBiometricVerified(matchingSavedForBiometric.uid)) {
                                                                is AquaSignInResult.Success -> onAuthSuccess()
                                                                is AquaSignInResult.LockedOut -> errorMessage = "Account cooldown active (${res.retryAfterSeconds}s)."
                                                                is AquaSignInResult.Error -> errorMessage = res.message
                                                                is AquaSignInResult.InvalidCredentials -> Unit
                                                            }
                                                        },
                                                        onError = { msg -> errorMessage = msg }
                                                    )
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("aqua_own_biometric_signin_button")
                                            ) {
                                                Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = c.accentTeal)
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Biometric Sign-In (${matchingSavedForBiometric.displayName})",
                                                    color = c.accentTeal
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    recIdentifier = signInIdentifier
                                                    authMode = AquaAuthMode.RECOVER
                                                    errorMessage = null
                                                }
                                            ) {
                                                Text("Forgot password?", color = c.accentCyan)
                                            }
                                            TextButton(
                                                onClick = {
                                                    authMode = AquaAuthMode.REGISTER
                                                    errorMessage = null
                                                }
                                            ) {
                                                Text("New user? Register", color = c.accentTeal)
                                            }
                                        }
                                    }

                                    AquaAuthMode.REGISTER -> {
                                        OutlinedTextField(
                                            value = regName,
                                            onValueChange = {
                                                regName = it
                                                errorMessage = null
                                            },
                                            label = { Text("Display Name") },
                                            placeholder = { Text("Your name") },
                                            singleLine = true,
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_register_name_input")
                                        )

                                        OutlinedTextField(
                                            value = regIdentifier,
                                            onValueChange = {
                                                regIdentifier = it
                                                errorMessage = null
                                            },
                                            label = { Text("Email or @handle") },
                                            placeholder = { Text("you@domain.com or @handle") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_register_identifier_input")
                                        )

                                        OutlinedTextField(
                                            value = regPassword,
                                            onValueChange = {
                                                regPassword = it
                                                errorMessage = null
                                            },
                                            label = { Text("Password (8+ chars, letter & number)") },
                                            singleLine = true,
                                            visualTransformation = if (regPwVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            trailingIcon = {
                                                IconButton(onClick = { regPwVisible = !regPwVisible }) {
                                                    Icon(
                                                        imageVector = if (regPwVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                        contentDescription = if (regPwVisible) "Hide password" else "Show password",
                                                        tint = c.textMuted
                                                    )
                                                }
                                            },
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_register_password_input")
                                        )

                                        OutlinedTextField(
                                            value = regConfirmPassword,
                                            onValueChange = {
                                                regConfirmPassword = it
                                                errorMessage = null
                                            },
                                            label = { Text("Confirm Password") },
                                            singleLine = true,
                                            visualTransformation = if (regPwVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_register_confirm_input")
                                        )

                                        OutlinedTextField(
                                            value = regOptionalPin,
                                            onValueChange = { raw ->
                                                regOptionalPin = raw.filter { it.isDigit() }.take(6)
                                                errorMessage = null
                                            },
                                            label = { Text("Optional 6-Digit App Lock PIN") },
                                            placeholder = { Text("Leave blank or enter 6 digits") },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_register_pin_input")
                                        )

                                        if (biometricSupported) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("Enable Biometric Sign-In", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                                                    Text("Quick fingerprint / face sign-in on this device", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                                }
                                                Switch(
                                                    checked = regEnableBiometric,
                                                    onCheckedChange = { regEnableBiometric = it },
                                                    modifier = Modifier.testTag("aqua_register_biometric_switch")
                                                )
                                            }
                                        }

                                        Button(
                                            onClick = {
                                                errorMessage = null
                                                if (regPassword != regConfirmPassword) {
                                                    errorMessage = "Passwords do not match."
                                                    return@Button
                                                }
                                                if (regOptionalPin.isNotEmpty() && !lockManager.isValidPasscodeFormat(regOptionalPin)) {
                                                    errorMessage = "Optional App Lock PIN must be exactly 6 digits."
                                                    return@Button
                                                }
                                                when (
                                                    val res = ownAuthManager.registerAccount(
                                                        rawIdentifier = regIdentifier,
                                                        rawDisplayName = regName,
                                                        password = regPassword,
                                                        enableBiometric = regEnableBiometric && biometricSupported,
                                                        activateImmediately = false
                                                    )
                                                ) {
                                                    is AquaRegisterResult.Success -> {
                                                        if (regOptionalPin.length == 6) {
                                                            lockManager.setPasscode(res.account.uid, regOptionalPin)
                                                        }
                                                        regPassword = ""
                                                        regConfirmPassword = ""
                                                        regOptionalPin = ""
                                                        recoveryCopied = false
                                                        pendingRecoveryReveal = PendingRecoveryKeyReveal(
                                                            account = res.account,
                                                            recoveryKey = res.oneTimeRecoveryKey,
                                                            isPasswordReset = false
                                                        )
                                                    }
                                                    is AquaRegisterResult.Error -> {
                                                        errorMessage = res.message
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = c.accentCyan,
                                                contentColor = c.onAccent
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(52.dp)
                                                .testTag("aqua_own_register_button")
                                        ) {
                                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Create Aqua AI Account", fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    AquaAuthMode.RECOVER -> {
                                        Text(
                                            text = "Use the one-time Recovery Key issued when you created your account to set a new password and rotate your key.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.textMuted
                                        )

                                        OutlinedTextField(
                                            value = recIdentifier,
                                            onValueChange = {
                                                recIdentifier = it
                                                errorMessage = null
                                            },
                                            label = { Text("Email or @handle") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_recover_identifier_input")
                                        )

                                        OutlinedTextField(
                                            value = recKey,
                                            onValueChange = {
                                                recKey = it
                                                errorMessage = null
                                            },
                                            label = { Text("Recovery Key (AQUA-XXXX-XXXX-XXXX)") },
                                            singleLine = true,
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_recover_key_input")
                                        )

                                        OutlinedTextField(
                                            value = recNewPassword,
                                            onValueChange = {
                                                recNewPassword = it
                                                errorMessage = null
                                            },
                                            label = { Text("New Password (8+ chars, letter & number)") },
                                            singleLine = true,
                                            visualTransformation = if (recPwVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            trailingIcon = {
                                                IconButton(onClick = { recPwVisible = !recPwVisible }) {
                                                    Icon(
                                                        imageVector = if (recPwVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                        contentDescription = if (recPwVisible) "Hide password" else "Show password",
                                                        tint = c.textMuted
                                                    )
                                                }
                                            },
                                            colors = fieldColors,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aqua_recover_new_password_input")
                                        )

                                        Button(
                                            onClick = {
                                                errorMessage = null
                                                when (
                                                    val res = ownAuthManager.resetPasswordWithRecoveryKey(
                                                        rawIdentifier = recIdentifier,
                                                        rawRecoveryKey = recKey,
                                                        newPassword = recNewPassword,
                                                        activateImmediately = false
                                                    )
                                                ) {
                                                    is AquaRecoveryResult.Success -> {
                                                        recKey = ""
                                                        recNewPassword = ""
                                                        recoveryCopied = false
                                                        pendingRecoveryReveal = PendingRecoveryKeyReveal(
                                                            account = res.account,
                                                            recoveryKey = res.newRecoveryKey,
                                                            isPasswordReset = true
                                                        )
                                                    }
                                                    is AquaRecoveryResult.Invalid -> {
                                                        errorMessage = "Invalid recovery key (${res.remainingAttempts} attempt(s) left)."
                                                    }
                                                    is AquaRecoveryResult.LockedOut -> {
                                                        errorMessage = "Recovery cooldown active (${res.retryAfterSeconds}s)."
                                                    }
                                                    is AquaRecoveryResult.Error -> {
                                                        errorMessage = res.message
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = c.accentTeal,
                                                contentColor = c.onAccent
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(52.dp)
                                                .testTag("aqua_recover_submit_button")
                                        ) {
                                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Reset Password & Rotate Key", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Divider + Google Sign-In & Web Portal
                    AquaAnimatedEntrance(index = 2) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HorizontalDivider(modifier = Modifier.weight(1f), color = c.borderGlow)
                                Text(
                                    text = "OR CLOUD SYNC WITH",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted
                                )
                                HorizontalDivider(modifier = Modifier.weight(1f), color = c.borderGlow)
                            }

                            AquaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = if (readiness.firebaseInitialized && readiness.webClientConfigured) {
                                                    Icons.Filled.CheckCircle
                                                } else {
                                                    Icons.Filled.WarningAmber
                                                },
                                                contentDescription = null,
                                                tint = if (readiness.firebaseInitialized && readiness.webClientConfigured) c.success else c.amber,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = readiness.statusSummary,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = c.textPrimary
                                            )
                                        }
                                        AquaStatusPill(
                                            label = if (readiness.firebaseInitialized) "CLOUD READY" else "SETUP",
                                            accent = if (readiness.firebaseInitialized) c.accentCyan else c.amber
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            errorMessage = null
                                            isGoogleLoading = true
                                            onGoogleSignInClicked(
                                                context = context,
                                                credentialManager = credentialManager,
                                                onAuthSuccess = {
                                                    isGoogleLoading = false
                                                    onAuthSuccess()
                                                },
                                                onAuthError = { msg ->
                                                    isGoogleLoading = false
                                                    errorMessage = msg
                                                },
                                                scope = scope,
                                                onAuthCancelled = {
                                                    isGoogleLoading = false
                                                }
                                            )
                                        },
                                        enabled = !isGoogleLoading,
                                        interactionSource = googleInteraction,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = c.elevatedSurface,
                                            contentColor = c.textPrimary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .border(1.dp, c.accentCyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                            .aquaPressScale(googleInteraction)
                                            .testTag("google_sign_in_button")
                                    ) {
                                        if (isGoogleLoading) {
                                            CircularProgressIndicator(
                                                color = c.accentCyan,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.AccountCircle,
                                                contentDescription = null,
                                                tint = c.accentCyan,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = "Sign in with Google",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(AQUA_PORTAL_URL)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("auth_open_portal_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            tint = c.accentTeal,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Open Aqua Web Auth & Trust Portal", color = c.accentTeal)
                                    }
                                }
                            }

                            Text(
                                text = "Eligible for ages 13+ • PBKDF2-HMAC-SHA256 & Keystore AES-GCM local auth or Firebase Cloud Sync",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (useSplitHero) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 1080.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        heroBannerCard(
                            Modifier
                                .weight(0.95f)
                                .height(420.dp)
                        )
                        authFormColumn(Modifier.weight(1.05f))
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 540.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        heroBannerCard(Modifier.height(210.dp))
                        authFormColumn(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    pendingRecoveryReveal?.let { reveal ->
        AlertDialog(
            onDismissRequest = {
                val uid = reveal.account.uid
                pendingRecoveryReveal = null
                ownAuthManager.activateRegisteredSession(uid)
                onAuthSuccess()
            },
            title = {
                Text(
                    if (reveal.isPasswordReset) "Password Reset & New Recovery Key"
                    else "Save Your One-Time Recovery Key"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Aqua ID: ${reveal.account.aquaId} (${reveal.account.identifier}). Store this recovery key safely — it is hashed locally and never shown again:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        color = c.elevatedSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, c.accentCyan.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    ) {
                        Text(
                            text = reveal.recoveryKey,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = c.accentCyan,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                                .testTag("aqua_recovery_key_value")
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Aqua Recovery Key", reveal.recoveryKey))
                            recoveryCopied = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("aqua_recovery_dialog_copy_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (recoveryCopied) "Copied to Clipboard" else "Copy Recovery Key")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val uid = reveal.account.uid
                        pendingRecoveryReveal = null
                        ownAuthManager.activateRegisteredSession(uid)
                        onAuthSuccess()
                    },
                    modifier = Modifier.testTag("aqua_recovery_dialog_continue_button")
                ) {
                    Text("Continue to Aqua AI")
                }
            }
        )
    }
}
