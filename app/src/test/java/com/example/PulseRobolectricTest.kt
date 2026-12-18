package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches Pulse`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Pulse", context.getString(R.string.app_name))
    }

    @Test
    fun `first launch privacy statement leads to dashboard and all five screens`() {
        composeRule.waitForIdle()

        // Privacy statement shown on first launch
        composeRule.onNodeWithTag("accept_privacy_button").assertIsDisplayed()
        composeRule.onNodeWithTag("accept_privacy_button").performClick()
        composeRule.waitForIdle()

        // Dashboard shows all 3 live metric cards
        composeRule.onNodeWithTag("dashboard_ram_card").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_storage_card").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_data_card").assertIsDisplayed()

        // Navigate through Storage, Memory, Data, Report
        composeRule.onNodeWithTag("nav_storage").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("storage_scan_button").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_ram").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Live System Memory").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_data").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Billing Cycle Forecast").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_report").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_png_button").assertIsDisplayed()
        composeRule.onNodeWithTag("export_pdf_button").assertIsDisplayed()
    }
}
