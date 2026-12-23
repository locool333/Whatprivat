package com.example

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.PreferencesStore
import com.example.ui.PrivChatViewModel
import com.example.util.AppIconStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityLaunchTest {

    @Before
    fun resetState() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        runBlocking { PreferencesStore(ctx).clearAll() }
        AppDatabase.closeAndEraseInstance(ctx)
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `launcher intent resolves to enabled emerald alias and main activity exists`() {
        val activity = composeRule.activity
        val pm = activity.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(activity.packageName)
        assertNotNull("Expected a valid MAIN/LAUNCHER intent for ${activity.packageName}", launchIntent)
        val resolved = launchIntent!!.resolveActivity(pm)
        assertNotNull("Expected resolved launcher component", resolved)
        assertEquals("com.example.MainActivityEmerald", resolved.className)

        val directIntent = Intent(activity, MainActivity::class.java)
        val directActivities = pm.queryIntentActivities(directIntent, 0)
        assertTrue("MainActivity must be declared in manifest", directActivities.isNotEmpty())

        AppIconStyle.entries.forEach { style ->
            val cn = ComponentName(activity.packageName, style.aliasClassName)
            val info = pm.getActivityInfo(cn, PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals("com.example.MainActivity", info.targetActivity)
        }
    }

    @Test
    fun `main activity starts without crash and renders onboarding screen`() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("onboarding_submit_button")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("onboarding_lock_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_submit_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `onboarding sign up and app lock login complete without crash`() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("onboarding_name_input")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("onboarding_name_input").performScrollTo().performTextInput("Anna")
        composeRule.onNodeWithTag("onboarding_lock_input").performScrollTo().performTextInput("482910")
        composeRule.onNodeWithTag("onboarding_lock_confirm_input").performScrollTo().performTextInput("482910")
        composeRule.onNodeWithTag("onboarding_submit_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag("topbar_qr_button")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("topbar_qr_button").assertIsDisplayed()

        // Navigate to My QR screen and verify QR code screen renders without main-thread crash
        composeRule.onNodeWithTag("topbar_qr_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Anna").assertIsDisplayed()

        // Trigger lifecycle stop / app lock and test wrong PIN + correct PIN unlock
        composeRule.runOnUiThread {
            val vm = ViewModelProvider(composeRule.activity)[PrivChatViewModel::class.java]
            vm.lockAppNow()
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("app_lock_secret_input")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("app_lock_secret_input").performTextInput("111111")
        composeRule.onNodeWithTag("app_lock_unlock_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("app_lock_secret_input")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("app_lock_secret_input").performTextInput("482910")
        composeRule.onNodeWithTag("app_lock_unlock_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithTag("fab_new_chat")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("fab_new_chat").assertIsDisplayed()
    }
}
