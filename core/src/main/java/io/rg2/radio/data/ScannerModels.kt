package io.rg2.radio.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire models + static catalogs for the EMS/ATC scanner backend
 * (`https://ems.rg2.io`). This is a *different* backend from the FM/AM radio:
 * one shared SDR that the operator switches between sources, rather than a
 * tune-and-keep-streaming broadcast receiver.
 *
 * Schemas verified against the live server and the `/listen` page's own JS
 * (2026-06-06):
 *  - `GET  /api/status`          — current job + upcoming NOAA passes
 *  - `POST /api/source/moswin`   — switch the SDR to MOSWIN P25 (empty body)
 *  - `POST /api/monitor/tune`    — tune aviation AM (body below)
 *  - `POST /api/monitor/squelch` — `{enabled}`
 *  - `GET  /api/calls?limit=N`   — recent MOSWIN call recordings
 *
 * Switching is asynchronous: after a control POST, poll `/api/status` until
 * `current.name` becomes the expected job, then let Icecast buffer before
 * playing. See [ScannerApi] / the ViewModel.
 */

// ---------------------------------------------------------------------------
// GET /api/status
// ---------------------------------------------------------------------------

@Serializable
data class ScannerStatus(
    val current: ScannerJob? = null,
    @SerialName("sdr_owner") val sdrOwner: String? = null,
    @SerialName("upcoming_passes") val upcomingPasses: List<SatPass> = emptyList(),
)

/**
 * The job currently holding the SDR. [name] is the scheduler job id —
 * [JOB_MOSWIN] when MOSWIN P25 is up, [JOB_MONITOR] when aviation is tuned, or
 * something else (e.g. a NOAA pass) when the scheduler has preempted both.
 * [detail] carries live context: `"active: <talkgroup>"` while a MOSWIN call is
 * up, `"monitoring control channel"` otherwise, or the freq for the monitor.
 */
@Serializable
data class ScannerJob(
    val name: String? = null,
    val detail: String? = null,
) {
    /** The live talkgroup if a MOSWIN call is in progress, else null. */
    val activeTalkgroup: String?
        get() = detail?.takeIf { it.startsWith("active:") }?.removePrefix("active:")?.trim()
}

/** An upcoming NOAA APT satellite pass — the scheduler may preempt the scanner for these. */
@Serializable
data class SatPass(
    val satellite: String? = null,
    @SerialName("freq_mhz") val freqMhz: Double? = null,
    /** ISO-8601 with offset, e.g. "2026-06-06T03:37:20.0+00:00". */
    val aos: String? = null,
    val los: String? = null,
    @SerialName("max_el") val maxEl: Double? = null,
)

// ---------------------------------------------------------------------------
// POST /api/monitor/tune  +  /api/monitor/squelch  +  control responses
// ---------------------------------------------------------------------------

/**
 * Aviation AM tune request. [freq] is a string with an optional unit suffix
 * (`"132.536M"`); the backend parses k/M/G. Mirrors the exact body the web
 * `/listen` page sends.
 */
@Serializable
data class MonitorTuneRequest(
    val freq: String,
    val mode: String = "am",
    val gain: Int = 40,
    val label: String? = null,
    @SerialName("duration_s") val durationS: Int = 3600,
    @SerialName("audio_squelch") val audioSquelch: Boolean = false,
)

@Serializable
data class SquelchRequest(val enabled: Boolean)

/**
 * Current squelch state from `GET /api/monitor/squelch`. [enabled] is the
 * configured intent (persisted across re-tunes; backend default is ON);
 * [activeOnMonitor] is whether the agate gate is applied to the live pipeline
 * right now. The POST returns the same shape.
 */
@Serializable
data class SquelchState(
    val enabled: Boolean = false,
    @SerialName("active_on_monitor") val activeOnMonitor: Boolean = false,
)

/** Control POSTs return `{}` or status JSON on success, or `{error: "..."}` on failure. */
@Serializable
data class ScannerControlResponse(
    val error: String? = null,
    val mode: String? = null,
    val msg: String? = null,
)

// ---------------------------------------------------------------------------
// GET /api/r2/state  +  POST /api/r2/mode  (V2 discone coordinator)
// ---------------------------------------------------------------------------

@Serializable
data class R2State(
    val mode: String = "idle",
    val unit: String? = null,
    val latched: Boolean = false,
    @SerialName("hold_until") val holdUntil: Double? = null,
    @SerialName("returns_at") val returnsAt: Double? = null,
)

@Serializable
data class R2ModeRequest(
    val mode: String,
    val freq: String? = null,
    @SerialName("audio_mode") val audioMode: String = "am",
    val squelch: Double = 0.0,
    val latch: Boolean = false,
    @SerialName("hold_until") val holdUntil: Double = 0.0,
)

// ---------------------------------------------------------------------------
// /api/archive/...  (P25 archive + Whisper transcripts + live talkgroup filter)
// ---------------------------------------------------------------------------

