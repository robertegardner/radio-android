package io.rg2.radio

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.data.InMemoryRadioSettings
import io.rg2.radio.data.WxAlert
import io.rg2.radio.data.WxAlertApi
import io.rg2.radio.data.WxAlertState
import io.rg2.radio.ui.WeatherScreen
import io.rg2.radio.ui.WeatherViewModel
import io.rg2.radio.ui.theme.RadioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class WeatherAndAccountTest {

    @get:Rule
    val rule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun weatherScreenShowsActiveAlertRecentListAndTriggersActions() {
        var listenClicked = false
        rule.setContent {
            RadioTheme {
                WeatherScreen(
                    alertState = WxAlertState(
                        active = WxAlert(event = "Tornado Warning", eventCode = "TOR", station = "NWR001", tier = "Warning"),
                        decoder = true,
                        recent = listOf(WxAlert(event = "Severe Thunderstorm Watch", eventCode = "SVA", station = "NWR001", tier = "Watch", issued = "12:00")),
                    ),
                    error = null,
                    onRefresh = {},
                    onListenWx = { listenClicked = true },
                )
            }
        }
        rule.onNodeWithText("NOAA WEATHER").assertIsDisplayed()
        rule.onNodeWithText("ACTIVE ALERT · TOR").assertIsDisplayed()
        rule.onNodeWithText("Tornado Warning").assertIsDisplayed()
        rule.onNodeWithText("SAME Decoder Active").assertIsDisplayed()
        rule.onNodeWithText("Severe Thunderstorm Watch").assertIsDisplayed()
        rule.onNodeWithText("Listen Live /wx.mp3").performClick()
        assertTrue(listenClicked)
    }

    @Test
    fun weatherScreenShowsErrorStateWhenFeedUnreachable() {
        rule.setContent {
            RadioTheme {
                WeatherScreen(
                    alertState = null,
                    error = "HTTP 503",
                    onRefresh = {},
                    onListenWx = {},
                )
            }
        }
        rule.onNodeWithText("Alert feed unreachable: HTTP 503").assertIsDisplayed()
    }

    @Test
    fun weatherViewModelRefreshFetchesAlertState() = runTest(testDispatcher) {
        server.enqueue(
            MockResponse().setBody("""{"active":{"event_code":"FFW","event":"Flash Flood Warning"},"recent":[],"decoder":true,"updated":10}"""),
        )
        val base = server.url("/").toString().trimEnd('/')
        val api = WxAlertApi({ InMemoryRadioSettings(wxBaseUrl = base) })
        val vm = WeatherViewModel(api)
        vm.refresh()
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                while (vm.manualState.value == null) {
                    testDispatcher.scheduler.advanceUntilIdle()
                    delay(10L)
                }
            }
        }
        assertEquals("Flash Flood Warning", vm.manualState.value?.active?.event)
    }

    @Test
    fun appContainerPersistsDuckModeAndMigratesLegacyPrefs() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("container-test", Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean("duck_talk_enabled", true).commit()
        val settings = io.rg2.radio.data.PrefsRadioSettings(ctx.getSharedPreferences("settings-test", Context.MODE_PRIVATE))
        settings.setServerDuckEnabled(false)
        val tokens = object : io.rg2.radio.auth.TokenStore {
            override fun load(): io.rg2.radio.auth.AuthState? = null
            override fun save(state: io.rg2.radio.auth.AuthState?) {}
        }

        val c = AppContainer(prefs, settings, tokens)
        assertEquals(DuckMode.LOCAL_CLASSIFIER, c.duckMode.value)
        assertTrue(c.duckEnabled.value)

        c.setDuckMode(DuckMode.SERVER_STEREO)
        assertEquals(DuckMode.SERVER_STEREO, c.duckMode.value)
        assertTrue(settings.serverDuckEnabled)
        assertTrue(!c.duckEnabled.value)

        c.setDuckMode(DuckMode.OFF)
        assertEquals(DuckMode.OFF, c.duckMode.value)
        assertTrue(!settings.serverDuckEnabled)

        // Reload picks up saved mode string
        val reloaded = AppContainer(prefs, settings, tokens)
        assertEquals(DuckMode.OFF, reloaded.duckMode.value)
    }
}
