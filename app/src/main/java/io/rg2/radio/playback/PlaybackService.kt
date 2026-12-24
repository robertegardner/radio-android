package io.rg2.radio.playback

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.rg2.radio.RadioApp
import io.rg2.radio.audio.DuckController
import io.rg2.radio.audio.StereoLevelTap
import io.rg2.radio.audio.TapRenderersFactory
import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.Band
import io.rg2.radio.data.Favorite
import io.rg2.radio.data.Favorites
import io.rg2.radio.data.LiveStreamBuffering
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.NowPlayingRepository
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.ScannerCatalog
import io.rg2.radio.data.Station
import io.rg2.radio.data.Stations
import io.rg2.radio.data.StreamUrls
import io.rg2.radio.data.TuneRequest
import io.rg2.radio.data.coverArtUrl
import io.rg2.radio.data.toFavorite
import io.rg2.radio.data.trackArtist
import io.rg2.radio.data.trackTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Background playback engine + Android Auto [MediaLibraryService].
 *
 * Tuned with [LiveStreamBuffering] for consolidated V2 Icecast burst sizes
 * (8 KB voice mounts, 64 KB FM mounts) and exposes the full V2 browse tree:
 *  - Live Radio (`/fm.mp3` or `/fm-duck.mp3` per DuckMode)
 *  - FM Stereo Duck (`/fm-duck.mp3`)
 *  - NOAA Weather (`/wx.mp3`)
 *  - Favorites (Cardinals presets)
 *  - Stations folder (scanned FM/AM + live Multi-FM mounts when active)
 *  - Scanner folder (`EMS All`, `EMS Filtered`, live ATC presets, recent P25 clips)
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var duck: DuckController

    private val container by lazy { (application as RadioApp).container }
    private val api: RadioApi by lazy { container.api }
    private val scannerApi by lazy { container.scannerApi }
    private val repo: NowPlayingRepository by lazy { container.nowPlayingRepository }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var reconnectAttempts = 0
    private var metadataJob: Job? = null
    private var stationsCache: Stations? = null
    private var lastTuned: Favorite? = null

    override fun onCreate() {
        super.onCreate()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                LiveStreamBuffering.MIN_BUFFER_MS,
                LiveStreamBuffering.MAX_BUFFER_MS,
                LiveStreamBuffering.BUFFER_FOR_PLAYBACK_MS,
                LiveStreamBuffering.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .build()

        player = ExoPlayer.Builder(this, TapRenderersFactory(this, StereoLevelTap(container.stereoLevels)))
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    OkHttpDataSource.Factory(container.httpClient),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(ReconnectListener())
        player.addListener(MetadataUpdater())
        container.audioSessionId.value = player.audioSessionId

        duck = DuckController(player, container, scope)
        session = MediaLibrarySession.Builder(this, LiveStreamPlayer(player), LibraryCallback()).build()
        refreshStations()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onDestroy() {
        duck.release()
        session.release()
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    private inner class ReconnectListener : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (generateSequence(error as Throwable?) { it.cause }
                    .any { it is io.rg2.radio.auth.SignInRequiredException }
            ) {
                container.authHint.value = "Sign in (Account tab) to listen away from home"
                Log.i(TAG, "stream needs sign-in; not reconnecting")
                return
            }
            if (reconnectAttempts >= LiveStreamBuffering.MAX_RECONNECTS) {
                Log.w(TAG, "giving up reconnect after $reconnectAttempts attempts", error)
                return
            }
            val attempt = ++reconnectAttempts
            val waitMs = LiveStreamBuffering.reconnectDelayMs(attempt)
            Log.i(TAG, "stream error (${error.errorCodeName}); reconnect #$attempt in ${waitMs}ms")
            scope.launch {
                delay(waitMs)
                player.prepare()
                player.play()
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) {
                reconnectAttempts = 0
                container.authHint.value = null
            }
        }
    }

    private inner class MetadataUpdater : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) startMetadataUpdates() else stopMetadataUpdates()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            val id = item?.mediaId
            if (isNonRadioMedia(id)) {
                stopMetadataUpdates()
            } else if (player.isPlaying) {
                startMetadataUpdates()
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            container.audioSessionId.value = audioSessionId
        }
    }

    private fun isNonRadioMedia(mediaId: String?): Boolean {
        if (mediaId == null) return false
        return mediaId.startsWith(SCANNER_PREFIX) ||
            mediaId.startsWith(ARCHIVE_PREFIX) ||
            mediaId.startsWith(MULTI_PREFIX) ||
            mediaId == WX_ID
    }

    private fun startMetadataUpdates() {
        if (metadataJob?.isActive == true) return
        if (isNonRadioMedia(player.currentMediaItem?.mediaId)) return
        metadataJob = scope.launch {
            repo.nowPlaying().collect { result ->
                val np = result.getOrNull() ?: return@collect
                val current = player.currentMediaItem ?: return@collect
                if (isNonRadioMedia(current.mediaId)) return@collect
                val updated = liveMetadata(np, current.mediaMetadata, resolveArtUrl(np))
                if (updated != current.mediaMetadata) {
                    player.replaceMediaItem(
                        player.currentMediaItemIndex,
                        current.buildUpon().setMediaMetadata(updated).build(),
                    )
                }
            }
        }
    }

    private suspend fun resolveArtUrl(np: NowPlaying): String? {
        np.coverArtUrl()?.let { return it }
        val artist = np.trackArtist() ?: return null
        val title = np.trackTitle() ?: return null
        return container.artworkRepository.artworkUrl(artist, title)
    }

    private fun stopMetadataUpdates() {
        metadataJob?.cancel()
        metadataJob = null
    }

    private fun liveMetadata(np: NowPlaying, base: MediaMetadata, artUrl: String?): MediaMetadata {
        val station = np.rds?.ps?.takeIf { it.isNotBlank() }
            ?: np.fcc?.call?.takeIf { it.isNotBlank() }
            ?: base.station?.toString()
            ?: base.title?.toString()
        val songTitle = np.trackTitle()
        val songArtist = np.trackArtist()

        val line1 = songTitle ?: station
        val line2 = songArtist
            ?: np.rds?.rt?.takeIf { it.isNotBlank() }
            ?: base.subtitle?.toString()

        return base.buildUpon()
            .setTitle(line1)
            .setArtist(line2)
            .setStation(station)
            .setArtworkUri(artUrl?.toUri())
            .build()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = when (parentId) {
            Favorites.ROOT_ID -> {
                val hint = container.authHint.value?.let { listOf(signInHintItem()) } ?: emptyList()
                val items = hint +
                    listOf(
                        liveRadioBrowseItem(),
                        fmDuckBrowseItem(),
                        wxBrowseItem(),
                    ) +
                    Favorites.SEED.map(::favoriteBrowseItem) +
                    listOf(
                        stationsFolderItem(),
                        scannerFolderItem(),
                    )
                Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            STATIONS_ID -> {
                val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                scope.launch {
                    try {
                        val fmMulti = runCatching { api.fmMode() }.getOrNull()
                        val multiItems = if (fmMulti?.mode == "multi") {
                            fmMulti.stations.map { st ->
                                playableItem(
                                    mediaId = MULTI_PREFIX + st.mount,
                                    title = st.label.ifBlank { st.freq.ifBlank { st.mount } },
                                    subtitle = st.title.ifBlank { "Multi-FM · ${st.mount}" },
                                )
                            }
                        } else {
                            emptyList()
                        }
                        val s = stations()
                        if (s == null && multiItems.isEmpty()) {
                            future.set(LibraryResult.ofError(SessionError.ERROR_IO))
                        } else {
                            val scannedItems = s?.let { (it.fm + it.am).map(::stationBrowseItem) }.orEmpty()
                            future.set(LibraryResult.ofItemList(ImmutableList.copyOf(multiItems + scannedItems), params))
                        }
                    } finally {
                        if (!future.isDone) future.set(LibraryResult.ofError(SessionError.ERROR_UNKNOWN))
                    }
                }
                future
            }
            SCANNER_ID -> {
                val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                scope.launch {
                    try {
                        val baseItems = listOf(
                            playableItem(SCANNER_EMS_ALL_ID, "EMS All (P25)", "Live /ems.mp3"),
                            playableItem(SCANNER_EMS_FILTERED_ID, "EMS Filtered", "Live /ems-filtered.mp3"),
                        )
                        val presets = runCatching { api.atcPresets() }.getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                            ?: ScannerCatalog.FALLBACK_ATC_PRESETS
                        val atcItems = presets.map { p ->
                            playableItem(
                                mediaId = "${SCANNER_PREFIX}atc:${p.freqWithUnit}",
                                title = "ATC · ${p.label}",
                                subtitle = "${p.freq} ${p.sub.ifBlank { "AM" }}",
                            )
                        }
                        val nowSec = System.currentTimeMillis() / 1000L
                        val clips = runCatching {
                            scannerApi.archiveCalls(fromSec = nowSec - 3600L, toSec = nowSec).calls
                        }.getOrNull().orEmpty().sortedByDescending { it.startTs }.take(8).map(::archiveBrowseItem)
                        future.set(LibraryResult.ofItemList(ImmutableList.copyOf(baseItems + atcItems + clips), params))
                    } finally {
                        if (!future.isDone) future.set(LibraryResult.ofError(SessionError.ERROR_UNKNOWN))
                    }
                }
                future
            }
            else -> Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val fav = Favorite.fromMediaId(mediaId)
            val item = when {
                fav != null -> favoriteBrowseItem(fav)
                mediaId == Favorites.LIVE_ID -> liveRadioBrowseItem()
                mediaId == LIVE_DUCK_ID -> fmDuckBrowseItem()
                mediaId == WX_ID -> wxBrowseItem()
                mediaId == SCANNER_EMS_ALL_ID -> playableItem(SCANNER_EMS_ALL_ID, "EMS All (P25)", "Live /ems.mp3")
                mediaId == SCANNER_EMS_FILTERED_ID -> playableItem(SCANNER_EMS_FILTERED_ID, "EMS Filtered", "Live /ems-filtered.mp3")
                else -> return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            }
            return Futures.immediateFuture(LibraryResult.ofItem(item, null))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val base = container.settings.streamBaseUrl
            val useServerDuck = container.settings.serverDuckEnabled
            val resolved = mediaItems.map { item ->
                val fav = Favorite.fromMediaId(item.mediaId)
                when {
                    fav != null -> {
                        tune(fav)
                        streamItem(fav, StreamUrls.fm(base, useServerDuck))
                    }
                    item.mediaId == LIVE_DUCK_ID ->
                        resolvedStreamItem(LIVE_DUCK_ID, StreamUrls.fm(base, serverDuck = true), "FM Stereo Duck", "Server stereo relay")
                    item.mediaId == WX_ID ->
                        resolvedStreamItem(WX_ID, StreamUrls.wx(base), "NOAA Weather", "NWR001 · /wx.mp3")
                    item.mediaId.startsWith(MULTI_PREFIX) -> {
                        val mount = item.mediaId.removePrefix(MULTI_PREFIX)
                        val title = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: mount
                        resolvedStreamItem(item.mediaId, StreamUrls.multiFm(base, mount), title, "Multi-FM")
                    }
                    item.mediaId == SCANNER_EMS_ALL_ID -> {
                        switchR2ToP25Async()
                        resolvedStreamItem(item.mediaId, StreamUrls.emsAll(base), "MOSWIN P25 · All", "Live /ems.mp3")
                    }
                    item.mediaId == SCANNER_EMS_FILTERED_ID -> {
                        switchR2ToP25Async()
                        resolvedStreamItem(item.mediaId, StreamUrls.emsFiltered(base), "MOSWIN P25 · Filtered", "Live /ems-filtered.mp3")
                    }
                    item.mediaId.startsWith("${SCANNER_PREFIX}atc:") && item.requestMetadata.mediaUri == null -> {
                        val freq = item.mediaId.removePrefix("${SCANNER_PREFIX}atc:")
                        tuneAtcAsync(freq)
                        resolvedStreamItem(
                            item.mediaId,
                            StreamUrls.atc(base),
                            item.mediaMetadata.title?.toString() ?: "ATC $freq",
                            freq,
                        )
                    }
                    item.mediaId.startsWith(ARCHIVE_PREFIX) && item.requestMetadata.mediaUri == null -> {
                        val id = item.mediaId.removePrefix(ARCHIVE_PREFIX).toLongOrNull()
                        if (id != null) {
                            resolvedStreamItem(
                                item.mediaId,
                                scannerApi.archiveClipUrl(id),
                                item.mediaMetadata.title?.toString() ?: "P25 Clip #$id",
                                "Archive clip",
                            )
                        } else {
                            item
                        }
                    }
                    item.mediaId.startsWith(SCANNER_PREFIX) || item.mediaId.startsWith(ARCHIVE_PREFIX) ->
                        scannerItem(item)
                    item.mediaId == Favorites.LIVE_ID ->
                        resolvedStreamItem(
                            Favorites.LIVE_ID,
                            StreamUrls.fm(base, useServerDuck),
                            if (useServerDuck) "FM Stereo Duck" else "Radio",
                            null,
                        )
                    item.localConfiguration != null -> item
                    else -> resolvedStreamItem(Favorites.LIVE_ID, StreamUrls.fm(base, useServerDuck), "Radio", null)
                }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    private fun switchR2ToP25Async() {
        scope.launch {
            runCatching {
                if (scannerApi.r2State().mode != "p25") scannerApi.selectP25()
            }
        }
    }

    private fun tuneAtcAsync(freq: String) {
        scope.launch {
            runCatching { scannerApi.tuneAtc(freq = freq, audioMode = "am") }
        }
    }

    private fun tune(fav: Favorite) {
        val antenna = if (isStationChange(fav)) bestCachedAntenna(fav) else null
        lastTuned = fav
        scope.launch {
            runCatching { api.tune(TuneRequest(freq = fav.freq, band = fav.band, antenna = antenna)) }
                .onSuccess { resp ->
                    if (resp.ok) Log.i(TAG, "tuned ${fav.label}" + (antenna?.let { " on $it" } ?: ""))
                    else Log.w(TAG, "tune ${fav.label} rejected: ${resp.error}")
                }
                .onFailure {
                    Log.w(TAG, "tune ${fav.label} failed", it)
                    if (it is io.rg2.radio.data.AdminRequiredException ||
                        it is io.rg2.radio.auth.SignInRequiredException
                    ) container.actionMessage.value = it.message
                }
            refreshStations()
        }
    }

    private fun isStationChange(fav: Favorite): Boolean {
        val last = lastTuned ?: return true
        return last.band != fav.band || abs(last.freq - fav.freq) >= freqEpsilon(fav.band)
    }

    private fun bestCachedAntenna(fav: Favorite): String? {
        val s = stationsCache ?: return null
        val list = if (fav.band == Band.AM) s.am else s.fm
        return list.firstOrNull { abs(it.tuneFreq - fav.freq) < freqEpsilon(fav.band) }?.antenna
    }

    private fun freqEpsilon(band: Band): Double = if (band == Band.AM) 0.5 else 0.05

    private fun refreshStations() {
        scope.launch { runCatching { api.stations() }.onSuccess { stationsCache = it } }
    }

    private suspend fun stations(): Stations? =
        runCatching { api.stations() }.getOrNull()?.also { stationsCache = it } ?: stationsCache

    private fun signInHintItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId("auth:sign-in-hint")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Sign in on your phone")
                    .setSubtitle("Needed to listen away from home")
                    .setIsBrowsable(false)
                    .setIsPlayable(false)
                    .build(),
            )
            .build()

    private fun rootItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(Favorites.ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("RG2 Radio")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                    .build(),
            )
            .build()

    private fun liveRadioBrowseItem(): MediaItem =
        playableItem(Favorites.LIVE_ID, "Live Radio", "Current tuning")

    private fun fmDuckBrowseItem(): MediaItem =
        playableItem(LIVE_DUCK_ID, "FM Stereo Duck", "Server talk-ducked /fm-duck.mp3")

    private fun wxBrowseItem(): MediaItem =
        playableItem(WX_ID, "NOAA Weather", "NWR001 · /wx.mp3")

    private fun favoriteBrowseItem(fav: Favorite): MediaItem =
        MediaItem.Builder()
            .setMediaId(fav.mediaId)
            .setMediaMetadata(stationMetadata(fav))
            .build()

    private fun stationsFolderItem(): MediaItem = folderItem(STATIONS_ID, "Stations")

    private fun scannerFolderItem(): MediaItem = folderItem(SCANNER_ID, "Scanner & ATC")

    private fun folderItem(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                    .build(),
            )
            .build()

    private fun playableItem(mediaId: String, title: String, subtitle: String?): MediaItem =
        MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setStation(title)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .build(),
            )
            .build()

    private fun archiveBrowseItem(call: P25ArchiveCall): MediaItem =
        playableItem(
            mediaId = ARCHIVE_PREFIX + call.id,
            title = call.displayLabel,
            subtitle = call.transcript?.takeIf { it.isNotBlank() } ?: "%.1fs clip".format(call.duration),
        )

    private fun stationBrowseItem(station: Station): MediaItem {
        val fav = station.toFavorite()
        val detail = listOfNotNull(
            fav.sublabel.takeIf { it.isNotBlank() },
            station.snrDb?.let { "%.0f dB".format(it) },
        ).joinToString(" · ")
        return MediaItem.Builder()
            .setMediaId(fav.mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(fav.label)
                    .setSubtitle(detail.takeIf { it.isNotBlank() })
                    .setStation(fav.label)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .build(),
            )
            .build()
    }

    private fun scannerItem(item: MediaItem): MediaItem {
        val uri = item.requestMetadata.mediaUri ?: return item
        return item.buildUpon().setUri(uri).build()
    }

    private fun resolvedStreamItem(
        mediaId: String,
        url: String,
        title: String,
        subtitle: String?,
    ): MediaItem =
        MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setStation(title)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .build(),
            )
            .build()

    private fun streamItem(fav: Favorite, url: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(fav.mediaId)
            .setUri(url)
            .setMediaMetadata(stationMetadata(fav))
            .build()

    private fun stationMetadata(fav: Favorite): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(fav.label)
            .setSubtitle(fav.sublabel)
            .setStation(fav.label)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .build()

    companion object {
        private const val TAG = "PlaybackService"

        const val SCANNER_PREFIX = "scanner:"
        const val ARCHIVE_PREFIX = "archive:"
        const val MULTI_PREFIX = "multi:"
        const val LIVE_DUCK_ID = "live_duck"
        const val WX_ID = "wx"
        const val STATIONS_ID = "stations"
        const val SCANNER_ID = "scanner_folder"
        const val SCANNER_EMS_ALL_ID = "scanner:ems:all"
        const val SCANNER_EMS_FILTERED_ID = "scanner:ems:filtered"
    }
}
