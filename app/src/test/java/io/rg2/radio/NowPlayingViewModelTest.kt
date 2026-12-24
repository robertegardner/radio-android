package io.rg2.radio

import io.rg2.radio.data.InMemoryRadioSettings
import io.rg2.radio.data.NowPlayingRepository
import io.rg2.radio.data.RadioApi
import io.rg2.radio.ui.NowPlayingViewModel
import io.rg2.radio.ui.streamUrlForDuckMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer
    private lateinit var base: String
    private var fmModeStatus = 404
    private var fmModeValue = "single"

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fmModeStatus = 404
        fmModeValue = "single"
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/stack-state" -> MockResponse().setBody("""{"streams":[],"devices":{},"icecast_ok":true}""")
                    "/api/fm-mode" -> when {
                        fmModeStatus == 404 -> MockResponse().setResponseCode(404).setBody("missing")
                        request.method == "POST" -> {
                            fmModeValue = if (request.body.readUtf8().contains("multi")) "multi" else "single"
                            MockResponse().setBody("""{"ok":true,"mode":"$fmModeValue"}""")
                        }
                        else -> MockResponse().setBody("""{"mode":"$fmModeValue","stations":[{"mount":"/fm-100_7.mp3","label":"KGMO"}]}""")
                    }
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

    @Test
    fun duckModeMapsToExpectedStreamUrls() {
        assertEquals("https://icecast.rg2.io/fm.mp3", streamUrlForDuckMode("https://icecast.rg2.io", DuckMode.OFF))
        assertEquals("https://icecast.rg2.io/fm-duck.mp3", streamUrlForDuckMode("https://icecast.rg2.io", DuckMode.SERVER_STEREO))
        assertEquals("https://icecast.rg2.io/fm.mp3", streamUrlForDuckMode("https://icecast.rg2.io", DuckMode.LOCAL_CLASSIFIER))
    }

    @Test
    fun fmModeHidesOn404AndTogglesWhenDeployed() = runTest(testDispatcher) {
        val settings = { InMemoryRadioSettings(baseUrl = base) }
        val api = RadioApi(settings)
        val vm = NowPlayingViewModel(api, NowPlayingRepository(api))

        vm.refreshStackAndFmMode()
        awaitUntil { vm.stackState.value != null }
        assertNull(vm.fmMode.value)

        fmModeStatus = 200
        vm.refreshStackAndFmMode()
        awaitUntil { vm.fmMode.value?.mode == "single" }

        vm.setFmMode("multi")
        awaitUntil { vm.fmMode.value?.mode == "multi" }
        assertEquals("/fm-100_7.mp3", vm.fmMode.value?.stations?.first()?.mount)
    }
}
