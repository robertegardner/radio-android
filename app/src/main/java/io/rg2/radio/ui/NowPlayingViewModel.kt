package io.rg2.radio.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.rg2.radio.DuckMode
import io.rg2.radio.RadioApp
import io.rg2.radio.data.AdminRequiredException
import io.rg2.radio.data.FmModeState
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.NowPlayingRepository
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.StackState
import io.rg2.radio.data.Stations
import io.rg2.radio.data.TuneResponse
import io.rg2.radio.data.WxAlertRepository
import io.rg2.radio.data.WxAlertState
import io.rg2.radio.data.coverArtUrl
import io.rg2.radio.data.trackArtist
import io.rg2.radio.data.trackTitle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Polled<T>(
    val data: T? = null,
    val error: String? = null,
) {
    val hasData: Boolean get() = data != null
}

class NowPlayingViewModel(
    private val api: RadioApi,
    private val repo: NowPlayingRepository,
    private val wxAlertRepo: WxAlertRepository? = null,
    private val resolveArtwork: suspend (String, String) -> String? = { _, _ -> null },
    private val onActionMessage: (String) -> Unit = {},
) : ViewModel() {

    val nowPlaying: StateFlow<Polled<NowPlaying>> =
        repo.nowPlaying()
            .runningFold(Polled<NowPlaying>()) { prev, result -> prev.reduce(result) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Polled())

    @OptIn(ExperimentalCoroutinesApi::class)
    val artworkUrl: StateFlow<String?> =
        nowPlaying
            .map { polled ->
                polled.data?.let { np ->
                    ArtRequest(np.coverArtUrl(), np.trackArtist(), np.trackTitle())
                }
            }
            .distinctUntilChanged()
            .mapLatest { req ->
                when {
                    req == null -> null
                    req.directUrl != null -> req.directUrl
                    req.artist != null && req.title != null -> resolveArtwork(req.artist, req.title)
                    else -> null
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val stations: StateFlow<Polled<Stations>> =
        repo.stations()
            .runningFold(Polled<Stations>()) { prev, result -> prev.reduce(result) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Polled())

    private val setBitrateEcho = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val bitrate: StateFlow<String?> =
        merge(
            repo.status().mapNotNull { it.getOrNull()?.bitrate },
            setBitrateEcho,
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val wxAlert: StateFlow<WxAlertState?> =
        wxAlertRepo?.alertState()
            ?.runningFold<Result<WxAlertState>, WxAlertState?>(null) { prev, r -> r.getOrNull() ?: prev }
            ?.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)
            ?: MutableStateFlow(null)

    private val _stackState = MutableStateFlow<StackState?>(null)
    val stackState: StateFlow<StackState?> = _stackState.asStateFlow()

    /** Non-null only when backend implements `/api/fm-mode` (PR #101). */
    private val _fmMode = MutableStateFlow<FmModeState?>(null)
    val fmMode: StateFlow<FmModeState?> = _fmMode.asStateFlow()

    private val _fmModeBusy = MutableStateFlow(false)
    val fmModeBusy: StateFlow<Boolean> = _fmModeBusy.asStateFlow()

    fun refreshStackAndFmMode() {
        viewModelScope.launch {
            runCatching { api.stackState() }.onSuccess { _stackState.value = it }
            _fmMode.value = runCatching { api.fmMode() }.getOrNull()
        }
    }

    fun setFmMode(mode: String) {
        if (_fmModeBusy.value) return
        _fmModeBusy.value = true
        viewModelScope.launch {
            runCatching { api.setFmMode(mode) }
                .onSuccess { resp ->
                    if (resp.ok) {
                        _fmMode.value = runCatching { api.fmMode() }.getOrNull()
                        runCatching { api.stackState() }.onSuccess { _stackState.value = it }
                    } else {
                        resp.error?.let(onActionMessage)
                    }
                }
                .onFailure {
                    if (it is AdminRequiredException || it is io.rg2.radio.auth.SignInRequiredException) {
                        onActionMessage(it.message ?: "Permission denied")
                    }
                }
            _fmModeBusy.value = false
        }
    }

    fun setStereo(on: Boolean) = postSetting("stereo=$on") { api.setStereo(on) }

    fun setAntenna(antenna: String) = postSetting("antenna=$antenna") { api.setAntenna(antenna) }

    fun setBitrate(bitrate: String) = postSetting("bitrate=$bitrate") {
        api.setBitrate(bitrate).also { if (it.ok) setBitrateEcho.tryEmit(bitrate) }
    }

    private fun postSetting(what: String, block: suspend () -> TuneResponse) {
        viewModelScope.launch {
            runCatching { block() }
                .onSuccess { if (!it.ok) Log.w(TAG, "$what rejected: ${it.error}") }
                .onFailure {
                    Log.w(TAG, "$what failed", it)
                    if (it is AdminRequiredException || it is io.rg2.radio.auth.SignInRequiredException) {
                        onActionMessage(it.message ?: "Permission denied")
                    }
                }
        }
    }

    private fun <T> Polled<T>.reduce(result: Result<T>): Polled<T> = result.fold(
        onSuccess = { copy(data = it, error = null) },
        onFailure = { copy(error = it.message ?: "Network error") },
    )

    companion object {
        private const val TAG = "NowPlayingViewModel"
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(app: RadioApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val c = app.container
                return NowPlayingViewModel(
                    api = c.api,
                    repo = c.nowPlayingRepository,
                    wxAlertRepo = c.wxAlertRepository,
                    resolveArtwork = { artist, title -> c.artworkRepository.artworkUrl(artist, title) },
                    onActionMessage = { c.actionMessage.value = it },
                ) as T
            }
        }
    }
}

private data class ArtRequest(
    val directUrl: String?,
    val artist: String?,
    val title: String?,
)

/** Convenience helper returning the stream URL for a [DuckMode]. */
fun streamUrlForDuckMode(base: String, mode: DuckMode): String =
    io.rg2.radio.data.StreamUrls.fm(base, serverDuck = mode == DuckMode.SERVER_STEREO)
