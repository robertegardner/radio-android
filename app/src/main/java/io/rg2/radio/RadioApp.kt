package io.rg2.radio

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.rg2.radio.audio.AudioTapHub
import io.rg2.radio.audio.DuckStatus
import io.rg2.radio.audio.StereoLevels
import io.rg2.radio.auth.AuthConfig
import io.rg2.radio.auth.AuthInterceptor
import io.rg2.radio.auth.AuthRepository
import io.rg2.radio.auth.HostTokenCache
import io.rg2.radio.auth.KeystoreTokenStore
import io.rg2.radio.auth.OAuthClient
import io.rg2.radio.auth.TokenStore
import io.rg2.radio.data.ArtworkRepository
import io.rg2.radio.data.NowPlayingRepository
import io.rg2.radio.data.PrefsRadioSettings
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.RadioSettings
import io.rg2.radio.data.ScannerApi
import io.rg2.radio.data.ScannerRepository
import io.rg2.radio.data.WxAlertApi
import io.rg2.radio.data.WxAlertRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

/**
 * How talk/commercial ducking runs on the phone app:
 *  - [OFF]: normal full-level `/fm.mp3`.
 *  - [SERVER_STEREO]: switches playback to the rack's stereo `/fm-duck.mp3` relay (48 kHz 192k, no mic permission).
 *  - [LOCAL_CLASSIFIER]: runs client-side FFT ducking inside [io.rg2.radio.audio.DuckController].
 */
enum class DuckMode(val label: String) {
    OFF("Off"),
    SERVER_STEREO("Server"),
    LOCAL_CLASSIFIER("Local"),
}

class RadioApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(
            prefs = getSharedPreferences("radio", Context.MODE_PRIVATE),
            settingsStore = PrefsRadioSettings(this),
            tokenStore = KeystoreTokenStore(this),
        )
    }
}

class AppContainer(
    private val prefs: SharedPreferences,
    val settingsStore: PrefsRadioSettings,
    tokenStore: TokenStore,
) {
    @Volatile
    var settings: RadioSettings = settingsStore

    val authConfig = AuthConfig.DEFAULT

    private val oauthHttp: OkHttpClient = RadioApi.defaultClient()
    val oauth = OAuthClient(authConfig, oauthHttp)
    val auth = AuthRepository(authConfig, tokenStore, oauth)
    val hostTokens = HostTokenCache(authConfig, auth, oauth)

    val httpClient: OkHttpClient = RadioApi.defaultClient(AuthInterceptor(hostTokens))

    val authHint: MutableStateFlow<String?> = MutableStateFlow(null)
    val actionMessage: MutableStateFlow<String?> = MutableStateFlow(null)

    val api: RadioApi = RadioApi({ settings }, httpClient)
    val nowPlayingRepository: NowPlayingRepository = NowPlayingRepository(api)
    val artworkRepository: ArtworkRepository = ArtworkRepository(httpClient)

    val scannerApi: ScannerApi = ScannerApi({ settings }, httpClient)
    val scannerRepository: ScannerRepository = ScannerRepository(scannerApi)

    val wxAlertApi: WxAlertApi = WxAlertApi({ settings }, httpClient)
    val wxAlertRepository: WxAlertRepository = WxAlertRepository(wxAlertApi)

    val audioSessionId: MutableStateFlow<Int> = MutableStateFlow(0)
    val audioSession: StateFlow<Int> get() = audioSessionId
    val audioTap: AudioTapHub = AudioTapHub()
    val stereoLevels: MutableStateFlow<StereoLevels> = MutableStateFlow(StereoLevels())

    private val _duckMode = MutableStateFlow(loadDuckMode())
    val duckMode: StateFlow<DuckMode> = _duckMode.asStateFlow()

    /** True only when [DuckMode.LOCAL_CLASSIFIER] is active; consumed by DuckController. */
    val duckEnabled: MutableStateFlow<Boolean> =
        MutableStateFlow(_duckMode.value == DuckMode.LOCAL_CLASSIFIER)
    val duckStatus: MutableStateFlow<DuckStatus> = MutableStateFlow(DuckStatus())

    fun setDuckMode(mode: DuckMode) {
        _duckMode.value = mode
        duckEnabled.value = mode == DuckMode.LOCAL_CLASSIFIER
        settingsStore.setServerDuckEnabled(mode == DuckMode.SERVER_STEREO)
        prefs.edit {
            putString(PREF_DUCK_MODE, mode.name)
            putBoolean(PREF_DUCK_ENABLED, mode == DuckMode.LOCAL_CLASSIFIER)
        }
    }

    /** Compat toggle for existing local-duck callers. */
    fun setDuckEnabled(on: Boolean) {
        setDuckMode(if (on) DuckMode.LOCAL_CLASSIFIER else DuckMode.OFF)
    }

    private fun loadDuckMode(): DuckMode {
        val saved = prefs.getString(PREF_DUCK_MODE, null)
        if (saved != null) {
            return runCatching { DuckMode.valueOf(saved) }.getOrDefault(DuckMode.OFF)
        }
        return when {
            settingsStore.serverDuckEnabled -> DuckMode.SERVER_STEREO
            prefs.getBoolean(PREF_DUCK_ENABLED, false) -> DuckMode.LOCAL_CLASSIFIER
            else -> DuckMode.OFF
        }
    }

    private companion object {
        const val PREF_DUCK_ENABLED = "duck_talk_enabled"
        const val PREF_DUCK_MODE = "duck_talk_mode"
    }
}
