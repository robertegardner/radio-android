package io.rg2.radio

import io.rg2.radio.data.InMemoryRadioSettings
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.ScannerApi
import io.rg2.radio.data.ScannerCatalog
import io.rg2.radio.ui.ScannerPlayback
import io.rg2.radio.ui.ScannerViewModel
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScannerViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer
    private lateinit var base: String
    private var r2Mode = "p25"

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        r2Mode = "p25"
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/r2/state" -> MockResponse().setBody("""{"mode":"$r2Mode","latched":false}""")
                    path == "/api/r2/mode" -> {
                        val b = request.body.readUtf8()
                        if (b.contains("\"atc\"")) r2Mode = "atc" else r2Mode = "p25"
                        MockResponse().setBody("""{"mode":"$r2Mode","msg":"ok"}""")
                    }
                    path == "/api/atc-presets" -> MockResponse().setBody(
                        """{"presets":[{"label":"KCGI Tower","freq":"125.525","sub":"AM"}]}""",
                    )
                    path.startsWith("/api/archive/calls") -> MockResponse().setBody(
                        """{"from":0,"to":100,"calls":[{"id":15,"start_ts":80,"duration":6.0,"tgid":200,"label":"EMS 1","transcript":"Patient transport"}]}""",
                    )
                    path.startsWith("/api/archive/search") -> MockResponse().setBody(
                        """{"q":"transport","results":[{"id":15,"duration":6.0,"label":"EMS 1","transcript":"Patient transport"}]}""",
                    )
                    path == "/api/archive/filter" && request.method == "GET" -> MockResponse().setBody(
                        """{"default":"play","tg":{"200":"play"},"talkgroups":[{"tgid":200,"label":"EMS 1","calls_24h":9,"state":"play"}]}""",
                    )
                    path == "/api/archive/filter" && request.method == "POST" -> MockResponse().setBody(
                        """{"default":"play","tg":{"200":"mute"},"updated":2}""",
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

    private fun createVm(): ScannerViewModel {
        val settings = {
            InMemoryRadioSettings(
                baseUrl = base,
                scannerBaseUrl = base,
                streamBaseUrl = "https://icecast.rg2.io",
            )
        }
        return ScannerViewModel(
            scannerApi = ScannerApi(settings),
            radioApi = RadioApi(settings),
            settingsProvider = settings,
            modePollWaitMs = 1L,
            modePollMaxAttempts = 3,
            bufferDelayMs = 1L,
        )
    }

    @Test
    fun switchesFeedsUpdatesFilterAndSearchesArchive() = runTest(testDispatcher) {
        val vm = createVm()
        vm.refreshAll()
        awaitUntil { vm.ui.value.archiveCalls.size == 1 && vm.ui.value.filterState != null && vm.ui.value.atcPresets.size == 1 }

        vm.selectEmsFeed(ScannerCatalog.EMS_FEEDS[1]) // Filtered
        val filteredCmd = vm.playback.first() as ScannerPlayback.Play
        assertEquals("https://icecast.rg2.io/ems-filtered.mp3", filteredCmd.url)

        vm.toggleTalkgroupFilter(200)
        awaitUntil { vm.ui.value.filterState?.tg?.get("200") == "mute" }
        assertEquals("mute", vm.ui.value.filterState?.tg?.get("200"))

        vm.updateSearchQuery("transport")
        vm.searchArchive()
        awaitUntil { vm.ui.value.searchResults?.size == 1 }
        assertEquals(15L, vm.ui.value.searchResults?.first()?.id)

        vm.playArchiveCall(P25ArchiveCall(id = 15L, label = "EMS 1", duration = 6.0))
        val clipCmd = vm.playback.first() as ScannerPlayback.Play
        assertEquals("$base/api/archive/clip/15", clipCmd.url)
    }

    @Test
    fun tunesAtcViaR2ModeAndEmitsScannerAtcMount() = runTest(testDispatcher) {
        val vm = createVm()
        vm.refreshAtcPresets()
        awaitUntil { vm.ui.value.atcPresets.size == 1 }

        vm.tuneAtcPreset(vm.ui.value.atcPresets.first())
        awaitUntil { r2Mode == "atc" && !vm.ui.value.busy }
        val atcCmd = vm.playback.first() as ScannerPlayback.Play
        assertEquals("https://icecast.rg2.io/scanner-atc.mp3", atcCmd.url)
        assertTrue(atcCmd.title.contains("KCGI Tower"))
    }
}
