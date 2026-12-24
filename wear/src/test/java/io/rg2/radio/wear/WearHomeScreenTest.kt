package io.rg2.radio.wear

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.R2State
import io.rg2.radio.data.WxAlert
import io.rg2.radio.data.WxAlertState
import io.rg2.radio.wear.ui.WearHomeContent
import io.rg2.radio.wear.ui.WearSection
import io.rg2.radio.wear.ui.WearUiState
import io.rg2.radio.wear.ui.theme.RadioWearTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class WearHomeScreenTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun showsWxAlertBannerDuckChipAndTriggersCallbacks() {
        var duckClicked = false
        var selectedSection: WearSection? = null

        rule.setContent {
            RadioWearTheme {
                WearHomeContent(
                    ui = WearUiState(section = WearSection.RADIO, serverDuckEnabled = false),
                    nowPlaying = null,
                    r2State = null,
                    wxAlert = WxAlertState(active = WxAlert(event = "Severe T-Storm")),
                    isPlaying = false,
                    connecting = false,
                    controlsEnabled = true,
                    bannerMessage = "",
                    onPlayPause = {},
                    onSelectSection = { selectedSection = it },
                    onToggleDuck = { duckClicked = true },
                    onPlayFavorite = {},
                    onLoadStations = {},
                    onToggleFmMode = {},
                    onPlayMultiStation = { _, _ -> },
                    onPlayEmsAll = {},
                    onPlayEmsFiltered = {},
                    onToggleTalkgroup = {},
                    onPlayArchiveClip = {},
                    onTuneAtc = {},
                    onPlayWeather = {},
                    onOpenAccount = {},
                )
            }
        }

        rule.onNodeWithText("WX: Severe T-Storm").assertIsDisplayed()
        rule.onNodeWithText("DUCK").performClick()
        assertTrue(duckClicked)
        rule.onNodeWithText("P25").performClick()
        assertEquals(WearSection.SCANNER, selectedSection)
    }

    @Test
    fun scannerSectionShowsEmsFilteredAndRecentCalls() {
        rule.setContent {
            RadioWearTheme {
                WearHomeContent(
                    ui = WearUiState(
                        section = WearSection.SCANNER,
                        recentCalls = listOf(
                            P25ArchiveCall(id = 12L, label = "Cape Fire", transcript = "Engine 2 clear", duration = 4.0),
                        ),
                    ),
                    nowPlaying = null,
                    r2State = R2State(mode = "p25", latched = true),
                    wxAlert = null,
                    isPlaying = true,
                    connecting = false,
                    controlsEnabled = true,
                    bannerMessage = "",
                    onPlayPause = {},
                    onSelectSection = {},
                    onToggleDuck = {},
                    onPlayFavorite = {},
                    onLoadStations = {},
                    onToggleFmMode = {},
                    onPlayMultiStation = { _, _ -> },
                    onPlayEmsAll = {},
                    onPlayEmsFiltered = {},
                    onToggleTalkgroup = {},
                    onPlayArchiveClip = {},
                    onTuneAtc = {},
                    onPlayWeather = {},
                    onOpenAccount = {},
                )
            }
        }

        rule.onNodeWithText("R2 · P25 · LATCH").assertIsDisplayed()
        rule.onNodeWithText("EMS Filtered").assertIsDisplayed()
    }
}
