package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.browser.AquaLegalPortalAuthBridge
import com.example.data.local.AquaLocalAccountStore
import com.example.data.model.ChatMessage
import com.example.data.model.UserSettings
import com.example.ui.auth.AquaOwnAuthManager
import com.example.ui.auth.AquaRecoveryResult
import com.example.ui.auth.AquaRegisterResult
import com.example.ui.auth.AquaSignInResult
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.AquaAiTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AquaOwnAuthTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var authManager: AquaOwnAuthManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        authManager = AquaOwnAuthManager(context)
        authManager.clearAllForTesting()
    }

    @After
    fun tearDown() {
        authManager.clearAllForTesting()
    }

    @Test
    fun `fresh auth registry has zero demo accounts`() {
        assertTrue(authManager.listAccounts().isEmpty())
        assertNull(authManager.getActiveAccount())
        assertEquals("{}", AquaLegalPortalAuthBridge.currentFirebaseUserJson())
    }

    @Test
    fun `register validates inputs rejects duplicates and enforces PBKDF2 sign-in with cooldown`() {
        val weakRes = authManager.registerAccount("user@aqua.dev", "Alex", "short", nowMs = 1_000L)
        assertTrue(weakRes is AquaRegisterResult.Error)

        val badIdRes = authManager.registerAccount("not-an-email", "Alex", "StrongPass1!", nowMs = 1_000L)
        assertTrue(badIdRes is AquaRegisterResult.Error)

        val regRes = authManager.registerAccount(
            rawIdentifier = "Alex@Aqua.dev",
            rawDisplayName = "Alex Mercer",
            password = "OceanPass42!",
            activateImmediately = false,
            nowMs = 2_000L
        )
        assertTrue(regRes is AquaRegisterResult.Success)
        val success = regRes as AquaRegisterResult.Success
        assertEquals("alex@aqua.dev", success.account.identifier)
        assertTrue(success.account.uid.startsWith("aqua_"))
        assertTrue(Regex("^AQUA-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$").matches(success.oneTimeRecoveryKey))

        // Duplicate account rejection
        val dupRes = authManager.registerAccount("alex@aqua.dev", "Other", "OceanPass42!", nowMs = 3_000L)
        assertTrue(dupRes is AquaRegisterResult.Error)

        // 5 failed attempts trigger 30s lockout
        for (i in 1..4) {
            val fail = authManager.signInWithPassword("alex@aqua.dev", "WrongPass9!", nowMs = 4_000L + i)
            assertEquals(AquaSignInResult.InvalidCredentials(5 - i), fail)
        }
        val lockedOut = authManager.signInWithPassword("alex@aqua.dev", "WrongPass9!", nowMs = 5_000L)
        assertTrue(lockedOut is AquaSignInResult.LockedOut)

        // Blocked even with right password during 30s cooldown
        val duringCooldown = authManager.signInWithPassword("alex@aqua.dev", "OceanPass42!", nowMs = 15_000L)
        assertTrue(duringCooldown is AquaSignInResult.LockedOut)

        // Succeeds after 30s cooldown expires
        val signedIn = authManager.signInWithPassword("alex@aqua.dev", "OceanPass42!", nowMs = 36_000L)
        assertTrue(signedIn is AquaSignInResult.Success)
        assertEquals(success.account.uid, authManager.getActiveAccount()?.uid)

        // Recovery key reset rotates password & recovery key
        val resetRes = authManager.resetPasswordWithRecoveryKey(
            rawIdentifier = "alex@aqua.dev",
            rawRecoveryKey = success.oneTimeRecoveryKey,
            newPassword = "NewAbyss99!",
            activateImmediately = true,
            nowMs = 40_000L
        )
        assertTrue(resetRes is AquaRecoveryResult.Success)
        val newKey = (resetRes as AquaRecoveryResult.Success).newRecoveryKey
        assertNotEquals(success.oneTimeRecoveryKey, newKey)

        // Old password fails, new password succeeds
        assertTrue(authManager.signInWithPassword("alex@aqua.dev", "OceanPass42!", nowMs = 41_000L) is AquaSignInResult.InvalidCredentials)
        assertTrue(authManager.signInWithPassword("alex@aqua.dev", "NewAbyss99!", nowMs = 42_000L) is AquaSignInResult.Success)

        // Change password while signed in
        assertTrue(authManager.changePassword(success.account.uid, "NewAbyss99!", "DeepBlue88!").isSuccess)
        authManager.signOut()
        assertNull(authManager.getActiveAccount())
        assertTrue(authManager.signInWithPassword("alex@aqua.dev", "DeepBlue88!", nowMs = 45_000L) is AquaSignInResult.Success)
    }

    @Test
    fun `local account store persists settings and conversations for own auth user`() = runBlocking {
        val reg = authManager.registerAccount("@aqua_pilot", "Pilot", "PilotPass77!", activateImmediately = true) as AquaRegisterResult.Success
        val uid = reg.account.uid
        val store = AquaLocalAccountStore(context)

        store.saveSettings(uid, UserSettings(userId = uid, ageYears = 24, darkThemeMode = "aqua_midnight", ageGateConfirmed = true)).getOrThrow()
        val loadedSettings = store.observeSettings(uid).first()
        assertEquals(24, loadedSettings.ageYears)
        assertEquals("aqua_midnight", loadedSettings.darkThemeMode)

        val convId = store.createConversation(uid, "Local Session", UserSettings.MODEL_FLASH_38).getOrThrow()
        store.addMessage(uid, ChatMessage(conversationId = convId, role = "user", content = "Hello Aqua")).getOrThrow()
        val convs = store.observeConversations(uid).first()
        val msgs = store.observeMessages(convId).first()
        assertEquals(1, convs.size)
        assertEquals(1, msgs.size)
        assertEquals("Hello Aqua", msgs.first().content)
    }

    @Test
    fun `auth screen register flow reveals recovery key and activates own auth session`() {
        var authSucceeded = false
        composeTestRule.setContent {
            AquaAiTheme {
                AuthScreen(onAuthSuccess = { authSucceeded = true })
            }
        }

        composeTestRule.onNodeWithTag("auth_tab_register").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("aqua_register_name_input").performScrollTo().performTextInput("Jordan Lee")
        composeTestRule.onNodeWithTag("aqua_register_identifier_input").performScrollTo().performTextInput("@jordan_aqua")
        composeTestRule.onNodeWithTag("aqua_register_password_input").performScrollTo().performTextInput("AquaPass2026!")
        composeTestRule.onNodeWithTag("aqua_register_confirm_input").performScrollTo().performTextInput("AquaPass2026!")
        composeTestRule.onNodeWithTag("aqua_own_register_button").performScrollTo().performClick()

        composeTestRule.onNodeWithTag("aqua_recovery_key_value").assertIsDisplayed()
        composeTestRule.onNodeWithTag("aqua_recovery_dialog_continue_button").performClick()

        assertTrue(authSucceeded)
        val active = AquaOwnAuthManager.activeAccountFlow.value
        assertNotNull(active)
        assertEquals("@jordan_aqua", active?.identifier)
        val bridgeJson = AquaLegalPortalAuthBridge.currentFirebaseUserJson()
        assertTrue(bridgeJson.contains("aqua_own"))
        assertTrue(bridgeJson.contains("Jordan Lee"))
    }
}
