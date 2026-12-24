package io.rg2.radio

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.ui.VizStyle
import io.rg2.radio.ui.VisualizerPane
import io.rg2.radio.ui.theme.RadioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class VisualizersTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun visualizerPaneRendersSyntheticAndCyclesStyleChips() {
        var selected: VizStyle? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            RadioTheme {
                VisualizerPane(
                    style = VizStyle.SYNTHETIC,
                    onStyleChange = { selected = it },
                    isPlaying = true,
                    audioSessionId = 0,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(120L)
        rule.onNodeWithText("SYNTH").assertIsDisplayed()
        rule.onNodeWithText("BARS").performClick()
        assertEquals(VizStyle.BARS, selected)
    }

    @Test
    fun visualizerPaneFallsBackSafelyWhenMicPermissionMissing() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            RadioTheme {
                VisualizerPane(
                    style = VizStyle.PEAKS,
                    onStyleChange = {},
                    isPlaying = false,
                    audioSessionId = 0,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("PEAKS").assertIsDisplayed()
        rule.onNodeWithText("SCOPE").assertIsDisplayed()
        rule.onNodeWithText("MIRROR").assertIsDisplayed()
    }
}
