package io.rg2.radio.wear

import android.app.Application
import io.rg2.radio.auth.AuthConfig
import io.rg2.radio.auth.AuthInterceptor
import io.rg2.radio.auth.AuthRepository
import io.rg2.radio.auth.HostTokenCache
import io.rg2.radio.auth.KeystoreTokenStore
import io.rg2.radio.auth.OAuthClient
import io.rg2.radio.auth.TokenStore
import io.rg2.radio.data.NowPlayingRepository
import io.rg2.radio.data.PrefsRadioSettings
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.ScannerApi
import io.rg2.radio.data.ScannerRepository
import io.rg2.radio.data.WxAlertApi
import io.rg2.radio.data.WxAlertRepository
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient

/**
 * Wear entry point. Mirrors the phone app's hand-rolled container (house style:
 * no DI framework), standalone over the watch's own network.
 */
class WearApp : Application() {
    lateinit var container: WearContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = WearContainer(PrefsRadioSettings(this), KeystoreTokenStore(this))
    }
}

class WearContainer(
    val settingsStore: PrefsRadioSettings,
    tokenStore: TokenStore,
) {
    @Volatile
    var settings: io.rg2.radio.data.RadioSettings = settingsStore

    val authConfig = AuthConfig.DEFAULT
    val oauth = OAuthClient(authConfig, RadioApi.defaultClient())
    val auth = AuthRepository(authConfig, tokenStore, oauth)
    val hostTokens = HostTokenCache(authConfig, auth, oauth)
    val httpClient: OkHttpClient = RadioApi.defaultClient(AuthInterceptor(hostTokens))

    val api: RadioApi = RadioApi({ settings }, httpClient)
    val scannerApi: ScannerApi = ScannerApi({ settings }, httpClient)
    val wxAlertApi: WxAlertApi = WxAlertApi({ settings }, httpClient)

    val nowPlayingRepository: NowPlayingRepository = NowPlayingRepository(api)
    val scannerRepository: ScannerRepository = ScannerRepository(scannerApi)
    val wxAlertRepository: WxAlertRepository = WxAlertRepository(wxAlertApi)

    // Live state shared with WearPlaybackService, OngoingActivity, and TileService.
    val activeSourceTitle: MutableStateFlow<String> = MutableStateFlow("RG2 Radio")
    val isPlayingFlow: MutableStateFlow<Boolean> = MutableStateFlow(false)
    val activeWxAlertEvent: MutableStateFlow<String?> = MutableStateFlow(null)
    val actionMessage: MutableStateFlow<String?> = MutableStateFlow(null)
}
