package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Bundle
import com.example.BuildConfig
import com.example.data.local.AdPreferencesConfig
import com.example.data.model.UserSettings
import com.example.domain.AgeTier
import com.example.domain.UserProfilePolicy
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AquaAdPolicy(
    val eligible: Boolean,
    val ageTier: AgeTier,
    val isMinorOrUnsetProtected: Boolean,
    val nonPersonalizedOnly: Boolean,
    val maxAdContentRating: String,
    val tagForUnderAgeOfConsent: Int,
    val summaryLabel: String
)

sealed interface RewardedAdState {
    data object Idle : RewardedAdState
    data object Loading : RewardedAdState
    data object Ready : RewardedAdState
    data object Showing : RewardedAdState
    data class RewardEarned(val amount: Int, val type: String) : RewardedAdState
    data class Failed(val message: String) : RewardedAdState
}

/**
 * Coordinates Google Mobile Ads (AdMob) initialization, COPPA / Teen 13-17 RequestConfiguration
 * enforcement, non-personalized ads (NPA) privacy preference, Adaptive Banners, and Rewarded Ads.
 */
object AquaAdsManager {
    private const val OFFICIAL_TEST_PREFIX = "ca-app-pub-3940256099942544"
    private val APP_ID_REGEX = Regex("""^ca-app-pub-\d{16}~\d{10}$""")
    private val UNIT_ID_REGEX = Regex("""^ca-app-pub-\d{16}/\d{10}$""")

    private val initLock = Any()

    @Volatile
    private var sdkInitialized = false

    @Volatile
    private var sdkInitializing = false

    private val pendingInitCallbacks = mutableListOf<(Boolean) -> Unit>()

    @Volatile
    private var cachedRewardedAd: RewardedAd? = null

    private val _rewardedState = MutableStateFlow<RewardedAdState>(RewardedAdState.Idle)
    val rewardedState: StateFlow<RewardedAdState> = _rewardedState.asStateFlow()

    private val _sdkReady = MutableStateFlow(false)
    val sdkReady: StateFlow<Boolean> = _sdkReady.asStateFlow()

    fun isValidAppId(id: String): Boolean = APP_ID_REGEX.matches(id.trim())

    fun isValidAdUnitId(id: String): Boolean = UNIT_ID_REGEX.matches(id.trim())

    fun resolveAppId(): String = BuildConfig.ADMOB_APP_ID.trim()

    fun resolveBannerAdUnitId(): String = BuildConfig.ADMOB_BANNER_AD_UNIT_ID.trim()

    fun resolveRewardedAdUnitId(): String = BuildConfig.ADMOB_REWARDED_AD_UNIT_ID.trim()

    fun isUsingOfficialGoogleTestIds(): Boolean {
        val appId = resolveAppId()
        val bannerId = resolveBannerAdUnitId()
        return appId.startsWith(OFFICIAL_TEST_PREFIX) || bannerId.startsWith(OFFICIAL_TEST_PREFIX)
    }

