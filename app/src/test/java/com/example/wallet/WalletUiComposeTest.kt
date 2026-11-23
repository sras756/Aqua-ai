package com.example.wallet

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.browser.AquaBrowserController
import com.example.data.local.AquaCacheDatabase
import com.example.data.local.SecureConfigStore
import com.example.data.repository.AquaFirestoreRepository
import com.example.data.repository.FileImportRepository
import com.example.data.repository.GoogleDriveHistoryRepository
import com.example.device.AndroidDeviceController
import com.example.ui.AquaMainViewModel
import com.example.ui.screens.WalletScreen
import com.example.ui.theme.AquaAiTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class WalletUiComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AquaCacheDatabase
    private lateinit var viewModel: AquaMainViewModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("aqua_native_wallet_vault", Context.MODE_PRIVATE)
            .edit().clear().commit()

        val app = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("com.aistudio.aquaai.vqrzmn")
                    .setProjectId("test-project")
                    .setApiKey("test-api-key")
                    .build()
            )
        } else {
            FirebaseApp.getInstance()
        }

        db = Room.inMemoryDatabaseBuilder(context, AquaCacheDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        viewModel = AquaMainViewModel(
            appContext = context,
            currentUserId = "wallet_ui_test_user",
            firestoreRepo = AquaFirestoreRepository(FirebaseFirestore.getInstance(app)),
            secureConfigStore = SecureConfigStore(context),
            fileImportRepository = FileImportRepository(context),
            deviceController = AndroidDeviceController(context),
            browserController = AquaBrowserController(context),
            walletConnector = FlashWalletConnector(context),
            cacheDb = db,
            driveHistoryRepo = GoogleDriveHistoryRepository(context)
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 10_000L) {
        try {
            composeTestRule.waitUntil(timeoutMillis = timeoutMs) {
                composeTestRule.onAllNodesWithTag(tag, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (t: Throwable) {
            val coord = viewModel.walletCoordinator
            val msg = buildString {
                appendLine("Timed out waiting for tag '$tag'.")
                appendLine("initialized=${coord.initialized.value}, initError=${coord.initError.value}")
                appendLine("wallets=${coord.wallets.value.size}, accounts=${coord.accounts.value.size}")
                appendLine("isLocked=${coord.isLocked.value}, busy=${coord.busy.value}")
                appendLine("banner=${viewModel.bannerMessage.value}")
            }
            throw AssertionError(msg, t)
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `wallet screen initializes to onboarding and switches all 4 onboarding modes cleanly`() {
        composeTestRule.setContent {
            AquaAiTheme(darkThemeMode = "aqua_abyss") {
                WalletScreen(viewModel = viewModel)
            }
        }

        waitForTag("wallet_create_submit_button")
        composeTestRule.onNodeWithText("AQUA CRYPTO WALLET").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_mode_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_create_submit_button").performScrollTo().assertIsDisplayed()

        // Switch through Import Phrase, Watch Only, and Restore Encrypted Backup tabs
        composeTestRule.onNodeWithTag("onboarding_mode_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_import_mnemonic_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_import_mnemonic_button").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("onboarding_mode_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_import_watch_button").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("onboarding_mode_3").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_restore_json_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_restore_backup_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `wallet import transitions to dashboard renders all 8 subtabs and supports pin lock gate`() {
        val knownPhrase = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

        composeTestRule.setContent {
            AquaAiTheme(darkThemeMode = "aqua_abyss") {
                WalletScreen(viewModel = viewModel)
            }
        }

        waitForTag("onboarding_mode_1")
        composeTestRule.onNodeWithTag("onboarding_mode_1").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wallet_import_mnemonic_input").performScrollTo().performTextInput(knownPhrase)
        composeTestRule.onNodeWithTag("wallet_import_mnemonic_button").performScrollTo().performClick()

        // Wait for async PBKDF2 seed derivation + reloadAll on Dispatchers.IO
        waitForTag("wallet_total_portfolio_value", timeoutMs = 15_000L)
        composeTestRule.onNodeWithTag("wallet_total_portfolio_value").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_action_send").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_action_receive").assertIsDisplayed()

        // Tab 1: Send
        composeTestRule.onNodeWithTag("wallet_subtab_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("send_recipient_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("send_amount_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("send_prepare_preview_button").performScrollTo().assertIsDisplayed()

        // Tab 2: Receive (verifies deterministic EVM address + QR canvas without exception)
        composeTestRule.onNodeWithTag("wallet_subtab_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("receive_selected_address")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("0x9858EfFD232B4033E47d90003D41EC34EcaEda94")
        composeTestRule.onNodeWithTag("receive_copy_button").performScrollTo().assertIsDisplayed()

        // Tab 3: Activity
        composeTestRule.onNodeWithTag("wallet_subtab_3").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tx_sync_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_filter_ALL").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_filter_FAILED").assertIsDisplayed()

        // Tab 4: Networks
        composeTestRule.onNodeWithTag("wallet_subtab_4").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("networks_testnet_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("networks_add_custom_button").assertIsDisplayed()

        // Tab 5: Tools
        composeTestRule.onNodeWithTag("wallet_subtab_5").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_tools_lazy_column")
            .performScrollToNode(hasTestTag("tools_sign_message_input"))
        composeTestRule.onNodeWithTag("tools_sign_message_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_tools_lazy_column")
            .performScrollToNode(hasTestTag("addressbook_save_button"))
        composeTestRule.onNodeWithTag("addressbook_save_button").assertIsDisplayed()

        // Tab 6: Aqua AI
        composeTestRule.onNodeWithTag("wallet_subtab_6").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_ai_read_access_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_ai_prompt_input").performScrollTo().assertIsDisplayed()

        // Tab 7: Security -> Reveal mnemonic & set PIN -> Lock & Unlock
        composeTestRule.onNodeWithTag("wallet_subtab_7").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_lazy_column")
            .performScrollToNode(hasTestTag("backup_reveal_mnemonic_button"))
        composeTestRule.onNodeWithTag("backup_reveal_mnemonic_button").performClick()
        waitForTag("backup_mnemonic_text")
        composeTestRule.onNodeWithTag("wallet_security_lazy_column")
            .performScrollToNode(hasTestTag("backup_mnemonic_text"))
        composeTestRule.onNodeWithTag("backup_mnemonic_text")
            .assertTextContains("abandon", substring = true)

        composeTestRule.onNodeWithTag("wallet_security_lazy_column")
            .performScrollToNode(hasTestTag("security_set_pin_input"))
        composeTestRule.onNodeWithTag("security_set_pin_input").performTextInput("1234")
        composeTestRule.onNodeWithTag("security_set_pin_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            composeTestRule.onAllNodesWithTag("security_set_pin_input").fetchSemanticsNodes().isEmpty() &&
                viewModel.walletCoordinator.securitySettings.value.hasPin
        }

        composeTestRule.onNodeWithTag("wallet_security_lazy_column")
            .performScrollToNode(hasTestTag("security_lock_now_button"))
        composeTestRule.onNodeWithTag("security_lock_now_button").performClick()
        waitForTag("wallet_unlock_pin_input")

        // Wrong PIN keeps lock gate active and surfaces feedback
        composeTestRule.onNodeWithTag("wallet_unlock_pin_input").performScrollTo().performTextInput("9999")
        composeTestRule.onNodeWithTag("wallet_unlock_pin_button").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            composeTestRule.onAllNodesWithTag("wallet_unlock_pin_input").fetchSemanticsNodes().isNotEmpty() &&
                runCatching { composeTestRule.onNodeWithText("Incorrect PIN.").assertExists(); true }.getOrDefault(false)
        }

        // Valid PIN unlocks wallet cleanly back to sub-tabs/dashboard
        composeTestRule.onNodeWithTag("wallet_unlock_pin_input").performScrollTo().performTextReplacement("1234")
        composeTestRule.onNodeWithTag("wallet_unlock_pin_button").performScrollTo().performClick()
        waitForTag("wallet_subtab_0", timeoutMs = 10_000L)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1024dp-h900dp")
    fun `wallet renders two pane tablet layout cleanly in light theme`() {
        composeTestRule.setContent {
            AquaAiTheme(darkThemeMode = "aqua_light") {
                WalletScreen(viewModel = viewModel)
            }
        }

        waitForTag("wallet_create_submit_button")
        composeTestRule.onNodeWithTag("wallet_create_submit_button").performScrollTo().performClick()

        waitForTag("wallet_total_portfolio_value", timeoutMs = 15_000L)
        composeTestRule.onNodeWithTag("wallet_total_portfolio_value").assertIsDisplayed()
        composeTestRule.onNodeWithText("MY MULTI-CHAIN ASSETS (0)").assertIsDisplayed()
    }
}
