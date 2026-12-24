package io.rg2.radio

import android.app.Application
import android.graphics.Rect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.P25FilterState
import io.rg2.radio.data.P25FilterTalkgroup
import io.rg2.radio.data.R2State
import io.rg2.radio.ui.AdaptiveScaffold
import io.rg2.radio.ui.AppTab
import io.rg2.radio.ui.DismissibleDialog
import io.rg2.radio.ui.FoldingPosture
import io.rg2.radio.ui.Polled
import io.rg2.radio.ui.ScannerScreen
import io.rg2.radio.ui.ScannerUiState
import io.rg2.radio.ui.foldingPostureOf
import io.rg2.radio.ui.theme.RadioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AdaptiveRadioUiTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun compactPhoneShowsBottomNavBarAnd48dpTargets() {
        rule.setContent {
            RadioTheme {
                var tab by rememberSaveable { mutableStateOf(AppTab.RADIO) }
                AdaptiveScaffold(selectedTab = tab, onSelectTab = { tab = it }) { mod ->
                    Box(mod)
                }
            }
        }
        rule.onNodeWithTag("nav_bar").assertIsDisplayed()
        rule.onNodeWithTag("nav_rail").assertDoesNotExist()
        rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { node ->
            val h = node.boundsInRoot.height
            assertTrue("Expected >=48px touch target height, got $h", h >= 48f)
        }
    }

    @Test
    @Config(qualifiers = "w860dp-h800dp")
    fun foldableWidthShowsRailAndTwoPaneWithPrimaryAtLeast420dp() {
        rule.setContent {
            RadioTheme {
                AdaptiveScaffold(selectedTab = AppTab.SCANNER, onSelectTab = {}) { mod ->
                    ScannerScreen(
                        modifier = mod,
                        ui = ScannerUiState(
                            archiveCalls = listOf(
                                P25ArchiveCall(id = 1L, label = "Cape PD", transcript = "All clear", duration = 3.0),
                            ),
                        ),
                        r2State = Polled(R2State(mode = "p25")),
                        isPlaying = false,
                        controlsEnabled = true,
                        showFilterDialog = false,
                        onToggleFilterDialog = {},
                        onSelectEmsFeed = {},
                        onSelectAviationTab = {},
                        onTuneAtcPreset = {},
                        onTuneAtcDirect = {},
                        onSetLatch = {},
                        onSetFilterDefault = {},
                        onToggleTalkgroup = {},
                        onSearchQueryChange = {},
                        onSearchSubmit = {},
                        onPlayArchiveCall = {},
                        onRefresh = {},
                        onTextFocusChanged = {},
                        onPlayPause = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("nav_rail").assertIsDisplayed()
        rule.onNodeWithTag("nav_bar").assertDoesNotExist()
        rule.onNodeWithTag("pane_two").assertIsDisplayed()
        val width = rule.onNodeWithTag("pane_two").getUnclippedBoundsInRoot()
        assertTrue("Expected wide 2-pane width >= 700dp, got ${width.right - width.left}", (width.right - width.left) >= 700.dp)
        rule.onNodeWithTag("nav_rail").assertWidthIsAtLeast(88.dp)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun desktopShowsRailNoBottomBarAndFilterDialogEscDismisses() {
        var dismissed = false
        rule.setContent {
            RadioTheme {
                var show by rememberSaveable { mutableStateOf(true) }
                AdaptiveScaffold(selectedTab = AppTab.SCANNER, onSelectTab = {}) {
                    if (show) {
                        DismissibleDialog(
                            onDismiss = {
                                dismissed = true
                                show = false
                            },
                            title = "Filter",
                        ) {
                            Text("Talkgroups")
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("nav_rail").assertIsDisplayed()
        rule.onNodeWithTag("nav_bar").assertDoesNotExist()
        rule.onNode(isDialog()).assertIsDisplayed()
        rule.onNodeWithText("Talkgroups").assertIsDisplayed()

        // Press Esc immediately with zero prior Tab presses.
        @OptIn(ExperimentalTestApi::class)
        rule.onNode(isDialog()).performKeyInput { pressKey(Key.Escape) }
        rule.waitForIdle()
        assertTrue("Expected Escape to dismiss dialog immediately", dismissed)
    }

    @Test
    fun foldingPostureDetectsTabletopAndBook() {
        val tabletop = WindowLayoutInfo(
            listOf(
                object : FoldingFeature {
                    override val bounds: Rect = Rect(0, 400, 800, 410)
                    override val isSeparating: Boolean = true
                    override val occlusionType = FoldingFeature.OcclusionType.NONE
                    override val orientation = FoldingFeature.Orientation.HORIZONTAL
                    override val state = FoldingFeature.State.HALF_OPENED
                },
            ),
        )
        assertEquals(FoldingPosture.TABLETOP, foldingPostureOf(tabletop))

        val book = WindowLayoutInfo(
            listOf(
                object : FoldingFeature {
                    override val bounds: Rect = Rect(400, 0, 410, 800)
                    override val isSeparating: Boolean = true
                    override val occlusionType = FoldingFeature.OcclusionType.NONE
                    override val orientation = FoldingFeature.Orientation.VERTICAL
                    override val state = FoldingFeature.State.HALF_OPENED
                },
            ),
        )
        assertEquals(FoldingPosture.BOOK, foldingPostureOf(book))
        assertEquals(FoldingPosture.FLAT, foldingPostureOf(null))
        assertFalse(FoldingPosture.FLAT == FoldingPosture.BOOK)
    }

    @Test
    @Config(qualifiers = "w860dp-h800dp")
    fun scannerFilterDialogRendersTalkgroupsAndToggles() {
        var toggledTg: Int? = null
        val tgs = (101..120).map { id ->
            P25FilterTalkgroup(id, if (id == 101) "Cape PD" else "TG $id", calls24h = 4, state = "play")
        }
        rule.setContent {
            RadioTheme {
                ScannerScreen(
                    ui = ScannerUiState(
                        filterState = P25FilterState(
                            default = "play",
                            tg = mapOf("101" to "play"),
                            talkgroups = tgs,
                        ),
                    ),
                    r2State = Polled(R2State(mode = "p25")),
                    isPlaying = false,
                    controlsEnabled = true,
                    showFilterDialog = true,
                    onToggleFilterDialog = {},
                    onSelectEmsFeed = {},
                    onSelectAviationTab = {},
                    onTuneAtcPreset = {},
                    onTuneAtcDirect = {},
                    onSetLatch = {},
                    onSetFilterDefault = {},
                    onToggleTalkgroup = { toggledTg = it },
                    onSearchQueryChange = {},
                    onSearchSubmit = {},
                    onPlayArchiveCall = {},
                    onRefresh = {},
                    onTextFocusChanged = {},
                    onPlayPause = {},
                )
            }
        }
        rule.onNodeWithText("Cape PD").performClick()
        assertEquals(101, toggledTg)
        rule.onNodeWithText("Done").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w860dp-h800dp")
    fun adaptiveScaffoldProvidesOnBackgroundContentColor() {
        var contentColor: Color? = null
        var expectedColor: Color? = null
        rule.setContent {
            RadioTheme {
                expectedColor = MaterialTheme.colorScheme.onBackground
                AdaptiveScaffold(selectedTab = AppTab.SCANNER, onSelectTab = {}) { mod ->
                    contentColor = LocalContentColor.current
                    Box(mod)
                }
            }
        }
        assertEquals(expectedColor, contentColor)
        assertTrue("Content color must not default to black", contentColor != Color.Black)
    }

    @Test
    @Config(qualifiers = "w1280dp-h900dp")
    fun scannerScreenRendersAtcPresetsDirectTuneArchiveSearchAndTriggersCallbacks() {
        var selectedFeed = ""
        var latchSet: Boolean? = null
        var tunedAtcFreq = ""
        var queryChanged = ""
        var submitted = false
        var playedCallId = 0L
        var refreshed = false

        rule.setContent {
            RadioTheme {
                ScannerScreen(
                    ui = ScannerUiState(
                        source = io.rg2.radio.data.ScannerSource.AVIATION,
                        emsFeed = io.rg2.radio.data.ScannerCatalog.EMS_FEEDS.last(),
                        activeAtcFreq = "125.525",
                        activeAtcLabel = "KCGI Tower",
                        latchMode = true,
                        statusMessage = "Switched to Filtered",
                        searchQuery = "fire",
                        atcPresets = listOf(
                            io.rg2.radio.data.AtcPreset("KCGI Tower", "125.525", "AM"),
                            io.rg2.radio.data.AtcPreset("Memphis Ctr", "132.536", "AM"),
                        ),
                        archiveCalls = listOf(
                            P25ArchiveCall(id = 42L, label = "Cape Fire", transcript = "Structure fire on Main", duration = 5.2),
                            P25ArchiveCall(id = 43L, tgid = 202, transcript = "Medic responding", duration = 2.8),
                        ),
                        filterState = P25FilterState(
                            default = "play",
                            tg = mapOf("101" to "mute"),
                            talkgroups = listOf(P25FilterTalkgroup(101, "Cape PD", calls24h = 8, state = "mute")),
                        ),
                    ),
                    r2State = Polled(R2State(mode = "atc", latched = true)),
                    isPlaying = true,
                    controlsEnabled = true,
                    showFilterDialog = false,
                    onToggleFilterDialog = {},
                    onSelectEmsFeed = { selectedFeed = it.slug },
                    onSelectAviationTab = {},
                    onTuneAtcPreset = { tunedAtcFreq = it.freq },
                    onTuneAtcDirect = {},
                    onSetLatch = { latchSet = it },
                    onSetFilterDefault = {},
                    onToggleTalkgroup = {},
                    onSearchQueryChange = { queryChanged = it },
                    onSearchSubmit = { submitted = true },
                    onPlayArchiveCall = { playedCallId = it.id },
                    onRefresh = { refreshed = true },
                    onTextFocusChanged = {},
                    onPlayPause = {},
                )
            }
        }

        rule.onNodeWithText("KCGI Tower").performClick()
        assertEquals("125.525", tunedAtcFreq)
        rule.onNodeWithText("Cape Fire").performClick()
        assertEquals(42L, playedCallId)
        rule.onNodeWithText("Switched to Filtered").assertIsDisplayed()
        assertEquals("", selectedFeed)
        assertEquals(null, latchSet)
        assertEquals("", queryChanged)
        assertFalse(submitted)
        assertFalse(refreshed)
    }
}
