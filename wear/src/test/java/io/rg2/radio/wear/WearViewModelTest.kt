package io.rg2.radio.wear

import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.Favorites
import io.rg2.radio.data.InMemoryRadioSettings
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.ScannerApi
import io.rg2.radio.data.WxAlertApi
import io.rg2.radio.wear.playback.WearPlaybackService
import io.rg2.radio.wear.tile.RadioWearTileService
import io.rg2.radio.wear.ui.WearPlayback
import io.rg2.radio.wear.ui.WearSection
import io.rg2.radio.wear.ui.WearViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WearViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer
    private lateinit var base: String
    private var persistedDuck = false
    private var lastWxEvent: String? = null
    private var fmModeReturnsMulti = false
    private var stationsReturnError = false
    private val requests = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        persistedDuck = false
        lastWxEvent = null
        fmModeReturnsMulti = false
        stationsReturnError = false
        requests.clear()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                synchronized(requests) { requests.add("${request.method} $path") }
                return when {
                    path == "/api/fm-mode" && request.method == "GET" && fmModeReturnsMulti -> MockResponse().setBody(
                        """{"mode":"multi","stations":[{"mount":"fm-1007.mp3","label":"KGMO","freq":"100.7"}]}""",
                    )
                    path == "/api/fm-mode" && request.method == "POST" -> MockResponse().setBody(
                        """{"ok":true,"mode":"single"}""",
                    )
                    path == "/api/fm-mode" -> MockResponse().setResponseCode(404).setBody("not found")
                    path == "/api/now_playing" -> MockResponse().setBody("""{"available":true,"band":"fm","freq":"100.7"}""")
                    path == "/api/stations" && stationsReturnError -> MockResponse().setResponseCode(500)
                    path == "/api/stations" -> MockResponse().setBody(
                        """{"fm":[{"freq_mhz":100.7,"call":"KGMO","city":"Cape","state":"MO"}],"am":[{"freq_khz":1120,"call":"KMOX"}]}""",
                    )
                    path == "/api/r2/state" -> MockResponse().setBody("""{"mode":"p25","latched":false}""")
                    path == "/api/r2/mode" -> MockResponse().setBody("""{"mode":"p25","msg":"ok"}""")
                    path == "/api/atc-presets" -> MockResponse().setBody("""{"presets":[{"label":"KCGI Tower","freq":"125.525","sub":"AM"}]}""")
                    path.startsWith("/api/archive/calls") -> MockResponse().setBody(
                        """{"from":0,"to":100,"calls":[{"id":99,"start_ts":50,"duration":4.2,"tgid":101,"label":"Cape PD","transcript":"Unit 4 en route"}]}""",
                    )
                    path == "/api/archive/filter" && request.method == "GET" -> MockResponse().setBody(
                        """{"default":"play","tg":{"101":"play"},"talkgroups":[{"tgid":101,"label":"Cape PD","calls_24h":5,"state":"play"}]}""",
                    )
                    path == "/api/archive/filter" && request.method == "POST" -> MockResponse().setBody(
                        """{"default":"play","tg":{"101":"mute"},"updated":123}""",
                    )
                    path == "/api/alert" -> MockResponse().setBody(
                        """{"active":{"event_code":"TOR","event":"Tornado Warning","priority":true},"recent":[],"decoder":true,"updated":1}""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        base = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun createVm(): WearViewModel {
        val settings = {
            InMemoryRadioSettings(
                baseUrl = base,
                scannerBaseUrl = base,
                wxBaseUrl = base,
                streamBaseUrl = "https://icecast.rg2.io",
                serverDuckEnabled = persistedDuck,
            )
        }
        val api = RadioApi(settings)
        val scannerApi = ScannerApi(settings)
        val wxApi = WxAlertApi(settings)
        return WearViewModel(
            api = api,
            scannerApi = scannerApi,
            wxAlertApi = wxApi,
            settingsProvider = settings,
            onPersistServerDuck = { persistedDuck = it },
            onWxAlertChanged = { lastWxEvent = it },
            modePollWaitMs = 1L,
            modePollMaxAttempts = 3,
            bufferDelayMs = 1L,
        )
    }

    private suspend fun awaitUntil(predicate: () -> Boolean) {
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                while (!predicate()) {
                    testDispatcher.scheduler.advanceUntilIdle()
                    delay(10L)
                }
            }
        }
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun toggleServerDuckPersistsAndSwitchesToFmDuckUrl() = runTest(testDispatcher) {
        val vm = createVm()
        vm.toggleServerDuck()
        assertTrue(persistedDuck)
        assertTrue(vm.ui.value.serverDuckEnabled)
        val cmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals(WearPlaybackService.LIVE_DUCK_ID, cmd.mediaId)
        assertEquals("https://icecast.rg2.io/fm-duck.mp3", cmd.url)
    }

    @Test
    fun fmMode404KeepsSwitcherHiddenGracefully() = runTest(testDispatcher) {
        val vm = createVm()
        vm.refreshStackAndFmMode()
        awaitUntil { synchronized(requests) { requests.any { it.endsWith("/api/fm-mode") } } }
        assertNull(vm.ui.value.fmMode)
    }

    @Test
    fun radioFavoritesStationsFmModeToggleAndMultiPlayWork() = runTest(testDispatcher) {
        fmModeReturnsMulti = true
        val vm = createVm()

        vm.playFavorite(Favorites.SEED.first())
        val favCmd = vm.playback.first() as WearPlayback.PlayFavorite
        assertEquals(Favorites.SEED.first().mediaId, favCmd.favorite.mediaId)

        vm.loadStations()
        awaitUntil { vm.ui.value.stations.isNotEmpty() }
        assertEquals(2, vm.ui.value.stations.size)

        vm.selectSection(WearSection.RADIO)
        awaitUntil { vm.ui.value.fmMode?.mode == "multi" }
        assertEquals(1, vm.ui.value.fmMode?.stations?.size)

        vm.playMultiStation("fm-1007.mp3", "KGMO")
        val multiCmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals("https://icecast.rg2.io/fm-1007.mp3", multiCmd.url)

        vm.toggleFmMode()
        awaitUntil { synchronized(requests) { requests.any { it == "POST /api/fm-mode" } } }

        stationsReturnError = true
        vm.loadStations()
        awaitUntil { vm.ui.value.message.isNotBlank() }
    }

    @Test
    fun scannerSectionLoadsV2PresetsCallsFilterAndPlaysFilteredEmsAndAtc() = runTest(testDispatcher) {
        val vm = createVm()
        vm.selectSection(WearSection.SCANNER)
        awaitUntil {
            vm.ui.value.atcPresets.size == 1 &&
                vm.ui.value.recentCalls.size == 1 &&
                vm.ui.value.filterState != null
        }

        assertEquals(1, vm.ui.value.atcPresets.size)
        assertEquals("KCGI Tower", vm.ui.value.atcPresets[0].label)
        assertEquals(1, vm.ui.value.recentCalls.size)
        assertEquals("play", vm.ui.value.filterState?.tg?.get("101"))

        vm.playEmsAll()
        awaitUntil { vm.ui.value.activeMediaId == WearPlaybackService.SCANNER_PREFIX + "ems:all" }
        val allCmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals("https://icecast.rg2.io/ems.mp3", allCmd.url)

        vm.playEmsFiltered()
        awaitUntil { vm.ui.value.activeMediaId == WearPlaybackService.SCANNER_PREFIX + "ems:filtered" }
        val cmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals("https://icecast.rg2.io/ems-filtered.mp3", cmd.url)

        vm.tuneAtc(AtcPreset("KCGI Tower", "125.525", "AM"), latch = true)
        awaitUntil { synchronized(requests) { requests.any { it == "POST /api/r2/mode" } } }

        vm.toggleTalkgroupFilter(101)
        awaitUntil { vm.ui.value.filterState?.tg?.get("101") == "mute" }
        assertEquals("mute", vm.ui.value.filterState?.tg?.get("101"))
    }

    @Test
    fun archiveClipAndAllQuickActionsEmitExpectedCommands() = runTest(testDispatcher) {
        val vm = createVm()
        vm.playArchiveClip(P25ArchiveCall(id = 77L, label = "Fire Ops", duration = 3.0))
        val clipCmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals("$base/api/archive/clip/77", clipCmd.url)

        vm.handleQuickAction(RadioWearTileService.ACTION_PLAY_FM)
        val fmCmd = vm.playback.first() as WearPlayback.PlayDirect
        assertEquals(WearPlaybackService.LIVE_ID, fmCmd.mediaId)

        vm.handleQuickAction(RadioWearTileService.ACTION_PLAY_DUCK)
        val duckCmd = vm.playback.first() as WearPlayback.PlayDirect
        assertEquals(WearPlaybackService.LIVE_DUCK_ID, duckCmd.mediaId)

        vm.handleQuickAction(RadioWearTileService.ACTION_PLAY_EMS)
        awaitUntil { vm.ui.value.activeMediaId == WearPlaybackService.SCANNER_PREFIX + "ems:all" }
        assertEquals(WearSection.SCANNER, vm.ui.value.section)
        val emsCmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals("https://icecast.rg2.io/ems.mp3", emsCmd.url)

        vm.handleQuickAction(RadioWearTileService.ACTION_PLAY_WX)
        awaitUntil { lastWxEvent == "Tornado Warning" }
        assertEquals(WearSection.WEATHER, vm.ui.value.section)
        val wxCmd = vm.playback.first() as WearPlayback.PlayStream
        assertEquals("https://icecast.rg2.io/wx.mp3", wxCmd.url)
        assertEquals("Tornado Warning", lastWxEvent)

        vm.handleQuickAction(null)
    }
}
