package io.rg2.radio.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtosAndModelsTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    @Test
    fun nowPlayingAndTrackHelpersResolveFallbacks() {
        val np = json.decodeFromString(
            NowPlaying.serializer(),
            """
            {
              "available": true,
              "band": "fm",
              "freq": "100.7",
              "mode": "lyrics",
              "subchannel": 0,
              "hd": false,
              "hd_locked": false,
              "hd_probing": false,
              "hd_unavailable": true,
              "stereo": true,
              "pilot": true,
              "pilot_rms": 0.14,
              "pilot_blend": 0.95,
              "antenna": "Antenna A",
              "fcc": {"call": "KGMO", "city": "Cape Girardeau", "state": "MO"},
              "rds": {"ps": "KGMO", "rt": "Classic Rock", "artist": "RdsArtist", "title": "RdsTitle", "pi": "1234", "prog_type": "Rock", "freq_mhz": "100.7", "last_update": 10.0, "started_at": 1.0},
              "caption": {"text": "Base hit!", "age_s": 0.5, "updated": 12.0},
              "lyrics": {"index": 0, "lines": [{"text": "Hello", "time_ms": 1000}], "song": {"artist": "LyricsArtist", "title": "LyricsTitle", "art_url": "https://img/lyrics.jpg"}},
              "track": {"artist": "TrackArtist", "title": "TrackTitle", "album": "Album", "art_url": "https://img/track.jpg", "duration": 210.0, "source": "acoustid", "score": 0.91, "matched_at": 50.0}
            }
            """.trimIndent(),
        )
        assertTrue(np.available)
        assertEquals(Band.FM, np.band)
        assertEquals("TrackTitle", np.trackTitle())
        assertEquals("TrackArtist", np.trackArtist())
        assertEquals("https://img/track.jpg", np.coverArtUrl())
        assertEquals("KGMO", np.fcc?.call)
        assertEquals("Cape Girardeau", np.fcc?.city)
        assertEquals("MO", np.fcc?.state)
        assertEquals("Classic Rock", np.rds?.rt)
        assertEquals("Base hit!", np.caption?.text)
        assertEquals(1, np.lyrics?.lines?.size)
        assertEquals("Hello", np.lyrics?.lines?.first()?.text)
        assertEquals(1000L, np.lyrics?.lines?.first()?.timeMs)
        assertEquals("Album", np.track?.album)
        assertEquals("acoustid", np.track?.source)
        assertEquals(0.95, np.pilotBlend)

        // Fallback to lyrics.song when track is null
        val lyricsOnly = np.copy(track = null)
        assertEquals("LyricsTitle", lyricsOnly.trackTitle())
        assertEquals("LyricsArtist", lyricsOnly.trackArtist())
        assertEquals("https://img/lyrics.jpg", lyricsOnly.coverArtUrl())

        // Fallback to rds when both track and lyrics are null
        val rdsOnly = np.copy(track = null, lyrics = null)
        assertEquals("RdsTitle", rdsOnly.trackTitle())
        assertEquals("RdsArtist", rdsOnly.trackArtist())
        assertNull(rdsOnly.coverArtUrl())

        // Blank/empty values collapse to null
        val blank = NowPlaying(
            track = Song(title = " ", artist = "", artUrl = ""),
            lyrics = Lyrics(song = Song(title = "", artist = " ", artUrl = " ")),
            rds = Rds(title = " ", artist = ""),
        )
        assertNull(blank.trackTitle())
        assertNull(blank.trackArtist())
        assertNull(blank.coverArtUrl())
    }

    @Test
    fun stationAndRadioRequestsSerializeProperly() {
        val fm = Station(call = "KGMO", city = "Cape Girardeau", state = "MO", freqMhz = 100.7, snrDb = 24.5, antenna = "Antenna A", byAntenna = mapOf("A" to 24.5))
        val am = Station(call = "KMOX", freqKhz = 1120, label = "News Radio", city = "St. Louis", state = "MO", powerDb = -10.0)
        assertEquals(Band.FM, fm.band)
        assertEquals(100.7, fm.tuneFreq, 0.001)
        assertEquals(Band.AM, am.band)
        assertEquals(1120.0, am.tuneFreq, 0.001)
        assertEquals(0.0, Station().tuneFreq, 0.001)

        val stations = Stations(fm = listOf(fm), am = listOf(am), fmScannedAt = "t1", amScannedAt = "t2")
        val encodedStations = json.encodeToString(Stations.serializer(), stations)
        val decodedStations = json.decodeFromString(Stations.serializer(), encodedStations)
        assertEquals(1, decodedStations.fm.size)
        assertEquals("A", Antennas.shortLabel("Antenna A"))
        assertEquals("HF+", Antennas.shortLabel(Antennas.HF_PLUS))

        val tuneJson = json.encodeToString(TuneRequest.serializer(), TuneRequest(100.7, Band.FM, stereo = true, antenna = "Antenna A"))
        assertTrue(tuneJson.contains("\"band\":\"fm\""))
        assertEquals(true, json.decodeFromString(TuneResponse.serializer(), """{"ok":true}""").ok)
        assertEquals(false, json.decodeFromString(StereoRequest.serializer(), json.encodeToString(StereoRequest.serializer(), StereoRequest(false))).stereo)
        assertEquals("Antenna B", json.decodeFromString(AntennaRequest.serializer(), json.encodeToString(AntennaRequest.serializer(), AntennaRequest("Antenna B"))).antenna)
        assertEquals("256k", json.decodeFromString(BitrateRequest.serializer(), json.encodeToString(BitrateRequest.serializer(), BitrateRequest("256k"))).bitrate)

        val status = json.decodeFromString(Status.serializer(), """{"current_band":"am","current_freq":"1120","bitrate":"128k","status":"active"}""")
        assertEquals(Band.AM, status.currentBand)
        assertEquals("1120", status.currentFreq)
        assertEquals("128k", status.bitrate)
        assertEquals("active", status.status)
    }

    @Test
    fun stackStateAtcPresetAndFmModeDtosWork() {
        val stack = StackState(
            streams = listOf(StackStream(id = "fm", band = "fm", mount = "/fm.mp3", device = "r2", live = true, listeners = 3, title = "KGMO", freq = "100.7", antenna = "Antenna A", multi = false)),
            devices = mapOf("r2" to StackDevice(role = "fm", busy = true, preemptible = listOf("atc"))),
            icecastOk = true,
            fmMode = "multi",
        )
        assertTrue(stack.icecastOk)
        assertEquals(1, stack.streams.size)
        assertTrue(stack.devices["r2"]?.busy == true)

        assertEquals("125.525M", AtcPreset("Tower", "125.525", "AM").freqWithUnit)
        assertEquals("125.525M", AtcPreset("Tower", "125.525M", "AM").freqWithUnit)
        assertEquals("7100k", AtcPreset("HF", "7100k", "USB").freqWithUnit)

        val atcResp = AtcPresetsResponse(presets = listOf(AtcPreset("KCGI", "125.525")))
        assertEquals(1, json.decodeFromString(AtcPresetsResponse.serializer(), json.encodeToString(AtcPresetsResponse.serializer(), atcResp)).presets.size)

        val fmMode = FmModeState(
            mode = "multi",
            stations = listOf(FmMultiStation(mount = "fm-1007.mp3", label = "KGMO", freq = "100.7", listeners = 2, title = "Rock")),
            fmMultiActive = "fm-1007.mp3",
            sdrFmActive = null,
        )
        val decodedFm = json.decodeFromString(FmModeState.serializer(), json.encodeToString(FmModeState.serializer(), fmMode))
        assertEquals("multi", decodedFm.mode)
        assertEquals("fm-1007.mp3", decodedFm.stations.first().mount)
        assertEquals("multi", FmModeRequest("multi").mode)
        assertTrue(FmModeResponse(ok = true, mode = "single").ok)
    }

    @Test
    fun scannerModelsAndDisplayLabelsWork() {
        assertEquals("TG 101", ScannerJob(name = "ems_scanner", detail = "active: TG 101").activeTalkgroup)
        assertNull(ScannerJob(name = "ems_scanner", detail = "monitoring control channel").activeTalkgroup)
        assertNull(ScannerJob().activeTalkgroup)

        val status = ScannerStatus(
            current = ScannerJob(name = ScannerCatalog.JOB_MOSWIN, detail = "active: Fire"),
            sdrOwner = "scanner",
            upcomingPasses = listOf(SatPass(satellite = "NOAA 19", freqMhz = 137.1, aos = "a", los = "b", maxEl = 54.0)),
        )
        val decodedStatus = json.decodeFromString(ScannerStatus.serializer(), json.encodeToString(ScannerStatus.serializer(), status))
        assertEquals("Fire", decodedStatus.current?.activeTalkgroup)
        assertEquals("NOAA 19", decodedStatus.upcomingPasses.first().satellite)

        val tune = MonitorTuneRequest(freq = "125.525M", label = "KCGI", audioSquelch = true)
        assertEquals("am", tune.mode)
        assertEquals(40, tune.gain)
        assertTrue(tune.audioSquelch)
        assertTrue(SquelchRequest(true).enabled)
        val sqState = SquelchState(enabled = true, activeOnMonitor = false)
        assertFalse(sqState.activeOnMonitor)
        assertEquals("ok", ScannerControlResponse(msg = "ok").msg)

        val r2 = R2State(mode = "atc", unit = "r2", latched = true, holdUntil = 100.0, returnsAt = 200.0)
        assertTrue(r2.latched)
        val r2Req = R2ModeRequest(mode = "atc", freq = "125.525M", latch = true, holdUntil = 123.0)
        assertEquals("am", r2Req.audioMode)

        assertEquals("Cape PD", P25ArchiveCall(id = 1, label = "Cape PD", talkgroup = "PD", tgid = 101).displayLabel)
        assertEquals("PD", P25ArchiveCall(id = 2, label = " ", talkgroup = "PD", tgid = 101).displayLabel)
        assertEquals("TG 101", P25ArchiveCall(id = 3, label = "", talkgroup = "", tgid = 101).displayLabel)
        assertEquals("Unknown talkgroup", P25ArchiveCall(id = 4).displayLabel)

        val filter = P25FilterState(
            default = "mute",
            tg = mapOf("101" to "play"),
            updated = 99.0,
            talkgroups = listOf(P25FilterTalkgroup(tgid = 101, label = "PD", group = "Law", lastHeard = 10.0, calls24h = 5, state = "play")),
        )
        assertEquals(1, json.decodeFromString(P25FilterState.serializer(), json.encodeToString(P25FilterState.serializer(), filter)).talkgroups.size)
        assertEquals("play", P25FilterUpdateRequest("play", mapOf("101" to "mute")).default)
        assertEquals(1, P25ArchiveCallsResponse(calls = listOf(P25ArchiveCall(id = 1))).calls.size)
        assertEquals("fire", P25ArchiveSearchResponse(q = "fire", results = listOf(P25ArchiveCall(id = 1))).q)
        assertEquals("call.mp3", ScannerCall(ts = "t", talkgroup = "tg", tgid = "1", radio = "r", filename = "call.mp3", path = "/p", sizeKb = 12, transcript = "hi").filename)
        assertEquals(2, ScannerCatalog.EMS_FEEDS.size)
        assertTrue(ScannerCatalog.PRESETS.isNotEmpty())
        assertEquals(6, ScannerCatalog.FALLBACK_ATC_PRESETS.size)
    }

    @Test
    fun favoritesParsingFormattingAndStationBridgeWork() {
        val kmox = Favorites.SEED.first()
        assertEquals("fav/AM/1120.0", kmox.mediaId)
        assertEquals(kmox, Favorite.fromMediaId(kmox.mediaId))
        assertEquals(kmox, Favorites.byMediaId(kmox.mediaId))

        val fmParsed = Favorite.fromMediaId("fav/FM/99.5")
        assertNotNull(fmParsed)
        assertEquals(Band.FM, fmParsed?.band)
        assertEquals("99.5 FM", fmParsed?.label)

        val amParsed = Favorite.fromMediaId("fav/AM/640")
        assertNotNull(amParsed)
        assertEquals(Band.AM, amParsed?.band)
        assertEquals("640 AM", amParsed?.label)

        // Invalid / out-of-band IDs return null
        assertNull(Favorite.fromMediaId(null))
        assertNull(Favorite.fromMediaId("live"))
        assertNull(Favorite.fromMediaId("fav/FM"))
        assertNull(Favorite.fromMediaId("fav/FM/1/2"))
        assertNull(Favorite.fromMediaId("fav/SW/9.5"))
        assertNull(Favorite.fromMediaId("fav/FM/abc"))
        assertNull(Favorite.fromMediaId("fav/FM/200.0"))
        assertNull(Favorite.fromMediaId("fav/AM/50.0"))

        assertEquals("1120", Favorite.formatFreq(Band.AM, 1120.0))
        assertEquals("100.7", Favorite.formatFreq(Band.FM, 100.7))

        val withCall = Station(call = "KGMO", freqMhz = 100.7, city = "Cape", state = "MO").toFavorite()
        assertEquals("KGMO 100.7", withCall.label)
        assertEquals("Cape, MO", withCall.sublabel)

        val withLabel = Station(label = "Local Rock", freqMhz = 98.1, city = " ", state = "IL").toFavorite()
        assertEquals("Local Rock", withLabel.label)
        assertEquals("IL", withLabel.sublabel)

        val fallback = Station(freqKhz = 880).toFavorite()
        assertEquals("880 AM", fallback.label)
        assertEquals("", fallback.sublabel)
    }
}
