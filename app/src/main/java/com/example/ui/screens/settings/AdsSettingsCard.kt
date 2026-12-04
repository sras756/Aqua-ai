package com.example.ui.screens.settings

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ads.AquaAdsManager
import com.example.ads.RewardedAdState
import com.example.data.local.AdPreferencesConfig
import com.example.data.model.UserSettings
import com.example.domain.AgeTier
import com.example.ui.components.AquaGlassCard
import com.example.ui.components.AquaStatusPill
import com.example.ui.theme.AquaTheme

@Composable
fun AdsMonetizationAndPrivacyCard(
    settings: UserSettings,
    adPreferences: AdPreferencesConfig,
    onUpdateAdPreferences: (AdPreferencesConfig) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val c = AquaTheme.colors
    val policy = AquaAdsManager.resolveAdPolicy(settings, adPreferences)
    val rewardedState by AquaAdsManager.rewardedState.collectAsStateWithLifecycle()
    val isTestIds = AquaAdsManager.isUsingOfficialGoogleTestIds()
    val under13Blocked = policy.ageTier == AgeTier.UNDER_13_BLOCKED
    val minorLockedNpa = policy.isMinorOrUnsetProtected
    val adFreeActive = !under13Blocked && !adPreferences.adsEnabled

    AquaGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_ads_card")
    ) {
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
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (adFreeActive) Icons.Filled.VerifiedUser else Icons.Filled.Campaign,
                        contentDescription = null,
                        tint = if (adFreeActive) c.success else c.accentCyan
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Ad-Free Mode & Ad Privacy",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                }
                AquaStatusPill(
                    label = when {
                        under13Blocked -> "COPPA OFF"
                        adFreeActive -> "AD-FREE"
                        isTestIds -> "TEST ADS"
                        else -> "LIVE ADS"
                    },
                    accent = when {
                        under13Blocked -> c.amber
                        adFreeActive -> c.success
                        isTestIds -> c.accentTeal
                        else -> c.success
                    },
                    modifier = Modifier.testTag("settings_ads_status_pill")
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                    .border(
                        1.dp,
                        if (adFreeActive) c.success.copy(alpha = 0.5f) else c.borderGlow.copy(alpha = 0.45f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Active Policy: ${policy.summaryLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (adFreeActive) c.success else c.accentCyan,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("settings_ads_policy_label")
                )
                Text(
                    text = when {
                        under13Blocked -> "All banner and rewarded ads are automatically blocked under COPPA protection for profiles under 13."
                        adFreeActive -> "Ad-Free Mode is active across Aqua AI. Bottom banner ads and rewarded prompts are completely hidden."
                        isTestIds -> "Google Mobile Ads SDK initialized with Google's official Android Test IDs. Set ADMOB_* keys in AI Studio Secrets before Play release."
                        else -> "Google Mobile Ads SDK configured with your production AdMob App & Ad Unit IDs. Ads are hidden on Wallet & Lock screens."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted
                )
            }

            AnimatedVisibility(
                visible = adFreeActive,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.success.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .border(1.dp, c.success.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("settings_ad_free_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Block,
                        contentDescription = null,
                        tint = c.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Ad-Free Experience Enabled — distraction-free workspace active.",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.success,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Show In-App Ads",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary
                    )
                    Text(
                        text = when {
                            under13Blocked -> "Automatically blocked for profiles under 13"
                            adFreeActive -> "Off • Ad-Free Mode active (toggle on to re-enable ads)"
                            else -> "Toggle off to enjoy an Ad-Free experience across Aqua AI"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (adFreeActive) c.success else c.textMuted
                    )
                }
                Switch(
                    checked = !under13Blocked && adPreferences.adsEnabled,
                    enabled = !under13Blocked,
                    onCheckedChange = { enabled ->
                        onUpdateAdPreferences(adPreferences.copy(adsEnabled = enabled))
                    },
                    modifier = Modifier.testTag("settings_ads_enabled_switch")
                )
            }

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
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(Icons.Filled.PrivacyTip, contentDescription = null, tint = c.accentTeal, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            text = "Non-Personalized Ads Only",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textPrimary
                        )
                        Text(
                            text = when {
                                adFreeActive -> "Unavailable while Ad-Free Mode is active"
                                minorLockedNpa -> "Enforced automatically for Teen (13–17) or unconfirmed age"
                                else -> "Disable interest-based AdMob targeting (npa=1)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
                Switch(
                    checked = policy.nonPersonalizedOnly,
                    enabled = !minorLockedNpa && !under13Blocked && adPreferences.adsEnabled,
                    onCheckedChange = { npa ->
                        onUpdateAdPreferences(adPreferences.copy(nonPersonalizedOnly = npa))
                    },
                    modifier = Modifier.testTag("settings_ads_npa_switch")
                )
            }

            val statusText = when {
                adFreeActive -> "Ad-Free Mode is active. Re-enable In-App Ads above if you wish to load optional support ads."
                else -> when (val st = rewardedState) {
                    RewardedAdState.Idle -> "Optional: load & watch a short AdMob rewarded video to support Aqua AI."
                    RewardedAdState.Loading -> "Requesting rewarded ad from Google AdMob..."
                    RewardedAdState.Ready -> "Rewarded ad loaded and ready to view."
                    RewardedAdState.Showing -> "Playing rewarded ad..."
                    is RewardedAdState.RewardEarned -> "Thank you! Verified AdMob reward earned (${st.amount} ${st.type})."
                    is RewardedAdState.Failed -> st.message
                }
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    adFreeActive -> c.textMuted
                    rewardedState is RewardedAdState.RewardEarned -> c.success
                    rewardedState is RewardedAdState.Failed -> c.amber
                    rewardedState == RewardedAdState.Ready -> c.accentCyan
                    else -> c.textMuted
                },
                modifier = Modifier.testTag("settings_rewarded_ad_status")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { AquaAdsManager.loadRewardedAd(context, policy) },
                    enabled = policy.eligible && rewardedState != RewardedAdState.Loading && rewardedState != RewardedAdState.Showing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_load_rewarded_ad_button")
                ) {
                    Text(
                        text = if (rewardedState == RewardedAdState.Loading) "Loading..." else "Load Support Ad",
                        color = if (policy.eligible) c.accentCyan else c.textMuted
                    )
                }

                Button(
                    onClick = { AquaAdsManager.showRewardedAd(activity) },
                    enabled = policy.eligible && rewardedState == RewardedAdState.Ready && activity != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.accentCyan,
                        contentColor = c.onAccent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_watch_rewarded_ad_button")
                ) {
                    Icon(Icons.Filled.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Watch Ad", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
