package io.rg2.radio.data

/**
 * Media3 `DefaultLoadControl` and reconnect constants tuned for the consolidated
 * V2 Icecast burst sizes (Dec 2026 rollout):
 *  - voice mounts (`/wx.mp3`, `/ems.mp3`, `/ems-filtered.mp3`, `/scanner-atc.mp3`): 8 KB burst
 *  - FM mounts (`/fm.mp3`, `/fm-duck.mp3`): 64 KB burst
 *
 * Keeping playback startup modest (~1.5 s) avoids stuttering/re-open loops on
 * small bursts while capping max memory buffer at 15 s for responsive live edge.
 */
object LiveStreamBuffering {
    const val MIN_BUFFER_MS = 6_000
    const val MAX_BUFFER_MS = 15_000
    const val BUFFER_FOR_PLAYBACK_MS = 1_500
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_500

    const val FAST_RECONNECT_ATTEMPTS = 3
    const val FAST_RECONNECT_DELAY_MS = 2_000L
    const val SLOW_RECONNECT_DELAY_MS = 4_000L
    const val MAX_RECONNECTS = 8

    fun reconnectDelayMs(attempt: Int): Long =
        if (attempt <= FAST_RECONNECT_ATTEMPTS) FAST_RECONNECT_DELAY_MS else SLOW_RECONNECT_DELAY_MS
}
