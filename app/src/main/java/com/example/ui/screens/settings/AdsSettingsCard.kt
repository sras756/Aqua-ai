package com.example.ui.screens.settings

import android.app.Activity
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
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PrivacyTip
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
                    Icon(Icons.Filled.Campaign, contentDescription = null, tint = c.accentCyan)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "AdMob Ads & Privacy",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                }
                AquaStatusPill(
                    label = if (under13Blocked) "COPPA OFF" else if (isTestIds) "TEST ADS" else "LIVE ADS",
                    accent = if (under13Blocked) c.amber else if (isTestIds) c.accentTeal else c.success,
                    modifier = Modifier.testTag("settings_ads_status_pill")
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.elevatedSurface, RoundedCornerShape(12.dp))
                    .border(1.dp, c.borderGlow.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Active Policy: ${policy.summaryLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.accentCyan,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("settings_ads_policy_label")
                )
                Text(
                    text = if (isTestIds) {
                        "Google Mobile Ads SDK initialized with Google's official Android Test IDs. Set ADMOB_* keys in AI Studio Secrets before Play release."
                    } else {
                        "Google Mobile Ads SDK configured with your production AdMob App & Ad Unit IDs. Ads are hidden on Wallet & Lock screens."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted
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
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Show Adaptive Banner Ads",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary
                    )
                    Text(
                        text = if (under13Blocked) {
                            "Automatically blocked for profiles under 13"
                        } else {
                            "Non-intrusive bottom bar outside Wallet & Lock flows"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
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
                            text = if (minorLockedNpa) {
                                "Enforced automatically for Teen (13–17) or unconfirmed age"
                            } else {
                                "Disable interest-based AdMob targeting (npa=1)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
                Switch(
                    checked = policy.nonPersonalizedOnly,
                    enabled = !minorLockedNpa && !under13Blocked,
                    onCheckedChange = { npa ->
                        onUpdateAdPreferences(adPreferences.copy(nonPersonalizedOnly = npa))
                    },
                    modifier = Modifier.testTag("settings_ads_npa_switch")
                )
            }

            val statusText = when (val st = rewardedState) {
                RewardedAdState.Idle -> "Optional: load & watch a short AdMob rewarded video to support Aqua AI."
                RewardedAdState.Loading -> "Requesting rewarded ad from Google AdMob..."
                RewardedAdState.Ready -> "Rewarded ad loaded and ready to view."
                RewardedAdState.Showing -> "Playing rewarded ad..."
                is RewardedAdState.RewardEarned -> "Thank you! Verified AdMob reward earned (${st.amount} ${st.type})."
                is RewardedAdState.Failed -> st.message
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = when (rewardedState) {
                    is RewardedAdState.RewardEarned -> c.success
                    is RewardedAdState.Failed -> c.amber
                    RewardedAdState.Ready -> c.accentCyan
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
                        color = c.accentCyan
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
