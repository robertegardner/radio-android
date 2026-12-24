package io.rg2.radio.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Source of the user-configurable connection settings (backend base URLs +
 * playback preferences). Credentials are handled by `io.rg2.radio.auth`
 * (Authentik sign-in), not here.
 */
interface RadioSettings {
    /** e.g. `https://radio.rg2.io`. No trailing slash required. */
    val baseUrl: String

    /** Base URL of the EMS/ATC scanner backend, e.g. `https://ems.rg2.io`. */
    val scannerBaseUrl: String

    /** Base URL of the weather page/alert proxy, e.g. `https://wx.rg2.io`. */
    val wxBaseUrl: String get() = DEFAULT_WX_BASE_URL

    /** Base URL of the Icecast streaming host, e.g. `https://icecast.rg2.io`. */
    val streamBaseUrl: String get() = DEFAULT_STREAM_BASE_URL

    /** True to stream server-side stereo talk-ducked FM (`/fm-duck.mp3`). */
    val serverDuckEnabled: Boolean get() = false

    companion object {
        const val DEFAULT_BASE_URL = "https://radio.rg2.io"
        const val DEFAULT_STREAM_BASE_URL = "https://icecast.rg2.io"
        const val DEFAULT_STREAM_URL = "https://icecast.rg2.io/fm.mp3"
        const val DEFAULT_SCANNER_BASE_URL = "https://ems.rg2.io"
        const val DEFAULT_WX_BASE_URL = "https://wx.rg2.io"
    }
}

/** Central Icecast stream URL builder matching live `platform` mounts. */
object StreamUrls {
    fun fm(base: String = RadioSettings.DEFAULT_STREAM_BASE_URL, serverDuck: Boolean = false): String {
        val b = base.trimEnd('/')
        return if (serverDuck) "$b/fm-duck.mp3" else "$b/fm.mp3"
    }

    fun multiFm(base: String = RadioSettings.DEFAULT_STREAM_BASE_URL, mount: String): String =
        "${base.trimEnd('/')}/${mount.trimStart('/')}"

    fun wx(base: String = RadioSettings.DEFAULT_STREAM_BASE_URL): String =
        "${base.trimEnd('/')}/wx.mp3"

    fun emsAll(base: String = RadioSettings.DEFAULT_STREAM_BASE_URL): String =
        "${base.trimEnd('/')}/ems.mp3"

    fun emsFiltered(base: String = RadioSettings.DEFAULT_STREAM_BASE_URL): String =
        "${base.trimEnd('/')}/ems-filtered.mp3"

    fun atc(base: String = RadioSettings.DEFAULT_STREAM_BASE_URL): String =
        "${base.trimEnd('/')}/scanner-atc.mp3"
}

/** Default in-memory settings (used in tests and as defaults). */
data class InMemoryRadioSettings(
    override val baseUrl: String = RadioSettings.DEFAULT_BASE_URL,
    override val scannerBaseUrl: String = RadioSettings.DEFAULT_SCANNER_BASE_URL,
    override val wxBaseUrl: String = RadioSettings.DEFAULT_WX_BASE_URL,
    override val streamBaseUrl: String = RadioSettings.DEFAULT_STREAM_BASE_URL,
    override val serverDuckEnabled: Boolean = false,
) : RadioSettings

/** SharedPreferences-backed [RadioSettings] shared by phone and Wear OS apps. */
class PrefsRadioSettings(private val prefs: SharedPreferences) : RadioSettings {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    override val baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, null)?.takeIf { it.isNotBlank() }
            ?: RadioSettings.DEFAULT_BASE_URL

    override val scannerBaseUrl: String
        get() = prefs.getString(KEY_SCANNER_BASE_URL, null)?.takeIf { it.isNotBlank() }
            ?: RadioSettings.DEFAULT_SCANNER_BASE_URL

    override val wxBaseUrl: String
        get() = prefs.getString(KEY_WX_BASE_URL, null)?.takeIf { it.isNotBlank() }
            ?: RadioSettings.DEFAULT_WX_BASE_URL

    override val streamBaseUrl: String
        get() = prefs.getString(KEY_STREAM_BASE_URL, null)?.takeIf { it.isNotBlank() }
            ?: RadioSettings.DEFAULT_STREAM_BASE_URL

    private val _serverDuckFlow = MutableStateFlow(prefs.getBoolean(KEY_SERVER_DUCK, false))
    val serverDuckFlow: StateFlow<Boolean> = _serverDuckFlow.asStateFlow()

    override val serverDuckEnabled: Boolean
        get() = _serverDuckFlow.value

    fun setServerDuckEnabled(enabled: Boolean) {
        _serverDuckFlow.value = enabled
        prefs.edit().putBoolean(KEY_SERVER_DUCK, enabled).apply()
    }

    fun updateUrls(
        baseUrl: String = this.baseUrl,
        scannerBaseUrl: String = this.scannerBaseUrl,
        wxBaseUrl: String = this.wxBaseUrl,
        streamBaseUrl: String = this.streamBaseUrl,
    ) {
        prefs.edit()
            .putString(KEY_BASE_URL, baseUrl.trim().trimEnd('/'))
            .putString(KEY_SCANNER_BASE_URL, scannerBaseUrl.trim().trimEnd('/'))
            .putString(KEY_WX_BASE_URL, wxBaseUrl.trim().trimEnd('/'))
            .putString(KEY_STREAM_BASE_URL, streamBaseUrl.trim().trimEnd('/'))
            .apply()
    }

    companion object {
        const val PREFS_NAME = "radio_settings_prefs"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_SCANNER_BASE_URL = "scanner_base_url"
        private const val KEY_WX_BASE_URL = "wx_base_url"
        private const val KEY_STREAM_BASE_URL = "stream_base_url"
        private const val KEY_SERVER_DUCK = "server_duck_enabled"
    }
}
