package ir.raha.netmonitor

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on emulator. Verifies that navigation is usable even without Usage Access. */
@RunWith(AndroidJUnit4::class)
class NavigationSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun allSectionsOpenWithoutBlockingOnUsagePermission() {
        compose.onNodeWithTag("screen_overview").assertExists()
        compose.waitForIdle()
        compose.onAllNodesWithText("خواندن تاریخچه ناموفق",substring=true).assertCountEquals(0)
        compose.onNodeWithTag("tab_apps").performClick()
        compose.onNodeWithTag("screen_apps").assertExists()
        compose.onNodeWithTag("tab_alerts").performClick()
        compose.onNodeWithTag("screen_alerts").assertExists()
        compose.onNodeWithTag("tab_history").performClick()
        compose.onNodeWithTag("screen_history").assertExists()
        compose.onNodeWithTag("tab_settings").performClick()
        compose.onNodeWithTag("screen_settings").assertExists()
        compose.onNodeWithTag("tab_overview").performClick()
        compose.onNodeWithTag("screen_overview").assertExists()
        compose.waitForIdle()
        compose.onAllNodesWithText("خواندن تاریخچه ناموفق",substring=true).assertCountEquals(0)
    }
}
