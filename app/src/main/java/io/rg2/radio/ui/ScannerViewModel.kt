package io.rg2.radio.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.rg2.radio.RadioApp
import io.rg2.radio.data.AdminRequiredException
import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.EmsFeed
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.P25FilterState
import io.rg2.radio.data.R2State
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.RadioSettings
import io.rg2.radio.data.ScannerApi
import io.rg2.radio.data.ScannerCatalog
import io.rg2.radio.data.ScannerSource
import io.rg2.radio.data.StreamUrls
import io.rg2.radio.playback.PlaybackService
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScannerUiState(
    val source: ScannerSource = ScannerSource.MOSWIN,
    val emsFeed: EmsFeed = ScannerCatalog.EMS_FEEDS.first(),
    val atcPresets: List<AtcPreset> = ScannerCatalog.FALLBACK_ATC_PRESETS,
    val activeAtcFreq: String? = null,
    val activeAtcLabel: String? = null,
    val latchMode: Boolean = false,
    val busy: Boolean = false,
    val statusMessage: String = "",
    val searchQuery: String = "",
    val searchResults: List<P25ArchiveCall>? = null,
    val archiveCalls: List<P25ArchiveCall> = emptyList(),
    val filterState: P25FilterState? = null,
)

sealed interface ScannerPlayback {
    data class Play(
        val mediaId: String,
        val url: String,
        val title: String,
        val subtitle: String?,
    ) : ScannerPlayback

    data object Stop : ScannerPlayback
}

/**
 * Full V2 Scanner & P25 Archive ViewModel:
 *  - Controls the single-tuner discone SDR via `/api/r2/state` + `POST /api/r2/mode`.
 *  - Switches between live `/ems.mp3` (All P25) and `/ems-filtered.mp3` (Filtered).
 *  - Manages the shared live talkgroup filter (`GET/POST /api/archive/filter`).
 *  - Loads, searches, and plays recorded P25 calls + Whisper transcripts (`/api/archive/clip/{id}`).
 *  - Loads live aviation presets from `/api/atc-presets` and tunes `/scanner-atc.mp3`.
 */