@Serializable
data class P25ArchiveCallsResponse(
    val from: Double = 0.0,
    val to: Double = 0.0,
    val calls: List<P25ArchiveCall> = emptyList(),
)

@Serializable
data class P25ArchiveSearchResponse(
    val q: String = "",
    val results: List<P25ArchiveCall> = emptyList(),
)

@Serializable
data class P25ArchiveCall(
    val id: Long,
    @SerialName("start_ts") val startTs: Double = 0.0,
    @SerialName("end_ts") val endTs: Double = 0.0,
    val duration: Double = 0.0,
    val tgid: Int? = null,
    val talkgroup: String? = null,
    val label: String? = null,
    @SerialName("label_source") val labelSource: String? = null,
    val radio: String? = null,
    val path: String? = null,
    val transcript: String? = null,
    val partial: Int = 0,
) {
    val displayLabel: String
        get() = label?.takeIf { it.isNotBlank() }
            ?: talkgroup?.takeIf { it.isNotBlank() }
            ?: tgid?.let { "TG $it" }
            ?: "Unknown talkgroup"
}

@Serializable
data class P25FilterState(
    val default: String = "play",
    val tg: Map<String, String> = emptyMap(),
    val updated: Double? = null,
    val talkgroups: List<P25FilterTalkgroup> = emptyList(),
)

@Serializable
data class P25FilterTalkgroup(
    val tgid: Int,
    val label: String = "",
    val group: String? = null,
    @SerialName("last_heard") val lastHeard: Double? = null,
    @SerialName("calls_24h") val calls24h: Int = 0,
    val state: String? = null,
)

@Serializable
data class P25FilterUpdateRequest(
    val default: String,
    val tg: Map<String, String>,
)

// ---------------------------------------------------------------------------
// GET /api/calls
// ---------------------------------------------------------------------------

/** Legacy MOSWIN call payload from `/api/calls`. Prefer [P25ArchiveCall] for V2 archive clips. */
@Serializable
data class ScannerCall(
    val ts: String? = null,
    val talkgroup: String? = null,
    val tgid: String? = null,
    val radio: String? = null,
    val filename: String? = null,
    val path: String? = null,
    @SerialName("size_kb") val sizeKb: Int? = null,
    val transcript: String? = null,
)

// ---------------------------------------------------------------------------
// Static catalogs (V2 Icecast mounts + fallback presets)
// ---------------------------------------------------------------------------

/** The two live voice SDR modes the scanner UI focuses on. */
enum class ScannerSource { MOSWIN, AVIATION }

/** A live P25 Icecast feed (`All` = `/ems.mp3`, `Filtered` = `/ems-filtered.mp3`). */
data class EmsFeed(val name: String, val slug: String, val url: String)

/** Backward-compatible alias for older call sites. */
typealias MoswinCategory = EmsFeed

/** A confirmed-active Cape Girardeau air-band preset for one-tap aviation tuning. */
data class AviationPreset(
    val id: Int,
    val label: String,
    val freq: String,
    val gain: Int,
    val desc: String,
)

/**
 * Scanner backend constants aligned with the live consolidated V2 `platform` stack.
 */
object ScannerCatalog {
    const val JOB_MOSWIN = "ems_scanner"
    const val JOB_MONITOR = "monitor"

    const val MOSWIN_ALL_URL = "https://icecast.rg2.io/ems.mp3"
    const val MOSWIN_FILTERED_URL = "https://icecast.rg2.io/ems-filtered.mp3"
    const val ATC_URL = "https://icecast.rg2.io/scanner-atc.mp3"
    const val WX_URL = "https://icecast.rg2.io/wx.mp3"

    // Legacy constant aliases mapped to live V2 mounts.
    const val MOSWIN_DEFAULT_URL = MOSWIN_ALL_URL
    const val MONITOR_URL = ATC_URL

    /** Live V2 P25 Icecast feeds. */
    val EMS_FEEDS: List<EmsFeed> = listOf(
        EmsFeed("All P25", "all", MOSWIN_ALL_URL),
        EmsFeed("Filtered", "filtered", MOSWIN_FILTERED_URL),
    )

    val CATEGORIES: List<EmsFeed> = EMS_FEEDS

    /** Fallback aviation presets used when `/api/atc-presets` is unreachable. */
    val FALLBACK_ATC_PRESETS: List<AtcPreset> = listOf(
        AtcPreset("Memphis Ctr", "132.536", "AM"),
        AtcPreset("KCGI Tower", "125.525", "AM"),
        AtcPreset("Approach", "124.710", "AM"),
        AtcPreset("Center", "135.500", "AM"),
        AtcPreset("ARTCC", "127.490", "AM"),
        AtcPreset("ARTCC 2", "128.320", "AM"),
    )

    val PRESETS: List<AviationPreset> = FALLBACK_ATC_PRESETS.mapIndexed { idx, p ->
        AviationPreset(idx + 1, p.label, p.freqWithUnit, 40, "${p.freq} · ${p.sub.ifBlank { "AM" }}")
    }
}
