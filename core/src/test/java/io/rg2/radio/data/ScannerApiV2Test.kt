package io.rg2.radio.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ScannerApiV2Test {
    private lateinit var server: MockWebServer
    private lateinit var api: ScannerApi
    private lateinit var base: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        base = server.url("/").toString().trimEnd('/')
        api = ScannerApi({ InMemoryRadioSettings(scannerBaseUrl = base) })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun catalogUsesLiveV2IcecastMounts() {
        assertEquals("https://icecast.rg2.io/ems.mp3", ScannerCatalog.MOSWIN_ALL_URL)
        assertEquals("https://icecast.rg2.io/ems-filtered.mp3", ScannerCatalog.MOSWIN_FILTERED_URL)
        assertEquals("https://icecast.rg2.io/scanner-atc.mp3", ScannerCatalog.ATC_URL)
        assertEquals("https://icecast.rg2.io/wx.mp3", ScannerCatalog.WX_URL)
        assertEquals(2, ScannerCatalog.EMS_FEEDS.size)
        assertEquals(ScannerCatalog.MOSWIN_FILTERED_URL, ScannerCatalog.EMS_FEEDS[1].url)
    }

    @Test
    fun r2StateParsesLatchedAndReturnsAt() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"mode":"atc","unit":"monitor.service","latched":false,"hold_until":null,"returns_at":1700001800.5}""",
            ),
        )
        val st = api.r2State()
        assertEquals("atc", st.mode)
        assertEquals("monitor.service", st.unit)
        assertFalse(st.latched)
        assertNull(st.holdUntil)
        assertEquals(1700001800.5, st.returnsAt ?: 0.0, 0.01)
    }

    @Test
    fun selectP25AndTuneAtcPostValidJsonToR2Mode() = runTest {
        server.enqueue(MockResponse().setBody("""{"mode":"p25","msg":"switching R2 -> p25"}"""))
        val p25Resp = api.selectP25(latch = true)
        assertNull(p25Resp.error)
        val req1 = server.takeRequest()
        assertEquals("/api/r2/mode", req1.path)
        assertTrue(req1.getHeader("Content-Type")?.startsWith("application/json") == true)
        val body1 = req1.body.readUtf8()
        assertTrue(body1.contains("\"mode\":\"p25\""))
        assertTrue(body1.contains("\"latch\":true"))

        server.enqueue(MockResponse().setBody("""{"mode":"atc","msg":"switching R2 -> atc"}"""))
        val atcResp = api.tuneAtc(freq = "125.525M", audioMode = "am", squelch = 30.0, latch = false)
        assertNull(atcResp.error)
        val req2 = server.takeRequest()
        assertEquals("/api/r2/mode", req2.path)
        val body2 = req2.body.readUtf8()
        assertTrue(body2.contains("\"freq\":\"125.525M\""))
        assertTrue(body2.contains("\"audio_mode\":\"am\""))
    }

    @Test
    fun selectMoswinSendsValidJsonObject() = runTest {
        server.enqueue(MockResponse().setBody("""{}"""))
        api.selectMoswin()
        val req = server.takeRequest()
        assertEquals("/api/r2/mode", req.path)
        assertTrue(req.getHeader("Content-Type")?.startsWith("application/json") == true)
        assertTrue(req.body.readUtf8().startsWith("{"))
    }

    @Test
    fun archiveCallsSearchAndClipUrl() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "from": 100.0,
                  "to": 200.0,
                  "calls": [
                    {"id":42,"start_ts":150.0,"end_ts":155.0,"duration":5.0,"tgid":101,"talkgroup":"Cape PD","label":"Cape Police Dispatch","label_source":"override","radio":"12345","transcript":"Respond to Broadway"}
                  ]
                }
                """.trimIndent(),
            ),
        )
        val callsResp = api.archiveCalls(fromSec = 100, toSec = 200, tgids = listOf(101))
        val callsReq = server.takeRequest()
        assertTrue(callsReq.path?.startsWith("/api/archive/calls?") == true)
        assertEquals(1, callsResp.calls.size)
        assertEquals(42L, callsResp.calls[0].id)
        assertEquals("Cape Police Dispatch", callsResp.calls[0].displayLabel)
        assertEquals("Respond to Broadway", callsResp.calls[0].transcript)
        assertEquals("$base/api/archive/clip/42", api.archiveClipUrl(42L))

        server.enqueue(MockResponse().setBody("""{"q":"broadway","results":[{"id":42,"duration":5.0,"transcript":"Respond to Broadway"}]}"""))
        val search = api.searchArchive("broadway", limit = 25)
        assertEquals(1, search.results.size)
        val searchReq = server.takeRequest()
        assertTrue(searchReq.path?.contains("q=broadway") == true)
    }

    @Test
    fun filterGetAndUpdateHandleAdmin403() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "default": "play",
                  "tg": {"101": "mute"},
                  "updated": 1700000000.0,
                  "talkgroups": [
                    {"tgid":101,"label":"Cape PD","group":"Law","last_heard":1700000010.0,"calls_24h":12,"state":"mute"}
                  ]
                }
                """.trimIndent(),
            ),
        )
        val f = api.filterState()
        assertEquals("play", f.default)
        assertEquals("mute", f.tg["101"])
        assertEquals(1, f.talkgroups.size)

        server.enqueue(MockResponse().setBody("""{"default":"mute","tg":{"101":"play"},"updated":1700000020.0}"""))
        val updated = api.updateFilter("mute", mapOf("101" to "play"))
        assertEquals("mute", updated.default)
        assertEquals("play", updated.tg["101"])

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"admin required"}"""))
        var threwAdmin = false
        try {
            api.updateFilter("play", emptyMap())
        } catch (_: AdminRequiredException) {
            threwAdmin = true
        }
        assertTrue(threwAdmin)
    }
}
