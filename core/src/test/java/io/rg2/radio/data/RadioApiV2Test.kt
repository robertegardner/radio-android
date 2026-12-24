package io.rg2.radio.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RadioApiV2Test {
    private lateinit var server: MockWebServer
    private lateinit var api: RadioApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = RadioApi({ InMemoryRadioSettings(baseUrl = base) })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun stackStateParsesStreamsDevicesAndFmMode() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "streams": [
                    {"id":"fm","band":"fm","mount":"/fm.mp3","device":"dx-r2","live":true,"listeners":2,"title":"KGMO","freq":"100.7","antenna":"Antenna A"},
                    {"id":"fm-99_3","band":"fm","mount":"/fm-99_3.mp3","device":"dx-r2","live":true,"multi":true,"listeners":1,"title":"99.3"},
                    {"id":"noaa","band":"noaa","mount":"/wx.mp3","device":"r2","live":false,"listeners":0,"title":""}
                  ],
                  "devices": {
                    "dx-r2": {"role":"fm-multi","busy":true},
                    "r2": {"role":"p25","preemptible":["p25","atc"]}
                  },
                  "icecast_ok": true,
                  "fm_mode": "multi"
                }
                """.trimIndent(),
            ),
        )

        val state = api.stackState()
        assertTrue(state.icecastOk)
        assertEquals("multi", state.fmMode)
        assertEquals(3, state.streams.size)
        assertTrue(state.streams[1].multi)
        assertEquals("/fm-99_3.mp3", state.streams[1].mount)
        assertEquals("fm-multi", state.devices["dx-r2"]?.role)
        assertEquals(listOf("p25", "atc"), state.devices["r2"]?.preemptible)
    }

    @Test
    fun atcPresetsParsesBackendPresets() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"presets":[{"label":"KCGI Tower","freq":"125.525","sub":"AM"}]}""",
            ),
        )
        val presets = api.atcPresets()
        assertEquals(1, presets.size)
        assertEquals("KCGI Tower", presets[0].label)
        assertEquals("125.525", presets[0].freq)
        assertEquals("AM", presets[0].sub)
    }

    @Test
    fun fmModeGetReturnsNullOn404() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        assertNull(api.fmMode())
    }

    @Test
    fun fmModeGetParsesStationsWhenDeployed() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "mode": "multi",
                  "fm_multi_active": "active",
                  "sdr_fm_active": "inactive",
                  "stations": [
                    {"mount":"/fm-100_7.mp3","label":"KGMO","freq":"100.7","listeners":1,"title":"Rock"}
                  ]
                }
                """.trimIndent(),
            ),
        )
        val state = api.fmMode()
        assertNotNull(state)
        assertEquals("multi", state?.mode)
        assertEquals(1, state?.stations?.size)
        assertEquals("/fm-100_7.mp3", state?.stations?.first()?.mount)
    }

    @Test
    fun setFmModeSendsJsonAndHandles404And403() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"mode":"multi"}"""))
        val ok = api.setFmMode("multi")
        assertTrue(ok.ok)
        assertEquals("multi", ok.mode)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/fm-mode", req.path)
        assertTrue(req.getHeader("Content-Type")?.startsWith("application/json") == true)
        assertTrue(req.body.readUtf8().contains("\"multi\""))

        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        val missing = api.setFmMode("multi")
        assertFalse(missing.ok)
        assertTrue(missing.error?.contains("not deployed", ignoreCase = true) == true)

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"admin required"}"""))
        var threwAdmin = false
        try {
            api.setFmMode("single")
        } catch (_: AdminRequiredException) {
            threwAdmin = true
        }
        assertTrue(threwAdmin)
    }

    @Test
    fun streamUrlsRespectServerDuckAndMounts() {
        assertEquals("https://icecast.rg2.io/fm.mp3", StreamUrls.fm(serverDuck = false))
        assertEquals("https://icecast.rg2.io/fm-duck.mp3", StreamUrls.fm(serverDuck = true))
        assertEquals("https://icecast.rg2.io/fm-99_3.mp3", StreamUrls.multiFm(mount = "/fm-99_3.mp3"))
        assertEquals("https://icecast.rg2.io/wx.mp3", StreamUrls.wx())
        assertEquals("https://icecast.rg2.io/ems.mp3", StreamUrls.emsAll())
        assertEquals("https://icecast.rg2.io/ems-filtered.mp3", StreamUrls.emsFiltered())
        assertEquals("https://icecast.rg2.io/scanner-atc.mp3", StreamUrls.atc())
    }
}