    fun resolveAdPolicy(
        settings: UserSettings,
        prefs: AdPreferencesConfig
    ): AquaAdPolicy {
        val tier = UserProfilePolicy.resolveTier(settings)
        if (tier == AgeTier.UNDER_13_BLOCKED) {
            return AquaAdPolicy(
                eligible = false,
                ageTier = tier,
                isMinorOrUnsetProtected = true,
                nonPersonalizedOnly = true,
                maxAdContentRating = RequestConfiguration.MAX_AD_CONTENT_RATING_G,
                tagForUnderAgeOfConsent = RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE,
                summaryLabel = "Blocked (<13 COPPA Gate)"
            )
        }
        if (!prefs.adsEnabled) {
            return AquaAdPolicy(
                eligible = false,
                ageTier = tier,
                isMinorOrUnsetProtected = tier != AgeTier.ADULT_18_PLUS,
                nonPersonalizedOnly = true,
                maxAdContentRating = RequestConfiguration.MAX_AD_CONTENT_RATING_T,
                tagForUnderAgeOfConsent = if (tier == AgeTier.ADULT_18_PLUS) {
                    RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE
                } else {
                    RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE
                },
                summaryLabel = "Ad-Free Mode (Disabled by User)"
            )
        }

        return when (tier) {
            AgeTier.TEEN_13_17 -> AquaAdPolicy(
                eligible = true,
                ageTier = tier,
                isMinorOrUnsetProtected = true,
                nonPersonalizedOnly = true,
                maxAdContentRating = RequestConfiguration.MAX_AD_CONTENT_RATING_T,
                tagForUnderAgeOfConsent = RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE,
                summaryLabel = "Teen Safe (T • Non-Personalized)"
            )
            AgeTier.UNSET -> AquaAdPolicy(
                eligible = true,
                ageTier = tier,
                isMinorOrUnsetProtected = true,
                nonPersonalizedOnly = true,
                maxAdContentRating = RequestConfiguration.MAX_AD_CONTENT_RATING_PG,
                tagForUnderAgeOfConsent = RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE,
                summaryLabel = "PG Safe (Unconfirmed Age • NPA)"
            )
            AgeTier.ADULT_18_PLUS -> {
                val npa = prefs.nonPersonalizedOnly
                AquaAdPolicy(
                    eligible = true,
                    ageTier = tier,
                    isMinorOrUnsetProtected = false,
                    nonPersonalizedOnly = npa,
                    maxAdContentRating = if (npa) {
                        RequestConfiguration.MAX_AD_CONTENT_RATING_T
                    } else {
                        RequestConfiguration.MAX_AD_CONTENT_RATING_MA
                    },
                    tagForUnderAgeOfConsent = RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE,
                    summaryLabel = if (npa) "Adult 18+ • Non-Personalized" else "Adult 18+ • Standard"
                )
            }
            AgeTier.UNDER_13_BLOCKED -> AquaAdPolicy(
                eligible = false,
                ageTier = tier,
                isMinorOrUnsetProtected = true,
                nonPersonalizedOnly = true,
                maxAdContentRating = RequestConfiguration.MAX_AD_CONTENT_RATING_G,
                tagForUnderAgeOfConsent = RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE,
                summaryLabel = "Blocked (<13 COPPA Gate)"
            )
        }
    }

    fun applyRequestConfiguration(policy: AquaAdPolicy) {
        runCatching {
            val current = MobileAds.getRequestConfiguration()
            if (current.maxAdContentRating == policy.maxAdContentRating &&
                current.tagForUnderAgeOfConsent == policy.tagForUnderAgeOfConsent
            ) {
                return
            }
            val updatedConfig = current
                .toBuilder()
                .setMaxAdContentRating(policy.maxAdContentRating)
                .setTagForUnderAgeOfConsent(policy.tagForUnderAgeOfConsent)
                .build()
            MobileAds.setRequestConfiguration(updatedConfig)
        }
    }

    fun initializeIfEligible(
        context: Context,
        policy: AquaAdPolicy,
        onComplete: (Boolean) -> Unit = {}
    ) {
        if (!policy.eligible || !isValidAppId(resolveAppId())) {
            onComplete(false)
            return
        }
        applyRequestConfiguration(policy)
        val shouldStartInit = synchronized(initLock) {
            if (sdkInitialized) {
                _sdkReady.value = true
                onComplete(true)
                return
            }
            pendingInitCallbacks.add(onComplete)
            if (sdkInitializing) {
                false
            } else {
                sdkInitializing = true
                true
            }
        }
        if (!shouldStartInit) return

        runCatching {
            MobileAds.initialize(context.applicationContext) {
                val callbacks = synchronized(initLock) {
                    sdkInitialized = true
                    sdkInitializing = false
                    _sdkReady.value = true
                    pendingInitCallbacks.toList().also { pendingInitCallbacks.clear() }
                }
                callbacks.forEach { it(true) }
            }
        }.onFailure {
            val callbacks = synchronized(initLock) {
                sdkInitializing = false
                pendingInitCallbacks.toList().also { pendingInitCallbacks.clear() }
            }
            callbacks.forEach { it(false) }
        }
    }

