package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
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

private const val AQUA_PORTAL_URL = "https://sras756.github.io/Aqua-ai/"

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit
) {
    val c = AquaTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val readiness = remember(context) { inspectAuthReadiness(context) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val signInInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
            scope = scope
        )
    }

    AquaBackdropBox(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(24.dp)
    ) {
        AquaAdaptiveContainer(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) { spec ->
            val useSplitHero = spec.availableWidth >= 760.dp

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
                                .size(if (useSplitHero) 72.dp else 58.dp)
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
                                text = "Unified App & Web Auth • Passcode Vault • Multi-Chain Wallet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFB4D0E8)
                            )
                        }
                    }
                }
            }

            val securityAndSignInColumn: @Composable (Modifier) -> Unit = { colModifier ->
                Column(
                    modifier = colModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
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
                                            style = MaterialTheme.typography.labelMedium,
                                            color = c.textPrimary
                                        )
                                    }
                                    AquaStatusPill(
                                        label = if (readiness.firebaseInitialized) "ZERO-TRUST" else "SETUP",
                                        accent = if (readiness.firebaseInitialized) c.accentCyan else c.amber
                                    )
                                }
                                SecurityFeatureRow(
                                    icon = Icons.Filled.Shield,
                                    title = "Firebase & Google Credential Gate",
                                    subtitle = "Per-UID isolated Firestore storage with Age 13+ & Teen guardrails verified on sign-in."
                                )
                                SecurityFeatureRow(
                                    icon = Icons.Filled.Lock,
                                    title = "Aqua Passcode & Biometric Lock",
                                    subtitle = "Optional PBKDF2-HMAC-SHA256 6-digit app passcode & hardware biometrics in Settings."
                                )
                                SecurityFeatureRow(
                                    icon = Icons.Filled.Memory,
                                    title = "Unified Website & App Portal Sync",
                                    subtitle = "Syncs your Aqua ID and Privacy/Terms acceptance across the app & web trust portal."
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = errorMessage != null, enter = fadeIn()) {
                        errorMessage?.let { msg ->
                            Surface(
                                color = c.error.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = msg,
                                    color = c.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(14.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    AquaAnimatedEntrance(index = 2) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        onAuthSuccess = {
                                            isLoading = false
                                            onAuthSuccess()
                                        },
                                        onAuthError = { msg ->
                                            isLoading = false
                                            errorMessage = msg
                                        },
                                        scope = scope,
                                        onAuthCancelled = {
                                            isLoading = false
                                        }
                                    )
                                },
                                enabled = !isLoading,
                                interactionSource = signInInteraction,
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.accentCyan,
                                    contentColor = c.onAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .aquaPressScale(signInInteraction)
                                    .testTag("google_sign_in_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        color = c.onAccent,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.AccountCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "Sign in with Google",
                                        style = MaterialTheme.typography.titleMedium,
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

                            Text(
                                text = "Eligible for ages 13+ • Protected by Firebase Auth & Zero-Trust Firestore rules",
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
                            .widthIn(max = 1040.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        heroBannerCard(
                            Modifier
                                .weight(1.05f)
                                .height(360.dp)
                        )
                        securityAndSignInColumn(Modifier.weight(0.95f))
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 540.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        heroBannerCard(Modifier.height(228.dp))
                        securityAndSignInColumn(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityFeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    val c = AquaTheme.colors
    Row(verticalAlignment = Alignment.Top) {
        Surface(
            color = c.accentAzure.copy(alpha = 0.2f),
            shape = CircleShape,
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = c.accentTeal,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        }
    }
}
