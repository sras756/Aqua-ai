package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.browser.AquaLegalPortalAuthBridge
import com.example.ui.auth.AquaAccountLockManager
import com.example.ui.auth.AquaAuthUiState
import com.example.ui.auth.PasscodeVerifyResult
import com.example.ui.auth.inspectAuthReadiness
import com.example.ui.screens.AquaLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.AquaAiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AquaAuthSystemTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `deriveAquaId is deterministic and formatted as AQUA-XXXX-YYYY`() {
        val idA1 = AquaAccountLockManager.deriveAquaId("user_uid_12345")
        val idA2 = AquaAccountLockManager.deriveAquaId("user_uid_12345")
        val idB = AquaAccountLockManager.deriveAquaId("user_uid_67890")
        assertEquals(idA1, idA2)
        assertNotEquals(idA1, idB)
        assertTrue(Regex("^AQUA-[0-9A-F]{4}-[0-9A-F]{4}$").matches(idA1))
        assertEquals("AQUA-UNVERIFIED", AquaAccountLockManager.deriveAquaId("   "))
    }

    @Test
    fun `passcode lock verifies PBKDF2 hash enforces 5-attempt cooldown and clears cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AquaAccountLockManager(context)
        val uid = "test-uid-auth-lock"
        manager.disablePasscode(uid)
        manager.clearRuntimeSession(uid)

        assertFalse(manager.setPasscode(uid, "123"))
        assertFalse(manager.setPasscode(uid, "12ab56"))
        assertTrue(manager.setPasscode(uid, "482910"))
        assertTrue(manager.isAppLockEnabled(uid))
        assertFalse(manager.isSessionCurrentlyLocked(uid))

        manager.lockSession(uid)
        assertTrue(manager.isSessionCurrentlyLocked(uid))

        // 4 failed attempts decrement remaining count; 5th triggers 30s cooldown
        val r1 = manager.verifyPasscode(uid, "000000", nowMs = 1_000L)
        assertEquals(PasscodeVerifyResult.Invalid(4), r1)
        assertEquals(PasscodeVerifyResult.Invalid(3), manager.verifyPasscode(uid, "000000", nowMs = 2_000L))
        assertEquals(PasscodeVerifyResult.Invalid(2), manager.verifyPasscode(uid, "000000", nowMs = 3_000L))
        assertEquals(PasscodeVerifyResult.Invalid(1), manager.verifyPasscode(uid, "000000", nowMs = 4_000L))
        val lockedOut = manager.verifyPasscode(uid, "000000", nowMs = 5_000L)
        assertTrue(lockedOut is PasscodeVerifyResult.LockedOut)

        // Even right PIN is blocked during cooldown window
        val stillLocked = manager.verifyPasscode(uid, "482910", nowMs = 15_000L)
        assertTrue(stillLocked is PasscodeVerifyResult.LockedOut)

        // After 30s cooldown expires, right PIN unlocks session
        val unlocked = manager.verifyPasscode(uid, "482910", nowMs = 36_000L)
        assertEquals(PasscodeVerifyResult.Success, unlocked)
        assertFalse(manager.isSessionCurrentlyLocked(uid))

        // Real auth audit log recorded events without fake data
        val audit = manager.getAuthAuditLog(uid)
        assertTrue(audit.any { it.action == "Aqua Passcode Configured" })
        assertTrue(audit.any { it.action == "Passcode Cooldown Triggered" })
        assertTrue(audit.any { it.action == "Aqua Session Unlocked" })

        manager.disablePasscode(uid)
        assertFalse(manager.isAppLockEnabled(uid))
    }

    @Test
    fun `aqua lock screen unlocks via valid 6-digit PIN in Compose UI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AquaAccountLockManager(context)
        val uid = "ui-lock-uid"
        manager.disablePasscode(uid)
        assertTrue(manager.setPasscode(uid, "654321"))
        manager.lockSession(uid)
        assertTrue(manager.isSessionCurrentlyLocked(uid))

        val initialState: AquaAuthUiState = manager.snapshotState(uid)
        composeTestRule.setContent {
            AquaAiTheme {
                AquaLockScreen(
                    uid = uid,
                    userEmail = "user@aqua.ai",
                    authState = initialState
                )
            }
        }

        composeTestRule.onNodeWithTag("aqua_lock_unlock_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("aqua_lock_pin_input").performScrollTo().performTextInput("111111")
        composeTestRule.onNodeWithTag("aqua_lock_unlock_button").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.onNodeWithText("Incorrect Aqua Passcode (4 attempt(s) remaining)").performScrollTo().assertIsDisplayed()
        assertTrue(manager.isSessionCurrentlyLocked(uid))

        composeTestRule.onNodeWithTag("aqua_lock_pin_input").performScrollTo().performTextInput("654321")
        composeTestRule.onNodeWithTag("aqua_lock_unlock_button").performScrollTo().performClick()
        assertFalse(manager.isSessionCurrentlyLocked(uid))
        manager.disablePasscode(uid)
    }

    @Test
    fun `auth screen renders Aqua Identity header Google Sign-In and Portal buttons`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val readiness = inspectAuthReadiness(context)
        assertTrue(readiness.statusSummary.isNotBlank())

        composeTestRule.setContent {
            AquaAiTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }

        composeTestRule.onNodeWithText("AQUA AI IDENTITY SYSTEM").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_open_portal_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `portal sync script includes trusted origin checks and user json safely`() {
        val trustedScript = AquaLegalPortalAuthBridge.buildPortalSyncScript("https://sras756.github.io/Aqua-ai/privacy.html")
        assertTrue(trustedScript != null && trustedScript.contains("__aquaPortalNativeSignInSuccess"))
        assertEquals("{}", AquaLegalPortalAuthBridge.currentFirebaseUserJson())
    }
}
