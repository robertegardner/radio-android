package io.rg2.radio

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.audio.DuckState
import io.rg2.radio.audio.DuckStatus
import io.rg2.radio.audio.StereoLevels
import io.rg2.radio.data.Band
import io.rg2.radio.data.Caption
import io.rg2.radio.data.Fcc
import io.rg2.radio.data.FmModeState
import io.rg2.radio.data.FmMultiStation
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.Rds
import io.rg2.radio.data.Song
import io.rg2.radio.data.Station
import io.rg2.radio.data.Stations
import io.rg2.radio.ui.FoldingPosture
import io.rg2.radio.ui.NowPlayingScreen
import io.rg2.radio.ui.Polled
import io.rg2.radio.ui.VizStyle
import io.rg2.radio.ui.theme.RadioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class NowPlayingScreenTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w1280dp-h900dp")
    fun rendersRichFmReadyStateMultiFmStationsAndInvokesCallbacks() {
        var selectedDuck: DuckMode? = null
        var captionsToggled: Boolean? = null
        var fmToggled = false
        var multiMount = ""
        var stereoSet: Boolean? = null
        var bitrateSet = ""
        var playedFavLabel = ""
        var playPauseClicked = false

        val np = NowPlaying(
            available = true,
            band = Band.FM,
            freq = "100.7",
            mode = "captions",
            stereo = true,
            pilot = true,
            antenna = "Antenna A",
            fcc = Fcc(call = "KGMO", city = "Cape Girardeau", state = "MO"),
            rds = Rds(ps = "KGMO", rt = "Ozark Rock", progType = "Rock"),
            caption = Caption(text = "Line drive base hit to left!"),
            track = Song(title = "Tom Sawyer", artist = "Rush", album = "Moving Pictures", source = "acoustid"),
        )
        val stations = Stations(
            fm = listOf(Station(call = "KGMO", freqMhz = 100.7, city = "Cape", state = "MO", snrDb = 24.0, antenna = "Antenna A")),
            am = listOf(Station(call = "KMOX", freqKhz = 1120, city = "St. Louis", state = "MO", snrDb = 18.0, antenna = "HF+")),
        )

        rule.setContent {
            RadioTheme {
                NowPlayingScreen(
                    posture = FoldingPosture.FLAT,
                    state = Polled(np),
                    isPlaying = true,
                    isBuffering = false,
                    enabled = true,
                    artworkUrl = null,
                    stations = Polled(stations),
                    bitrate = "256k",
                    stereoLevels = MutableStateFlow(StereoLevels(0.6f, 0.4f)),
                    metersActive = true,
                    captionsOn = true,
                    onToggleCaptions = { captionsToggled = it },
                    vizStyle = VizStyle.SYNTHETIC,
                    onVizStyleChange = {},
                    audioSessionId = 0,
                    duckMode = DuckMode.SERVER_STEREO,
                    duckEnabled = false,
                    duckStatus = DuckStatus(),
                    onSelectDuckMode = { selectedDuck = it },
                    onToggleDuck = {},
                    fmMode = FmModeState(
                        mode = "multi",
                        stations = listOf(FmMultiStation("fm-1007.mp3", "KGMO", "100.7")),
                    ),
                    fmModeBusy = false,
                    onToggleFmMode = { fmToggled = true },
                    onSelectMultiStation = { m, _ -> multiMount = m },
                    onSetStereo = { stereoSet = it },
                    onSetAntenna = {},
                    onSetBitrate = { bitrateSet = it },
                    onPlayPause = { playPauseClicked = true },
                    onSelectFavorite = { playedFavLabel = it.label },
                )
            }
        }

        rule.onNodeWithText("ON AIR").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("100.7").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("KGMO").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Tom Sawyer").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("CHROMAPRINT").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Line drive base hit to left!").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("duck: server stereo relay (/fm-duck.mp3)").performScrollTo().assertIsDisplayed()

        rule.onNodeWithText("MONO").performScrollTo().performClick()
        assertEquals(false, stereoSet)

        rule.onNodeWithText("128K").performScrollTo().performClick()
        assertEquals("128k", bitrateSet)

        rule.onNodeWithText("CC ON").performScrollTo().performClick()
        assertEquals(false, captionsToggled)

        rule.onNodeWithText("Off").performScrollTo().performClick()
        assertEquals(DuckMode.OFF, selectedDuck)

        rule.onNodeWithText("Switch to Single").performScrollTo().performClick()
        assertTrue(fmToggled)

        rule.onNodeWithText("KGMO · fm-1007.mp3").performScrollTo().performClick()
        assertEquals("fm-1007.mp3", multiMount)

        rule.onNodeWithText("KMOX 1120").performScrollTo().performClick()
        assertEquals("KMOX 1120", playedFavLabel)

        rule.onNodeWithText("SHOW").performScrollTo().performClick()
        rule.onNodeWithText("AM").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("24 dB").performScrollTo().assertIsDisplayed()

        assertTrue(!playPauseClicked)
    }

    @Test
    @Config(qualifiers = "w1280dp-h900dp")
    fun rendersOfflineLocalDuckBufferingAndVisualizerFallback() {
        rule.setContent {
            RadioTheme {
                NowPlayingScreen(
                    posture = FoldingPosture.FLAT,
                    state = Polled(data = null, error = "timeout"),
                    isPlaying = false,
                    isBuffering = true,
                    enabled = false,
                    artworkUrl = null,
                    stations = Polled(),
                    bitrate = null,
                    stereoLevels = MutableStateFlow(StereoLevels.ZERO),
                    metersActive = false,
                    captionsOn = false,
                    onToggleCaptions = {},
                    vizStyle = VizStyle.SYNTHETIC,
                    onVizStyleChange = {},
                    audioSessionId = 0,
                    duckMode = DuckMode.LOCAL_CLASSIFIER,
                    duckEnabled = true,
                    duckStatus = DuckStatus(active = true, state = DuckState.TALK, score = 0.18f),
                    onSelectDuckMode = {},
                    onToggleDuck = {},
                    fmMode = null,
                    fmModeBusy = false,
                    onToggleFmMode = {},
                    onSelectMultiStation = { _, _ -> },
                    onSetStereo = {},
                    onSetAntenna = {},
                    onSetBitrate = {},
                    onPlayPause = {},
                    onSelectFavorite = {},
                )
            }
        }

        rule.onNodeWithText("OFFLINE").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("No song identified yet").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Local · Ducked").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("duck: talk · score 0.18 · volume ducked").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("CC OFF").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("no scan data").performScrollTo().assertIsDisplayed()
    }
}
