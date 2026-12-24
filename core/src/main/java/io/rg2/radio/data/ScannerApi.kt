package io.rg2.radio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * HTTP client for the EMS/ATC scanner backend (`https://ems.rg2.io`). Same house
 * style as [RadioApi] — OkHttp + kotlinx.serialization, no Retrofit — and shares
 * the app-wide [OkHttpClient] so there's one connection pool.
 *
 * V2 uses `/api/r2/state` + `POST /api/r2/mode` for the single-tuner discone SDR
 * and `/api/archive/...` for recorded P25 calls, Whisper transcripts, and the
 * shared live talkgroup filter (`/ems-filtered.mp3`).
 */
class ScannerApi(
    private val settings: () -> RadioSettings,
    private val client: OkHttpClient = RadioApi.defaultClient(),
) {
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    suspend fun status(): ScannerStatus =
        getJson("/api/status", ScannerStatus.serializer())

    suspend fun calls(limit: Int = 15): List<ScannerCall> =
        getJson("/api/calls?limit=$limit", ListSerializer(ScannerCall.serializer()))

    // ---- V2 discone coordinator ------------------------------------------

    suspend fun r2State(): R2State =
        getJson("/api/r2/state", R2State.serializer())

    suspend fun setR2Mode(request: R2ModeRequest): ScannerControlResponse =
        post("/api/r2/mode", json.encodeToString(R2ModeRequest.serializer(), request))

    suspend fun selectP25(latch: Boolean = false): ScannerControlResponse =
        setR2Mode(R2ModeRequest(mode = "p25", latch = latch))

    suspend fun tuneAtc(
        freq: String,
        audioMode: String = "am",
        squelch: Double = 0.0,
        latch: Boolean = false,
    ): ScannerControlResponse =
        setR2Mode(
            R2ModeRequest(
                mode = "atc",
                freq = freq,
                audioMode = audioMode,
                squelch = squelch,
                latch = latch,
            ),
        )

    /** Legacy helper delegating to V2 `POST /api/r2/mode` (`p25`). */
    suspend fun selectMoswin(): ScannerControlResponse = selectP25(latch = false)

    // ---- V2 P25 archive & live talkgroup filter --------------------------

    suspend fun archiveCalls(
        fromSec: Long? = null,
        toSec: Long? = null,
        tgids: List<Int> = emptyList(),
    ): P25ArchiveCallsResponse {
        val params = buildList {
            fromSec?.let { add("from=$it") }
            toSec?.let { add("to=$it") }
            if (tgids.isNotEmpty()) add("tg=${tgids.joinToString(",")}")
        }
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return getJson("/api/archive/calls$query", P25ArchiveCallsResponse.serializer())
    }

    suspend fun searchArchive(query: String, limit: Int = 50): P25ArchiveSearchResponse {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        return getJson("/api/archive/search?q=$encoded&limit=$limit", P25ArchiveSearchResponse.serializer())
    }

    suspend fun filterState(): P25FilterState =
        getJson("/api/archive/filter", P25FilterState.serializer())

    suspend fun updateFilter(defaultAction: String, tg: Map<String, String>): P25FilterState {
        val payload = json.encodeToString(
            P25FilterUpdateRequest.serializer(),
            P25FilterUpdateRequest(default = defaultAction, tg = tg),
        )
        val resp = client.newCall(
            Request.Builder()
                .url(scannerBase() + "/api/archive/filter")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build(),
        ).await()
        resp.use {
            val text = it.body?.string().orEmpty()
            if (it.code == 403 && text.contains("admin required")) throw AdminRequiredException()
            if (!it.isSuccessful) {
                throw RadioApiException("POST /api/archive/filter failed: HTTP ${it.code} ${it.message}")
            }
            return decode(text, P25FilterState.serializer())
        }
    }

    /** Direct URL for a recorded V2 P25 archive clip. */
    fun archiveClipUrl(callId: Long): String = "${scannerBase()}/api/archive/clip/$callId"

    /** Tune the aviation AM monitor (legacy endpoint wrapper). */
    suspend fun tuneMonitor(request: MonitorTuneRequest): ScannerControlResponse =
        post("/api/monitor/tune", json.encodeToString(MonitorTuneRequest.serializer(), request))

    /** Current squelch state (persisted; backend default is ON). */
    suspend fun squelchState(): SquelchState =
        getJson("/api/monitor/squelch", SquelchState.serializer())

    /**
     * Toggle the aviation-monitor audio squelch. The backend echoes the new
     * authoritative state, which we return.
     */
    suspend fun setSquelch(enabled: Boolean): SquelchState {
        val body = json.encodeToString(SquelchRequest.serializer(), SquelchRequest(enabled))
            .toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder().url(scannerBase() + "/api/monitor/squelch").post(body)

        val resp = client.newCall(builder.build()).await()
        resp.use {
            if (it.code == 403) throw AdminRequiredException()
            if (!it.isSuccessful) {
                throw RadioApiException("squelch failed: HTTP ${it.code} ${it.message}")
            }
            return decode(it.body?.string().orEmpty(), SquelchState.serializer())
        }
    }

    /** Absolute URL of a legacy recorded call's audio for the player. */
    fun recordingUrl(call: ScannerCall): String? {
        val p = call.path ?: call.filename ?: return null
        return scannerBase() + "/recordings/ems/" + p
    }

    private fun scannerBase(): String = settings().scannerBaseUrl.trimEnd('/')

    private suspend fun <T> getJson(
        path: String,
        deserializer: kotlinx.serialization.DeserializationStrategy<T>,
    ): T {
        val resp = client.newCall(Request.Builder().url(scannerBase() + path).get().build()).await()
        resp.use {
            if (!it.isSuccessful) {
                throw RadioApiException("GET $path failed: HTTP ${it.code} ${it.message}")
            }
            return decode(it.body?.string().orEmpty(), deserializer)
        }
    }

    private suspend fun post(path: String, body: String?): ScannerControlResponse {
        val reqBody = (body?.takeIf { it.isNotBlank() } ?: "{}").toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder().url(scannerBase() + path).post(reqBody)

        val resp = client.newCall(builder.build()).await()
        resp.use {
            val text = it.body?.string().orEmpty()
            // Success and the backend's own error bodies are both JSON; map other
            // statuses to a control response carrying the HTTP error as the message.
            if (it.code == 403 && text.contains("admin required")) {
                return ScannerControlResponse(error = ADMIN_MESSAGE)
            }
            if (it.isSuccessful || it.code == 400) {
                return decode(text, ScannerControlResponse.serializer())
            }
            return ScannerControlResponse(error = "HTTP ${it.code} ${it.message}")
        }
    }

    private suspend fun <T> decode(
        text: String,
        deserializer: kotlinx.serialization.DeserializationStrategy<T>,
    ): T = withContext(Dispatchers.Default) {
        try {
            json.decodeFromString(deserializer, text)
        } catch (e: Exception) {
            throw RadioApiException("malformed JSON response", e)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
