package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ads.AquaAdPolicy
import com.example.ads.AquaAdsManager
import com.example.ui.theme.AquaTheme
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import kotlin.math.roundToInt

/**
 * Policy-aware Anchored Adaptive Banner Ad composable.
 * Keeps the AdView properly attached to the Android view hierarchy during load and wires
 * lifecycle pause/resume/destroy while collapsing cleanly to 0dp when hidden or unfilled.
 */
@Composable
fun AquaAdaptiveBannerAd(
    policy: AquaAdPolicy,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    adUnitId: String = AquaAdsManager.resolveBannerAdUnitId()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentVisible by rememberUpdatedState(visible)
    val c = AquaTheme.colors

    if (!policy.eligible || !AquaAdsManager.isValidAdUnitId(adUnitId)) {
        return
    }

    var sdkInitialized by remember { mutableStateOf(false) }
    var adLoaded by remember(adUnitId) { mutableStateOf(false) }

    LaunchedEffect(policy) {
        AquaAdsManager.initializeIfEligible(context, policy) { ready ->
            sdkInitialized = ready
        }
    }

    if (!sdkInitialized) {
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("aqua_ad_banner_container")
    ) {
        val widthDp = maxWidth.value.roundToInt().coerceAtLeast(320)
        val adView = remember(adUnitId, widthDp) {
            runCatching {
                AdView(context).apply {
                    this.adUnitId = adUnitId
                    setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp))
                }
            }.getOrNull()
        }

        if (adView != null) {
            DisposableEffect(adView, lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> runCatching { adView.pause() }
                        Lifecycle.Event.ON_RESUME -> if (currentVisible) runCatching { adView.resume() }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    runCatching { adView.destroy() }
                }
            }

            LaunchedEffect(adView, visible) {
                if (visible) {
                    runCatching { adView.resume() }
                } else {
                    runCatching { adView.pause() }
                }
            }

            LaunchedEffect(adView, policy.nonPersonalizedOnly, policy.maxAdContentRating) {
                adLoaded = false
                adView.adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        adLoaded = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        adLoaded = false
                    }
                }
                runCatching {
                    AquaAdsManager.applyRequestConfiguration(policy)
                    adView.loadAd(AquaAdsManager.buildAdRequest(policy))
                }
            }

            val showBannerUi = visible && adLoaded
            Surface(
                color = c.deepSurface,
                modifier = if (showBannerUi) {
                    Modifier.fillMaxWidth().wrapContentHeight()
                } else {
                    Modifier.fillMaxWidth().height(0.dp).alpha(0f)
                }
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedVisibility(
                        visible = showBannerUi,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = c.borderGlow.copy(alpha = 0.5f), thickness = 1.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sponsored Ad",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textMuted,
                                    modifier = Modifier
                                        .background(c.elevatedSurface, RoundedCornerShape(4.dp))
                                        .border(0.5.dp, c.borderGlow.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                                Text(
                                    text = policy.summaryLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = c.textMuted
                                )
                            }
                        }
                    }
                    AndroidView(
                        factory = { adView },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (showBannerUi) 2.dp else 0.dp)
                            .testTag("aqua_ad_banner_view")
                    )
                }
            }
        }
    }
}
