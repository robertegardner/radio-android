package io.rg2.radio.wear

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.wear.ui.WearAccountScreen
import io.rg2.radio.wear.ui.theme.RadioWearTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = WearApp::class)
class WearAccountScreenTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun signedOutShowsSignInAndBackTriggersOnDone() {
        var done = false
        rule.setContent {
            RadioWearTheme {
                WearAccountScreen(onDone = { done = true })
            }
        }
        rule.onNodeWithText("Sign in").assertIsDisplayed()
        rule.onNodeWithText("Back").performClick()
        assertTrue(done)
    }
}
