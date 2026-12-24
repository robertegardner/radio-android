package io.rg2.radio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class WxAlertState(
    val active: WxAlert? = null,
    val recent: List<WxAlert> = emptyList(),
    val decoder: Boolean = false,
    val updated: Long = 0,
)

@Serializable
data class WxAlert(
    @SerialName("event_code") val eventCode: String = "",
    val event: String = "",
    val org: String = "",
    val areas: List<String> = emptyList(),
    val duration: String = "",
    val issued: String = "",
    val station: String = "",
    val tier: String = "",
    val category: String = "",
    val priority: Boolean = false,
    val raw: String = "",
    val text: String = "",
    val source: String = "",
    val ts: Long = 0,
    val expires: Long? = null,
)

/**
 * HTTP client for the public `wx.rg2.io/api/alert` endpoint (proxied to `wx-alert`).
 */
class WxAlertApi(
    private val settings: () -> RadioSettings,
    private val client: OkHttpClient = RadioApi.defaultClient(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun alertState(): WxAlertState {
        val url = settings().wxBaseUrl.trimEnd('/') + "/api/alert"
        val resp = client.newCall(Request.Builder().url(url).get().build()).await()
        resp.use {
            if (!it.isSuccessful) {
                throw RadioApiException("GET /api/alert failed: HTTP ${it.code} ${it.message}")
            }
            val body = it.body?.string().orEmpty()
            return withContext(Dispatchers.Default) {
                try {
                    json.decodeFromString(WxAlertState.serializer(), body)
                } catch (e: Exception) {
                    throw RadioApiException("malformed WX alert JSON", e)
                }
            }
        }
    }
}

class WxAlertRepository(private val api: WxAlertApi) {
    fun alertState(periodMs: Long = POLL_PERIOD_MS): Flow<Result<WxAlertState>> = flow {
        while (currentCoroutineContext().isActive) {
            emit(runCatching { api.alertState() })
            delay(periodMs)
        }
    }

    companion object {
        const val POLL_PERIOD_MS = 60_000L
    }
}
