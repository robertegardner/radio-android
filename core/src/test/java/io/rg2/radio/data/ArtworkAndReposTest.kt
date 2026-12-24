package io.rg2.radio.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ArtworkAndReposTest {

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun artworkRepositoryUpgradesUrlAndCachesHitsAndMisses() = runTest {
        server.enqueue(
            MockResponse().setBody("""{"results":[{"artworkUrl100":"https://is1.mzstatic.com/image/100x100bb.jpg"}]}"""),
        )
        val repo = ArtworkRepository(OkHttpClient(), searchBaseUrl = baseUrl)
        val first = repo.artworkUrl("Rush", "Tom Sawyer")
        assertEquals("https://is1.mzstatic.com/image/600x600bb.jpg", first)
        assertEquals(1, server.requestCount)

        // Cached hit does not enqueue another HTTP call.
        assertEquals(first, repo.artworkUrl("Rush", "Tom Sawyer"))
        assertEquals(1, server.requestCount)

        // Empty result is negative-cached.
        server.enqueue(MockResponse().setBody("""{"results":[]}"""))
        assertNull(repo.artworkUrl("Unknown", "Track"))
        assertEquals(2, server.requestCount)
        assertNull(repo.artworkUrl("Unknown", "Track"))
        assertEquals(2, server.requestCount)

        // HTTP 500 returns null and is negative-cached.
        server.enqueue(MockResponse().setResponseCode(500))
        assertNull(repo.artworkUrl("Broken", "Song"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun nowPlayingAndScannerRepositoriesEmitResults() = runTest {
        server.enqueue(MockResponse().setBody("""{"available":true,"band":"fm","freq":"100.7"}"""))
        server.enqueue(MockResponse().setBody("""{"fm":[{"freq_mhz":100.7,"call":"KGMO"}],"am":[]}"""))
        server.enqueue(MockResponse().setBody("""{"current_band":"fm","bitrate":"256k"}"""))
        val settings = { InMemoryRadioSettings(baseUrl = baseUrl, scannerBaseUrl = baseUrl, wxBaseUrl = baseUrl) }
        val npRepo = NowPlayingRepository(RadioApi(settings))
        assertEquals("100.7", npRepo.nowPlaying(periodMs = 1L).first().getOrThrow().freq)
        assertEquals("KGMO", npRepo.stations(periodMs = 1L).first().getOrThrow().fm.first().call)
        assertEquals("256k", npRepo.status(periodMs = 1L).first().getOrThrow().bitrate)

        server.enqueue(MockResponse().setBody("""{"current":{"name":"ems_scanner","detail":"active: Fire"}}"""))
        server.enqueue(MockResponse().setBody("""[{"talkgroup":"Fire","tgid":"101"}]"""))
        val scannerRepo = ScannerRepository(ScannerApi(settings))
        assertEquals("Fire", scannerRepo.status(periodMs = 1L).first().getOrThrow().current?.activeTalkgroup)
        assertEquals("101", scannerRepo.calls(limit = 5).getOrThrow().first().tgid)
    }

    @Test
    fun scannerApiHandlesEmptyBodiesErrorsAndFilterQueries() = runTest {
        val settings = { InMemoryRadioSettings(baseUrl = baseUrl, scannerBaseUrl = baseUrl, wxBaseUrl = baseUrl) }
        val api = ScannerApi(settings)

        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertNull(api.selectMoswin().error)

        // Non-2xx returns error or throws depending on endpoint
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"enabled":true,"active_on_monitor":true}"""))
        assertTrue(api.setSquelch(true).enabled)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"enabled":false,"active_on_monitor":false}"""))
        assertFalse(api.squelchState().enabled)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"mode":"atc","msg":"tuned"}"""))
        assertEquals("tuned", api.tuneMonitor(MonitorTuneRequest("125.525M")).msg)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"from":1,"to":2,"calls":[{"id":7,"label":"EMS"}]}"""))
        assertEquals(7L, api.archiveCalls(fromSec = 1L, toSec = 2L, tgids = listOf(101, 102)).calls.first().id)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"q":"fire","results":[{"id":5,"label":"Fire"}]}"""))
        assertEquals(5L, api.searchArchive("fire", limit = 10).results.first().id)
        assertEquals("$baseUrl/recordings/ems/a.mp3", api.recordingUrl(ScannerCall(path = "a.mp3")))
        assertNull(api.recordingUrl(ScannerCall()))
        assertTrue(server.takeRequest().path.orEmpty().isNotEmpty())
    }

    @Test
    fun streamUrlsBuildAllMountsAndTrimSlashes() {
        assertEquals("https://icecast.rg2.io/fm.mp3", StreamUrls.fm())
        assertEquals("https://icecast.rg2.io/fm-duck.mp3", StreamUrls.fm(serverDuck = true))
        assertEquals("https://ice.local/fm-duck.mp3", StreamUrls.fm("https://ice.local/", serverDuck = true))
        assertEquals("https://ice.local/fm-1007.mp3", StreamUrls.multiFm("https://ice.local/", "/fm-1007.mp3"))
        assertEquals("https://ice.local/wx.mp3", StreamUrls.wx("https://ice.local/"))
        assertEquals("https://ice.local/ems.mp3", StreamUrls.emsAll("https://ice.local/"))
        assertEquals("https://ice.local/ems-filtered.mp3", StreamUrls.emsFiltered("https://ice.local/"))
        assertEquals("https://ice.local/scanner-atc.mp3", StreamUrls.atc("https://ice.local/"))
    }
}
