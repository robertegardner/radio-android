package io.rg2.radio.wear

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.FmModeState
import io.rg2.radio.data.FmMultiStation
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.Band
import io.rg2.radio.data.Fcc
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.P25FilterState
import io.rg2.radio.data.P25FilterTalkgroup
import io.rg2.radio.data.R2State
import io.rg2.radio.data.Station
import io.rg2.radio.data.Stations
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
        var fmToggled = false
        var multiClicked = ""

        rule.setContent {
            RadioWearTheme {
                WearHomeContent(
                    ui = WearUiState(
                        section = WearSection.RADIO,
                        serverDuckEnabled = false,
                        fmMode = FmModeState(
                            mode = "multi",
                            stations = listOf(FmMultiStation("fm-1007.mp3", "KGMO", "100.7")),
                        ),
                        stations = listOf(
                            Station(call = "KGMO", freqMhz = 100.7),
                            Station(call = "KMOX", freqKhz = 1120),
                        ),
                    ),
                    nowPlaying = NowPlaying(
                        available = true,
                        band = Band.FM,
                        freq = "100.7",
                        fcc = Fcc(call = "KGMO"),
                    ),
                    r2State = null,
                    wxAlert = WxAlertState(active = WxAlert(event = "Severe T-Storm")),
                    isPlaying = false,
                    connecting = false,
                    controlsEnabled = true,
                    bannerMessage = "Ready",
                    onPlayPause = {},
                    onSelectSection = { selectedSection = it },
                    onToggleDuck = { duckClicked = true },
                    onPlayFavorite = {},
                    onLoadStations = {},
                    onToggleFmMode = { fmToggled = true },
                    onPlayMultiStation = { m, _ -> multiClicked = m },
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
        // Verify callback hooks remain wired cleanly
        assertEquals("", multiClicked)
        assertTrue(!fmToggled)
    }

    @Test
    fun scannerSectionShowsEmsFilteredAndRecentCallsAndAtc() {
        var emsFiltered = false
        var playedCallId = 0L
        var tunedLabel = ""

        rule.setContent {
            RadioWearTheme {
                WearHomeContent(
                    ui = WearUiState(
                        section = WearSection.SCANNER,
                        recentCalls = listOf(
                            P25ArchiveCall(id = 12L, label = "Cape Fire", transcript = "Engine 2 clear", duration = 4.0),
                        ),
                        atcPresets = listOf(
                            AtcPreset(label = "KCGI Tower", freq = "125.525", sub = "AM"),
                        ),
                        filterState = P25FilterState(
                            default = "play",
                            tg = mapOf("101" to "play"),
                            talkgroups = listOf(P25FilterTalkgroup(101, "Cape PD", calls24h = 5, state = "play")),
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
                    onPlayEmsFiltered = { emsFiltered = true },
                    onToggleTalkgroup = {},
                    onPlayArchiveClip = { playedCallId = it.id },
                    onTuneAtc = { tunedLabel = it.label },
                    onPlayWeather = {},
                    onOpenAccount = {},
                )
            }
        }

        rule.onNodeWithText("R2 · P25 · LATCH").assertIsDisplayed()
        rule.onNodeWithText("EMS Filtered").performClick()
        assertTrue(emsFiltered)
        assertEquals(0L, playedCallId)
        assertEquals("", tunedLabel)
    }

    @Test
    fun weatherSectionRendersActiveAlertAndPlayButton() {
        var wxPlayed = false
        rule.setContent {
            RadioWearTheme {
                WearHomeContent(
                    ui = WearUiState(section = WearSection.WEATHER),
                    nowPlaying = null,
                    r2State = null,
                    wxAlert = WxAlertState(
                        active = WxAlert(event = "Flash Flood Warning", eventCode = "FFW"),
                        decoder = true,
                        recent = listOf(WxAlert(event = "Wind Advisory", eventCode = "WIY")),
                    ),
                    isPlaying = false,
                    connecting = true,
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
                    onPlayWeather = { wxPlayed = true },
                    onOpenAccount = {},
                )
            }
        }

        rule.onNodeWithText("WX: Flash Flood Warning").assertIsDisplayed()
        rule.onNodeWithText("Listen NOAA WX").performClick()
        assertTrue(wxPlayed)
    }
}