class ScannerViewModel(
    private val scannerApi: ScannerApi,
    private val radioApi: RadioApi? = null,
    private val settingsProvider: () -> RadioSettings = { io.rg2.radio.data.InMemoryRadioSettings() },
    private val onActionMessage: (String) -> Unit = {},
    private val modePollWaitMs: Long = 700L,
    private val modePollMaxAttempts: Int = 20,
    private val bufferDelayMs: Long = 2_000L,
) : ViewModel() {

    private val _ui = MutableStateFlow(ScannerUiState())
    val ui: StateFlow<ScannerUiState> = _ui.asStateFlow()

    private val playbackChannel = Channel<ScannerPlayback>(Channel.BUFFERED)
    val playback: Flow<ScannerPlayback> = playbackChannel.receiveAsFlow()

    val r2State: StateFlow<Polled<R2State>> =
        flow {
            while (true) {
                emit(runCatching { scannerApi.r2State() })
                delay(R2_POLL_MS)
            }
        }
            .runningFold(Polled<R2State>()) { prev, result ->
                result.fold(
                    onSuccess = { prev.copy(data = it, error = null) },
                    onFailure = { prev.copy(error = it.message ?: "Offline") },
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Polled())

    fun refreshAll() {
        refreshArchiveCalls()
        refreshFilterState()
        refreshAtcPresets()
    }

    fun refreshAtcPresets() {
        val api = radioApi ?: return
        viewModelScope.launch {
            val presets = runCatching { api.atcPresets() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: ScannerCatalog.FALLBACK_ATC_PRESETS
            _ui.update { it.copy(atcPresets = presets) }
        }
    }

    fun refreshArchiveCalls(windowSec: Long = 3_600L) {
        viewModelScope.launch {
            val nowSec = System.currentTimeMillis() / 1000L
            runCatching { scannerApi.archiveCalls(fromSec = nowSec - windowSec, toSec = nowSec) }
                .onSuccess { resp ->
                    _ui.update { it.copy(archiveCalls = resp.calls.sortedByDescending { c -> c.startTs }) }
                }
        }
    }

    fun refreshFilterState() {
        viewModelScope.launch {
            runCatching { scannerApi.filterState() }
                .onSuccess { f -> _ui.update { it.copy(filterState = f) } }
        }
    }

    fun setLatchMode(latch: Boolean) {
        _ui.update { it.copy(latchMode = latch) }
    }

    // ---- Source & live feed switching ------------------------------------

    fun selectEmsFeed(feed: EmsFeed) {
        if (_ui.value.busy) return
        _ui.update { it.copy(source = ScannerSource.MOSWIN, emsFeed = feed, activeAtcFreq = null) }
        viewModelScope.launch {
            val curMode = r2State.value.data?.mode ?: runCatching { scannerApi.r2State().mode }.getOrNull()
            if (curMode != "p25") {
                _ui.update { it.copy(busy = true, statusMessage = "Switching R2 → P25…") }
                val resp = runCatching { scannerApi.selectP25(latch = _ui.value.latchMode) }.getOrElse {
                    handleWriteError(it, "P25 switch failed")
                    return@launch
                }
                if (resp.error != null) {
                    fail(resp.error ?: "P25 switch failed")
                    return@launch
                }
                if (!waitForR2Mode("p25")) {
                    fail("P25 didn't start — check R2 status")
                    return@launch
                }
            }
            _ui.update { it.copy(busy = false, statusMessage = "") }
            val url = if (feed.slug == "filtered") {
                StreamUrls.emsFiltered(settingsProvider().streamBaseUrl)
            } else {
                StreamUrls.emsAll(settingsProvider().streamBaseUrl)
            }
            playbackChannel.trySend(
                ScannerPlayback.Play(
                    mediaId = "${PlaybackService.SCANNER_PREFIX}ems:${feed.slug}",
                    url = url,
                    title = "MOSWIN P25 · ${feed.name}",
                    subtitle = "Discone R2 · ${feed.url.substringAfterLast('/')}",
                ),
            )
        }
    }

    fun selectAviationTab() {
        _ui.update { it.copy(source = ScannerSource.AVIATION, statusMessage = "") }
        refreshAtcPresets()
    }

    fun tuneAtcPreset(preset: AtcPreset) =
        tuneAtc(
            freq = preset.freqWithUnit,
            label = preset.label,
            audioMode = if (preset.sub.equals("NFM", ignoreCase = true)) "nfm" else "am",
        )

    fun tuneAtcDirect(freqInput: String, audioMode: String = "am") {
        val clean = freqInput.trim()
        if (clean.isEmpty()) return
        val normalized = if (clean.endsWith("M", ignoreCase = true) || clean.endsWith("k", ignoreCase = true)) {
            clean
        } else {
            "${clean}M"
        }
        tuneAtc(freq = normalized, label = normalized, audioMode = audioMode)
    }

    private fun tuneAtc(freq: String, label: String, audioMode: String) {
        if (_ui.value.busy) return
        _ui.update {
            it.copy(
                source = ScannerSource.AVIATION,
                activeAtcFreq = freq,
                activeAtcLabel = label,
                busy = true,
                statusMessage = "Tuning $freq ${audioMode.uppercase()}…",
            )
        }
        viewModelScope.launch {
            val resp = runCatching {
                scannerApi.tuneAtc(freq = freq, audioMode = audioMode, latch = _ui.value.latchMode)
            }.getOrElse {
                handleWriteError(it, "ATC tune failed")
                return@launch
            }
            if (resp.error != null) {
                fail(resp.error ?: "ATC tune failed")
                return@launch
            }
            if (!waitForR2Mode("atc")) {
                fail("ATC tuner didn't start")
                return@launch
            }
            _ui.update { it.copy(busy = false, statusMessage = "") }
            playbackChannel.trySend(
                ScannerPlayback.Play(
                    mediaId = "${PlaybackService.SCANNER_PREFIX}atc:$freq",
                    url = StreamUrls.atc(settingsProvider().streamBaseUrl),
                    title = "ATC · $label",
                    subtitle = "$freq · ${audioMode.uppercase()}",
                ),
            )
        }
    }

    // ---- Talkgroup filter ------------------------------------------------

    fun setFilterDefault(defaultAction: String) {
        val cur = _ui.value.filterState ?: return
        saveFilter(cur, defaultAction, cur.tg)
    }

    fun toggleTalkgroupFilter(tgid: Int) {
        val cur = _ui.value.filterState ?: return
        val key = tgid.toString()
        val current = cur.tg[key] ?: cur.default
        val next = if (current == "play") "mute" else "play"
        val updatedMap = cur.tg.toMutableMap().apply { put(key, next) }
        saveFilter(cur, cur.default, updatedMap)
    }

    private fun saveFilter(base: P25FilterState, defaultAction: String, tgMap: Map<String, String>) {
        viewModelScope.launch {
            runCatching { scannerApi.updateFilter(defaultAction, tgMap) }
                .onSuccess { saved ->
                    _ui.update {
                        it.copy(
                            filterState = base.copy(
                                default = saved.default,
                                tg = saved.tg,
                                updated = saved.updated,
                            ),
                            statusMessage = "",
                        )
                    }
                }
                .onFailure { handleWriteError(it, "Filter update failed") }
        }
    }

    // ---- P25 archive search & playback -----------------------------------

    fun updateSearchQuery(q: String) {
        _ui.update { it.copy(searchQuery = q, searchResults = if (q.isBlank()) null else it.searchResults) }
    }

    fun searchArchive() {
        val q = _ui.value.searchQuery.trim()
        if (q.isEmpty()) {
            _ui.update { it.copy(searchResults = null) }
            return
        }
        viewModelScope.launch {
            runCatching { scannerApi.searchArchive(q) }
                .onSuccess { resp -> _ui.update { it.copy(searchResults = resp.results) } }
                .onFailure { fail(it.message ?: "Archive search failed") }
        }
    }

    fun playArchiveCall(call: P25ArchiveCall) {
        val url = scannerApi.archiveClipUrl(call.id)
        playbackChannel.trySend(
            ScannerPlayback.Play(
                mediaId = PlaybackService.ARCHIVE_PREFIX + call.id,
                url = url,
                title = call.displayLabel,
                subtitle = call.transcript?.takeIf { it.isNotBlank() } ?: "%.1fs clip".format(call.duration),
            ),
        )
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

    private fun handleWriteError(err: Throwable, fallback: String) {
        val msg = err.message ?: fallback
        if (err is AdminRequiredException || err is io.rg2.radio.auth.SignInRequiredException) {
            onActionMessage(msg)
        }
        fail(msg)
    }

    private fun fail(message: String) {
        _ui.update { it.copy(busy = false, statusMessage = message) }
    }

    companion object {
        private const val R2_POLL_MS = 3_000L
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(app: RadioApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val c = app.container
                return ScannerViewModel(
                    scannerApi = c.scannerApi,
                    radioApi = c.api,
                    settingsProvider = { c.settings },
                    onActionMessage = { c.actionMessage.value = it },
                ) as T
            }
        }
    }
}
