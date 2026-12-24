package io.rg2.radio.wear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.Favorite
import io.rg2.radio.data.FmModeState
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.NowPlayingRepository
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.P25FilterState
import io.rg2.radio.data.R2State
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.RadioSettings
import io.rg2.radio.data.ScannerApi
import io.rg2.radio.data.ScannerCatalog
import io.rg2.radio.data.ScannerRepository
import io.rg2.radio.data.Station
import io.rg2.radio.data.StreamUrls
import io.rg2.radio.data.WxAlertApi
import io.rg2.radio.data.WxAlertRepository
import io.rg2.radio.data.WxAlertState
import io.rg2.radio.wear.WearApp
import io.rg2.radio.wear.playback.WearPlaybackService
import io.rg2.radio.wear.tile.RadioWearTileService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WearSection(val label: String) {
    RADIO("Radio"),
    SCANNER("Scanner"),
    WEATHER("Weather"),
}

data class WearUiState(
    val section: WearSection = WearSection.RADIO,
    val busy: Boolean = false,
    val message: String = "",
    val activeMediaId: String? = null,
    val serverDuckEnabled: Boolean = false,
    val stations: List<Station> = emptyList(),
    val fmMode: FmModeState? = null,
    val atcPresets: List<AtcPreset> = ScannerCatalog.FALLBACK_ATC_PRESETS,
    val recentCalls: List<P25ArchiveCall> = emptyList(),
    val filterState: P25FilterState? = null,
)

sealed interface WearPlayback {
    data class PlayFavorite(val favorite: Favorite) : WearPlayback
    data class PlayDirect(val mediaId: String, val title: String) : WearPlayback
    data class PlayStream(val mediaId: String, val url: String, val title: String) : WearPlayback
}

