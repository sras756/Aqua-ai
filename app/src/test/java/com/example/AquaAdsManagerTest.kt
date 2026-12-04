package com.example

import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ads.AquaAdsManager
import com.example.data.local.AdPreferencesConfig
import com.example.data.local.AquaLocalPreferences
import com.example.data.model.UserSettings
import com.example.domain.AgeTier
import com.example.security.ComplianceState
import com.example.security.PlayComplianceInspector
import com.example.ui.screens.settings.AdsMonetizationAndPrivacyCard
import com.example.ui.theme.AquaAiTheme
import com.google.android.gms.ads.RequestConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AquaAdsManagerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `resolveAdPolicy blocks all ads for under 13 COPPA tier`() {
        val settings = UserSettings(ageYears = 11, ageGroup = AgeTier.UNDER_13_BLOCKED.id, ageGateConfirmed = true)
        val policy = AquaAdsManager.resolveAdPolicy(settings, AdPreferencesConfig(adsEnabled = true, nonPersonalizedOnly = false))
        assertFalse(policy.eligible)
        assertEquals(AgeTier.UNDER_13_BLOCKED, policy.ageTier)
        assertTrue(policy.nonPersonalizedOnly)
        assertEquals(RequestConfiguration.MAX_AD_CONTENT_RATING_G, policy.maxAdContentRating)
        assertEquals(RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE, policy.tagForUnderAgeOfConsent)
    }

    @Test
    fun `resolveAdPolicy enforces Teen safe T rating and NPA for 13 to 17 even if user toggled NPA off`() {
        val settings = UserSettings(ageYears = 15, ageGroup = AgeTier.TEEN_13_17.id, ageGateConfirmed = true)
        val policy = AquaAdsManager.resolveAdPolicy(settings, AdPreferencesConfig(adsEnabled = true, nonPersonalizedOnly = false))
        assertTrue(policy.eligible)
        assertTrue(policy.isMinorOrUnsetProtected)
        assertTrue(policy.nonPersonalizedOnly)
        assertEquals(RequestConfiguration.MAX_AD_CONTENT_RATING_T, policy.maxAdContentRating)
        assertEquals(RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_TRUE, policy.tagForUnderAgeOfConsent)
    }

    @Test
    fun `resolveAdPolicy honors adult user opt out and NPA preferences`() {
        val adult = UserSettings(ageYears = 25, ageGroup = AgeTier.ADULT_18_PLUS.id, ageGateConfirmed = true)

        val standard = AquaAdsManager.resolveAdPolicy(adult, AdPreferencesConfig(adsEnabled = true, nonPersonalizedOnly = false))
        assertTrue(standard.eligible)
        assertFalse(standard.isMinorOrUnsetProtected)
        assertFalse(standard.nonPersonalizedOnly)
        assertEquals(RequestConfiguration.MAX_AD_CONTENT_RATING_MA, standard.maxAdContentRating)

        val npaOnly = AquaAdsManager.resolveAdPolicy(adult, AdPreferencesConfig(adsEnabled = true, nonPersonalizedOnly = true))
        assertTrue(npaOnly.eligible)
        assertTrue(npaOnly.nonPersonalizedOnly)
        assertEquals(RequestConfiguration.MAX_AD_CONTENT_RATING_T, npaOnly.maxAdContentRating)

        val disabled = AquaAdsManager.resolveAdPolicy(adult, AdPreferencesConfig(adsEnabled = false, nonPersonalizedOnly = false))
        assertFalse(disabled.eligible)
    }

    @Test
    fun `admob secrets from BuildConfig validate cleanly`() {
        assertTrue(AquaAdsManager.isValidAppId(AquaAdsManager.resolveAppId()))
        assertTrue(AquaAdsManager.isValidAdUnitId(AquaAdsManager.resolveBannerAdUnitId()))
        assertTrue(AquaAdsManager.isValidAdUnitId(AquaAdsManager.resolveRewardedAdUnitId()))
    }

    @Test
    fun `local preferences persist AdPreferencesConfig per user`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AquaLocalPreferences(context, "ads_pref_user")
        prefs.setAdPreferences(AdPreferencesConfig(adsEnabled = false, nonPersonalizedOnly = true))

        val reloaded = AquaLocalPreferences(context, "ads_pref_user")
        assertFalse(reloaded.adPreferences.value.adsEnabled)
        assertTrue(reloaded.adPreferences.value.nonPersonalizedOnly)
    }

    @Test
    fun `PlayComplianceInspector keeps AD_ID compliant without restricted storage flags`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = UserSettings(ageYears = 24, ageGroup = AgeTier.ADULT_18_PLUS.id, ageGateConfirmed = true)
        val report = PlayComplianceInspector.evaluate(context, settings)
        val permsCheck = report.checks.first { it.id == PlayComplianceInspector.CHECK_PERMISSIONS_MINIMIZATION }
        assertEquals(ComplianceState.COMPLIANT, permsCheck.status)
    }

    @Test
    fun `Settings Ads card locks switches under 13 and enables controls for adult`() {
        val under13 = UserSettings(ageYears = 10, ageGroup = AgeTier.UNDER_13_BLOCKED.id, ageGateConfirmed = true)
        val adult = UserSettings(ageYears = 28, ageGroup = AgeTier.ADULT_18_PLUS.id, ageGateConfirmed = true)

        var currentSettings by mutableStateOf(under13)
        var currentPrefs by mutableStateOf(AdPreferencesConfig(adsEnabled = true, nonPersonalizedOnly = false))

        composeTestRule.setContent {
            AquaAiTheme(darkThemeMode = "aqua_abyss") {
                val scroll = rememberScrollState()
                Column(modifier = Modifier.verticalScroll(scroll)) {
                    AdsMonetizationAndPrivacyCard(
                        settings = currentSettings,
                        adPreferences = currentPrefs,
                        onUpdateAdPreferences = { currentPrefs = it }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("settings_ads_status_pill").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_ads_enabled_switch").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_ads_npa_switch").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_load_rewarded_ad_button").performScrollTo().assertIsNotEnabled()

        composeTestRule.runOnIdle {
            currentSettings = adult
        }

        composeTestRule.onNodeWithTag("settings_ads_enabled_switch").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("settings_ads_npa_switch").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("settings_load_rewarded_ad_button").performScrollTo().assertIsEnabled()

        composeTestRule.onNodeWithTag("settings_ads_npa_switch").performClick()
        assertTrue(currentPrefs.nonPersonalizedOnly)

        composeTestRule.onNodeWithTag("settings_ads_enabled_switch").performScrollTo().performClick()
        assertFalse(currentPrefs.adsEnabled)
        composeTestRule.onNodeWithTag("settings_ad_free_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_ads_npa_switch").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_load_rewarded_ad_button").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `resolveAdPolicy reflects Ad-Free Mode and clears cached ads when disabled`() {
        val adult = UserSettings(ageYears = 25, ageGroup = AgeTier.ADULT_18_PLUS.id, ageGateConfirmed = true)
        val adFreePolicy = AquaAdsManager.resolveAdPolicy(
            adult,
            AdPreferencesConfig(adsEnabled = false, nonPersonalizedOnly = false)
        )
        assertFalse(adFreePolicy.eligible)
        assertTrue(adFreePolicy.summaryLabel.contains("Ad-Free"))

        AquaAdsManager.clearCachedAdsIfDisabled(false)
        assertEquals(com.example.ads.RewardedAdState.Idle, AquaAdsManager.rewardedState.value)
    }
}
