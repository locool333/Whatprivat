package com.example

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.example.util.AppIconStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityLaunchTest {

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
}