/**
 * Drives the standalone Wear OS app with battery-smart single-domain polling:
 *  - `nowPlaying` polls only when [WearSection.RADIO] is active.
 *  - `r2State` polls only when [WearSection.SCANNER] is active.
 *  - `wxAlert` polls slowly (`60s`) so severe weather alerts stay visible.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WearViewModel(
    private val api: RadioApi,
    private val scannerApi: ScannerApi,
    private val wxAlertApi: WxAlertApi,
    private val settingsProvider: () -> RadioSettings,
    private val onPersistServerDuck: (Boolean) -> Unit,
    private val onWxAlertChanged: (String?) -> Unit = {},
    private val nowPlayingRepo: NowPlayingRepository = NowPlayingRepository(api),
    private val wxAlertRepo: WxAlertRepository = WxAlertRepository(wxAlertApi),
    private val pollIntervalMs: Long = POLL_MS,
    private val wxPollIntervalMs: Long = WxAlertRepository.POLL_PERIOD_MS,
    private val modePollWaitMs: Long = 700L,
    private val modePollMaxAttempts: Int = 20,
    private val bufferDelayMs: Long = 2_000L,
) : ViewModel() {

    private val _ui = MutableStateFlow(
        WearUiState(serverDuckEnabled = settingsProvider().serverDuckEnabled),
    )
    val ui: StateFlow<WearUiState> = _ui.asStateFlow()

    private val _activeSection = MutableStateFlow(WearSection.RADIO)

    private val playbackChannel = Channel<WearPlayback>(Channel.BUFFERED)
    val playback: Flow<WearPlayback> = playbackChannel.receiveAsFlow()

    val nowPlaying: StateFlow<NowPlaying?> =
        _activeSection
            .flatMapLatest { sec ->
                if (sec == WearSection.RADIO) nowPlayingRepo.nowPlaying(pollIntervalMs)
                else flowOf()
            }
            .runningFold<Result<NowPlaying>, NowPlaying?>(null) { last, r -> r.getOrNull() ?: last }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    val r2State: StateFlow<R2State?> =
        _activeSection
            .flatMapLatest { sec ->
                if (sec == WearSection.SCANNER) {
                    kotlinx.coroutines.flow.flow {
                        while (true) {
                            emit(runCatching { scannerApi.r2State() })
                            delay(SCANNER_POLL_MS)
                        }
                    }
                } else {
                    flowOf()
                }
            }
            .runningFold<Result<R2State>, R2State?>(null) { last, r -> r.getOrNull() ?: last }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    val wxAlert: StateFlow<WxAlertState?> =
        wxAlertRepo.alertState(wxPollIntervalMs)
            .runningFold<Result<WxAlertState>, WxAlertState?>(null) { last, r ->
                val next = r.getOrNull() ?: last
                onWxAlertChanged(next?.active?.event?.takeIf { it.isNotBlank() })
                next
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    fun selectSection(section: WearSection) {
        _activeSection.value = section
        _ui.update { it.copy(section = section, message = "") }
        when (section) {
            WearSection.RADIO -> refreshStackAndFmMode()
            WearSection.SCANNER -> {
                loadAtcPresets()
                loadRecentCalls()
                loadP25Filter()
            }
            WearSection.WEATHER -> refreshWxAlert()
        }
    }

    // ---- Radio -----------------------------------------------------------

    fun playFavorite(fav: Favorite) {
        _ui.update { it.copy(activeMediaId = fav.mediaId, message = "") }
        playbackChannel.trySend(WearPlayback.PlayFavorite(fav))
    }

    fun playLiveFm(forceDuck: Boolean? = null) {
        val useDuck = forceDuck ?: _ui.value.serverDuckEnabled
        if (forceDuck != null && forceDuck != _ui.value.serverDuckEnabled) {
            onPersistServerDuck(forceDuck)
            _ui.update { it.copy(serverDuckEnabled = forceDuck) }
        }
        val mediaId = if (useDuck) WearPlaybackService.LIVE_DUCK_ID else WearPlaybackService.LIVE_ID
        val title = if (useDuck) "FM Stereo Duck" else "Radio"
        _ui.update { it.copy(activeMediaId = mediaId, message = "") }
        playbackChannel.trySend(WearPlayback.PlayDirect(mediaId, title))
    }

    fun toggleServerDuck() {
        val next = !_ui.value.serverDuckEnabled
        onPersistServerDuck(next)
        _ui.update { it.copy(serverDuckEnabled = next) }
        val active = _ui.value.activeMediaId
        val isOnFm = active == null ||
            active == WearPlaybackService.LIVE_ID ||
            active == WearPlaybackService.LIVE_DUCK_ID ||
            active.startsWith(Favorite.MEDIA_ID_PREFIX)
        if (isOnFm) {
            val base = settingsProvider().streamBaseUrl
            val url = StreamUrls.fm(base, serverDuck = next)
            val mediaId = if (next) WearPlaybackService.LIVE_DUCK_ID else WearPlaybackService.LIVE_ID
            val title = if (next) "FM Stereo Duck" else "Radio"
            _ui.update { it.copy(activeMediaId = mediaId, message = if (next) "Stereo duck ON" else "Stereo duck OFF") }
            playbackChannel.trySend(WearPlayback.PlayStream(mediaId, url, title))
        }
    }

    fun loadStations() {
        viewModelScope.launch {
            runCatching { api.stations() }
                .onSuccess { s -> _ui.update { it.copy(stations = s.fm + s.am) } }
                .onFailure { _ui.update { it.copy(message = "Stations unavailable") } }
        }
    }

    fun refreshStackAndFmMode() {
        viewModelScope.launch {
            val mode = runCatching { api.fmMode() }.getOrNull()
            _ui.update { it.copy(fmMode = mode) }
        }
    }

    fun toggleFmMode() {
        val cur = _ui.value.fmMode ?: return
        val target = if (cur.mode == "multi") "single" else "multi"
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, message = "Switching FM → $target…") }
            val resp = runCatching { api.setFmMode(target) }.getOrNull()
            if (resp?.ok == true) {
                val refreshed = runCatching { api.fmMode() }.getOrNull()
                _ui.update { it.copy(busy = false, fmMode = refreshed, message = "") }
            } else {
                fail(resp?.error ?: "FM mode switch failed")
            }
        }
    }

    fun playMultiStation(mount: String, label: String) {
        val url = StreamUrls.multiFm(settingsProvider().streamBaseUrl, mount)
        val mediaId = WearPlaybackService.MULTI_PREFIX + mount
        _ui.update { it.copy(activeMediaId = mediaId, message = "") }
        playbackChannel.trySend(WearPlayback.PlayStream(mediaId, url, label.ifBlank { mount }))
    }

    // ---- Scanner (V2 R2 + P25 archive + live talkgroup filter) -----------

    fun playEmsAll() = playEmsFeed(filtered = false)

    fun playEmsFiltered() = playEmsFeed(filtered = true)

    private fun playEmsFeed(filtered: Boolean) {
        if (_ui.value.busy) return
        val base = settingsProvider().streamBaseUrl
        val url = if (filtered) StreamUrls.emsFiltered(base) else StreamUrls.emsAll(base)
        val slug = if (filtered) "filtered" else "all"
        val title = if (filtered) "MOSWIN Filtered" else "MOSWIN P25"
        val mediaId = WearPlaybackService.SCANNER_PREFIX + "ems:$slug"

        viewModelScope.launch {
            val curMode = r2State.value?.mode ?: runCatching { scannerApi.r2State().mode }.getOrNull()
            if (curMode != "p25") {
                _ui.update { it.copy(busy = true, message = "Switching R2 → P25…") }
                val resp = runCatching { scannerApi.selectP25() }.getOrNull()
                if (resp == null || resp.error != null) {
                    fail(resp?.error ?: "P25 switch failed")
                    return@launch
                }
                if (!waitForR2Mode("p25")) {
                    fail("P25 didn't start")
                    return@launch
                }
            }
            _ui.update { it.copy(busy = false, message = "", activeMediaId = mediaId) }
            playbackChannel.trySend(WearPlayback.PlayStream(mediaId, url, title))
        }
    }

    fun loadAtcPresets() {
        viewModelScope.launch {
            val presets = runCatching { api.atcPresets() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: ScannerCatalog.FALLBACK_ATC_PRESETS
            _ui.update { it.copy(atcPresets = presets) }
        }
    }

    fun tuneAtc(preset: AtcPreset, latch: Boolean = false) {
        if (_ui.value.busy) return
        val freq = preset.freqWithUnit
        val mediaId = WearPlaybackService.SCANNER_PREFIX + "atc:$freq"
        _ui.update { it.copy(busy = true, message = "Tuning ${preset.label}…") }
        viewModelScope.launch {
            val mode = if (preset.sub.equals("NFM", ignoreCase = true)) "nfm" else "am"
            val resp = runCatching { scannerApi.tuneAtc(freq = freq, audioMode = mode, latch = latch) }.getOrNull()
            if (resp == null || resp.error != null) {
                fail(resp?.error ?: "ATC tune failed")
                return@launch
            }
            if (!waitForR2Mode("atc")) {
                fail("ATC didn't start")
                return@launch
            }
            val url = StreamUrls.atc(settingsProvider().streamBaseUrl)
            _ui.update { it.copy(busy = false, message = "", activeMediaId = mediaId) }
            playbackChannel.trySend(WearPlayback.PlayStream(mediaId, url, preset.label))
        }
    }

    fun loadRecentCalls(windowSec: Long = 3600L) {
        viewModelScope.launch {
            val nowSec = System.currentTimeMillis() / 1000L
            runCatching { scannerApi.archiveCalls(fromSec = nowSec - windowSec, toSec = nowSec) }
                .onSuccess { resp ->
                    _ui.update { it.copy(recentCalls = resp.calls.sortedByDescending { c -> c.startTs }.take(15)) }
                }
        }
    }

    fun playArchiveClip(call: P25ArchiveCall) {
        val url = scannerApi.archiveClipUrl(call.id)
        val mediaId = WearPlaybackService.ARCHIVE_PREFIX + call.id
        _ui.update { it.copy(activeMediaId = mediaId, message = "") }
        playbackChannel.trySend(WearPlayback.PlayStream(mediaId, url, call.displayLabel))
    }

    fun loadP25Filter() {
        viewModelScope.launch {
            runCatching { scannerApi.filterState() }
                .onSuccess { f -> _ui.update { it.copy(filterState = f) } }
        }
    }

    fun toggleTalkgroupFilter(tgid: Int) {
        val cur = _ui.value.filterState ?: return
        val key = tgid.toString()
        val currentState = cur.tg[key] ?: cur.default
        val nextState = if (currentState == "play") "mute" else "play"
        val updatedMap = cur.tg.toMutableMap().apply { put(key, nextState) }
        viewModelScope.launch {
            runCatching { scannerApi.updateFilter(cur.default, updatedMap) }
                .onSuccess { saved ->
                    _ui.update { it.copy(filterState = cur.copy(default = saved.default, tg = saved.tg, updated = saved.updated)) }
                }
                .onFailure { err ->
                    fail(err.message ?: "Filter update failed")
                }
        }
    }

    // ---- Weather ---------------------------------------------------------

    fun playWeather() {
        val url = StreamUrls.wx(settingsProvider().streamBaseUrl)
        _ui.update { it.copy(activeMediaId = WearPlaybackService.WX_ID, message = "") }
        playbackChannel.trySend(WearPlayback.PlayStream(WearPlaybackService.WX_ID, url, "NOAA Weather"))
    }

    fun refreshWxAlert() {
        viewModelScope.launch {
            runCatching { wxAlertApi.alertState() }
                .onSuccess { st -> onWxAlertChanged(st.active?.event?.takeIf { it.isNotBlank() }) }
        }
    }

    // ---- Tile deep-link handler ------------------------------------------

    fun handleQuickAction(action: String?) {
        when (action) {
            RadioWearTileService.ACTION_PLAY_FM -> playLiveFm(forceDuck = false)
            RadioWearTileService.ACTION_PLAY_DUCK -> playLiveFm(forceDuck = true)
            RadioWearTileService.ACTION_PLAY_WX -> {
                selectSection(WearSection.WEATHER)
                playWeather()
            }
            RadioWearTileService.ACTION_PLAY_EMS -> {
                selectSection(WearSection.SCANNER)
                playEmsAll()
            }
            RadioWearTileService.ACTION_PLAY_EMS_FILTERED -> {
                selectSection(WearSection.SCANNER)
                playEmsFiltered()
            }
        }
    }

    private suspend fun waitForR2Mode(targetMode: String): Boolean {
        repeat(modePollMaxAttempts) {
            delay(modePollWaitMs)
            val mode = runCatching { scannerApi.r2State().mode }.getOrNull()
            if (mode == targetMode) {
                delay(bufferDelayMs)
                return true
            }
        }
        return false
    }

    private fun fail(message: String) {
        _ui.update { it.copy(busy = false, message = message) }
    }

    companion object {
        private const val POLL_MS = 4_000L
        private const val SCANNER_POLL_MS = 5_000L
        private const val STOP_MS = 5_000L

        fun factory(app: WearApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val c = app.container
                return WearViewModel(
                    api = c.api,
                    scannerApi = c.scannerApi,
                    wxAlertApi = c.wxAlertApi,
                    settingsProvider = { c.settings },
                    onPersistServerDuck = { c.settingsStore.setServerDuckEnabled(it) },
                    onWxAlertChanged = { c.activeWxAlertEvent.value = it },
                    nowPlayingRepo = c.nowPlayingRepository,
                    wxAlertRepo = c.wxAlertRepository,
                ) as T
            }
        }
    }
}
