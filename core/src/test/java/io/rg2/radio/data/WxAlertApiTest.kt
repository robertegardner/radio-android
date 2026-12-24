package io.rg2.radio.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WxAlertApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: WxAlertApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = WxAlertApi({ InMemoryRadioSettings(wxBaseUrl = base) })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parsesActiveSameAlert() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "active": {
                    "event_code": "SVR",
                    "event": "Severe Thunderstorm Warning",
                    "org": "WXR",
                    "areas": ["029031"],
                    "tier": "severe",
                    "category": "thunderstorm",
                    "priority": true,
                    "issued": "3581800",
                    "station": "KPAH",
                    "ts": 1700000000,
                    "expires": 1700003600
                  },
                  "recent": [],
                  "decoder": true,
                  "updated": 1700000010
                }
                """.trimIndent(),
            ),
        )
        val st = api.alertState()
        assertTrue(st.decoder)
        assertNotNull(st.active)
        assertEquals("SVR", st.active?.eventCode)
        assertEquals("Severe Thunderstorm Warning", st.active?.event)
        assertTrue(st.active?.priority == true)
        assertEquals("severe", st.active?.tier)
    }

    @Test
    fun parsesIdleNullAlert() = runTest {
        server.enqueue(MockResponse().setBody("""{"active":null,"recent":[],"decoder":false,"updated":0}"""))
        val st = api.alertState()
        assertNull(st.active)
        assertEquals(0, st.recent.size)
    }
}
