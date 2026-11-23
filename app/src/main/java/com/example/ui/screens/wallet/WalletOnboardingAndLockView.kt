package com.example.ui.screens.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AquaTheme
import com.example.wallet.core.AquaWalletCoordinator
import com.example.wallet.core.WalletSecuritySettings
import com.example.wallet.security.BiometricAuthHelper
import com.example.wallet.security.WalletScreenSecurityHelper.findFragmentActivity

@Composable
fun WalletLockGateScreen(
    settings: WalletSecuritySettings,
    coordinator: AquaWalletCoordinator
) {
    val c = AquaTheme.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    var pinInput by remember { mutableStateOf("") }
    var authFeedback by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (settings.emergencyLocked) Icons.Filled.Warning else Icons.Filled.Lock,
            contentDescription = "Wallet locked",
            tint = if (settings.emergencyLocked) c.error else c.accentCyan,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = if (settings.emergencyLocked) "EMERGENCY WALLET LOCK ACTIVE" else "Aqua Wallet Locked",
            style = MaterialTheme.typography.headlineSmall,
            color = if (settings.emergencyLocked) c.error else c.textPrimary,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (settings.emergencyLocked) {
                "All private key access, signing, and outbound transfers are frozen on this device. Authenticate to lift Emergency Lock."
            } else {
                "Verify your Wallet PIN or Biometrics to unlock local signing and recovery backup access."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = c.textMuted
        )
        Spacer(Modifier.height(20.dp))

        if (settings.hasPin) {
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) pinInput = it },
                label = { Text("Wallet PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accentCyan,
                    unfocusedBorderColor = c.borderGlow,
                    focusedTextColor = c.textPrimary,
                    unfocusedTextColor = c.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_unlock_pin_input")
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    verifying = true
                    authFeedback = null
                    val attempt = pinInput
                    if (settings.emergencyLocked) {
                        coordinator.clearEmergencyLockWithPinAsync(attempt) { ok ->
                            verifying = false
                            if (!ok) authFeedback = "Incorrect PIN." else pinInput = ""
                        }
                    } else {
                        coordinator.unlockWithPinAsync(attempt) { ok ->
                            verifying = false
                            if (!ok) authFeedback = "Incorrect PIN." else pinInput = ""
                        }
                    }
                },
                enabled = !verifying && pinInput.length >= 4,
                colors = ButtonDefaults.buttonColors(containerColor = c.accentCyan, contentColor = c.onAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("wallet_unlock_pin_button")
            ) {
                if (verifying) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onAccent)
                } else {
                    Text(
                        if (settings.emergencyLocked) "Clear Emergency Lock with PIN" else "Unlock with PIN",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (settings.biometricEnabled && activity != null && BiometricAuthHelper.isBiometricAvailable(context)) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    BiometricAuthHelper.authenticate(
                        activity = activity,
                        title = if (settings.emergencyLocked) "Deactivate Emergency Lock" else "Unlock Aqua Crypto Wallet",
                        subtitle = "Biometric verification stays strictly on-device",
                        onSuccess = {
                            if (settings.emergencyLocked) {
                                coordinator.clearEmergencyLockWithBiometric()
                            } else {
                                coordinator.unlockWithBiometric()
                            }
                        },
                        onError = { err -> authFeedback = err }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("wallet_unlock_biometric_button")
            ) {
                Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = c.accentCyan)
                Spacer(Modifier.width(8.dp))
                Text("Authenticate with Biometrics", color = c.accentCyan)
            }
        } else if (!settings.hasPin && settings.emergencyLocked) {
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { coordinator.clearEmergencyLockWithPin("") },
                colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("wallet_clear_emergency_no_pin")
            ) {
                Text("Deactivate Emergency Lock")
            }
        }

        authFeedback?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = c.amber, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun WalletOnboardingView(
    coordinator: AquaWalletCoordinator,
    busy: Boolean,
    showCancel: Boolean = false,
    onDismiss: () -> Unit = {}
) {
    val c = AquaTheme.colors
    var mode by remember { mutableIntStateOf(0) } // 0 Create, 1 Import Phrase, 2 Watch Only, 3 Restore Encrypted JSON
    var label by remember { mutableStateOf("") }
    var wordCount by remember { mutableIntStateOf(12) }
    var passphrase by remember { mutableStateOf("") }
    var mnemonicInput by remember { mutableStateOf("") }
    var watchEvm by remember { mutableStateOf("") }
    var watchSol by remember { mutableStateOf("") }
    var watchBtc by remember { mutableStateOf("") }
    var backupJson by remember { mutableStateOf("") }
    var backupPassword by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                color = c.cardSurface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, c.accentCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = c.accentCyan)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Self-Custodial Native Multi-Chain Vault",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary
                        )
                        Text(
                            text = "Entropy is generated locally via SecureRandom and encrypted inside Android Keystore AES-256-GCM. Keys never touch Firebase, AI models, or external servers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Create", "Phrase", "Watch", "Backup").forEachIndexed { idx, title ->
                    FilterChip(
                        selected = mode == idx,
                        onClick = { mode = idx },
                        label = { Text(title, maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.accentCyan.copy(alpha = 0.2f),
                            selectedLabelColor = c.accentCyan,
                            labelColor = c.textMuted
                        ),
                        modifier = Modifier.testTag("onboarding_mode_$idx")
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = c.cardSurface),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, c.borderGlow, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (mode) {
                        0 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.AddCircleOutline, contentDescription = null, tint = c.accentCyan)
                                Spacer(Modifier.width(8.dp))
                                Text("Create New Multi-Chain Wallet", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            }
                            Text(
                                "Generates 128-bit (12 words) or 256-bit (24 words) BIP-39 phrase and derives Ethereum, BSC, Polygon, Base, Arbitrum, Solana & Bitcoin SegWit accounts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textMuted
                            )
                            WalletField(label, { label = it }, "Wallet Label", "Aqua Primary")
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(12, 24).forEach { count ->
                                    FilterChip(
                                        selected = wordCount == count,
                                        onClick = { wordCount = count },
                                        label = { Text("$count Words") },
                                        modifier = Modifier.testTag("create_word_count_$count")
                                    )
                                }
                            }
                            WalletField(passphrase, { passphrase = it }, "Optional BIP-39 Passphrase", "Leave empty for standard derivation", isSecret = true)
                            Button(
                                onClick = {
                                    coordinator.createWallet(
                                        label = label.ifBlank { "Aqua Primary Wallet" },
                                        wordCount = wordCount,
                                        passphrase = passphrase,
                                        onSuccess = { if (showCancel) onDismiss() }
                                    )
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColors(containerColor = c.accentCyan, contentColor = c.onAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wallet_create_submit_button")
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onAccent)
                                } else {
                                    Text("Generate Native Wallet", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        1 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Key, contentDescription = null, tint = c.accentCyan)
                                Spacer(Modifier.width(8.dp))
                                Text("Import BIP-39 Recovery Phrase", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            }
                            WalletField(label, { label = it }, "Wallet Label", "Imported Wallet")
                            OutlinedTextField(
                                value = mnemonicInput,
                                onValueChange = { mnemonicInput = it },
                                label = { Text("12 or 24 Recovery Words") },
                                placeholder = { Text("Enter space-separated BIP-39 words") },
                                minLines = 3,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = c.accentCyan,
                                    unfocusedBorderColor = c.borderGlow,
                                    focusedTextColor = c.textPrimary,
                                    unfocusedTextColor = c.textPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wallet_import_mnemonic_input")
                            )
                            WalletField(passphrase, { passphrase = it }, "Optional BIP-39 Passphrase", "Leave empty if none", isSecret = true)
                            Button(
                                onClick = {
                                    coordinator.importMnemonicWallet(
                                        label = label.ifBlank { "Imported Wallet" },
                                        phrase = mnemonicInput,
                                        passphrase = passphrase,
                                        onSuccess = { if (showCancel) onDismiss() }
                                    )
                                },
                                enabled = !busy && mnemonicInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = c.accentCyan, contentColor = c.onAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wallet_import_mnemonic_button")
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onAccent)
                                } else {
                                    Text("Validate & Import Wallet", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        2 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, tint = c.amber)
                                Spacer(Modifier.width(8.dp))
                                Text("Add Watch-Only Portfolio", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            }
                            Text("Monitor live on-chain balances & transactions without storing private keys.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                            WalletField(label, { label = it }, "Label", "Cold Storage Watch")
                            WalletField(watchEvm, { watchEvm = it }, "EVM Address (Optional)", "0x...")
                            WalletField(watchSol, { watchSol = it }, "Solana Address (Optional)", "Base58 public key")
                            WalletField(watchBtc, { watchBtc = it }, "Bitcoin Address (Optional)", "bc1q... or tb1q...")
                            Button(
                                onClick = {
                                    coordinator.importWatchOnlyWallet(
                                        label = label.ifBlank { "Watch-Only Portfolio" },
                                        evmAddr = watchEvm,
                                        solAddr = watchSol,
                                        btcAddr = watchBtc,
                                        onSuccess = { if (showCancel) onDismiss() }
                                    )
                                },
                                enabled = !busy && (watchEvm.isNotBlank() || watchSol.isNotBlank() || watchBtc.isNotBlank()),
                                colors = ButtonDefaults.buttonColors(containerColor = c.amber, contentColor = c.onAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wallet_import_watch_button")
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onAccent)
                                } else {
                                    Text("Add Watch-Only Wallet", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        3 -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Restore, contentDescription = null, tint = c.accentCyan)
                                Spacer(Modifier.width(8.dp))
                                Text("Restore Password-Encrypted Backup", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            }
                            Text("Restores portable aqua_encrypted_wallet_v1 JSON independently of Firebase.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                            OutlinedTextField(
                                value = backupJson,
                                onValueChange = { backupJson = it },
                                label = { Text("Encrypted Backup JSON") },
                                minLines = 3,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = c.accentCyan,
                                    unfocusedBorderColor = c.borderGlow,
                                    focusedTextColor = c.textPrimary,
                                    unfocusedTextColor = c.textPrimary
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("wallet_restore_json_input")
                            )
                            WalletField(backupPassword, { backupPassword = it }, "Backup Decryption Password", "Enter encryption password", isSecret = true)
                            Button(
                                onClick = {
                                    coordinator.restoreEncryptedBackup(
                                        backupJson = backupJson,
                                        password = backupPassword,
                                        onSuccess = { if (showCancel) onDismiss() }
                                    )
                                },
                                enabled = !busy && backupJson.isNotBlank() && backupPassword.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = c.accentCyan, contentColor = c.onAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wallet_restore_backup_button")
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onAccent)
                                } else {
                                    Text("Decrypt & Restore Wallet", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (showCancel) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_cancel_button")
                        ) {
                            Text("Cancel", color = c.textMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WalletField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    isSecret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    val c = AquaTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (isSecret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accentCyan,
            unfocusedBorderColor = c.borderGlow,
            focusedTextColor = c.textPrimary,
            unfocusedTextColor = c.textPrimary
        ),
        modifier = modifier.fillMaxWidth()
    )
}