    fun buildAdRequest(policy: AquaAdPolicy): AdRequest {
        val builder = AdRequest.Builder()
        if (policy.nonPersonalizedOnly) {
            val extras = Bundle().apply { putString("npa", "1") }
            builder.addNetworkExtrasBundle(AdMobAdapter::class.java, extras)
        }
        return builder.build()
    }

    fun loadRewardedAd(
        context: Context,
        policy: AquaAdPolicy,
        adUnitId: String = resolveRewardedAdUnitId()
    ) {
        if (!policy.eligible) {
            _rewardedState.value = RewardedAdState.Failed(
                if (policy.ageTier == AgeTier.UNDER_13_BLOCKED) {
                    "Ads are disabled under COPPA (Under-13 restriction)."
                } else {
                    "Enable Ads in Ad Privacy settings before loading a rewarded ad."
                }
            )
            return
        }
        if (!isValidAdUnitId(adUnitId)) {
            _rewardedState.value = RewardedAdState.Failed("Invalid ADMOB_REWARDED_AD_UNIT_ID configuration.")
            return
        }

        _rewardedState.value = RewardedAdState.Loading
        initializeIfEligible(context, policy) { ready ->
            if (!ready) {
                _rewardedState.value = RewardedAdState.Failed("AdMob SDK unavailable in this environment.")
                return@initializeIfEligible
            }
            runCatching {
                RewardedAd.load(
                    context.applicationContext,
                    adUnitId,
                    buildAdRequest(policy),
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            cachedRewardedAd = ad
                            _rewardedState.value = RewardedAdState.Ready
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            cachedRewardedAd = null
                            _rewardedState.value = RewardedAdState.Failed(error.message.ifBlank { "Failed to load ad (code ${error.code})." })
                        }
                    }
                )
            }.onFailure { err ->
                _rewardedState.value = RewardedAdState.Failed(err.localizedMessage ?: "Rewarded ad load error.")
            }
        }
    }

    fun showRewardedAd(activity: Activity?) {
        val ad = cachedRewardedAd
        if (activity == null || ad == null) {
            _rewardedState.value = RewardedAdState.Failed("Load a rewarded ad first.")
            return
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                _rewardedState.value = RewardedAdState.Showing
            }

            override fun onAdDismissedFullScreenContent() {
                cachedRewardedAd = null
                if (_rewardedState.value is RewardedAdState.Showing) {
                    _rewardedState.value = RewardedAdState.Idle
                }
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                cachedRewardedAd = null
                _rewardedState.value = RewardedAdState.Failed(error.message.ifBlank { "Unable to display ad." })
            }
        }
        runCatching {
            ad.show(activity) { rewardItem ->
                _rewardedState.value = RewardedAdState.RewardEarned(
                    amount = rewardItem.amount,
                    type = rewardItem.type.ifBlank { "Support" }
                )
            }
        }.onFailure { err ->
            cachedRewardedAd = null
            _rewardedState.value = RewardedAdState.Failed(err.localizedMessage ?: "Failed to show rewarded ad.")
        }
    }

    fun resetRewardedStateForIdle() {
        if (_rewardedState.value !is RewardedAdState.Loading && _rewardedState.value !is RewardedAdState.Showing) {
            _rewardedState.value = if (cachedRewardedAd != null) RewardedAdState.Ready else RewardedAdState.Idle
        }
    }

    fun clearCachedAdsIfDisabled(adsEnabled: Boolean) {
        if (!adsEnabled) {
            cachedRewardedAd = null
            _rewardedState.value = RewardedAdState.Idle
        }
    }
}
