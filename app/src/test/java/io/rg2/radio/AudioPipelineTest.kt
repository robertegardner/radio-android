package io.rg2.radio

import android.app.Application
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.audio.AudioTapHub
import io.rg2.radio.audio.DuckController
import io.rg2.radio.audio.DuckState
import io.rg2.radio.audio.StereoLevelTap
import io.rg2.radio.audio.StereoLevels
import io.rg2.radio.audio.TalkMusicClassifier
import io.rg2.radio.auth.AuthState
import io.rg2.radio.auth.TokenStore
import io.rg2.radio.data.Favorites
import io.rg2.radio.data.PrefsRadioSettings
import io.rg2.radio.playback.PlaybackService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AudioPipelineTest {

    @Test
    fun stereoLevelTapComputesStereoPeaksMonoDuplicationFlushAndThrottles() {
        var nowNs = 1_000_000_000L
        val out = MutableStateFlow(StereoLevels.ZERO)
        val tap = StereoLevelTap(out, clockNs = { nowNs })

        // Stereo 16-bit PCM: L=16384 (~0.5), R=8192 (~0.25)
        tap.flush(48_000, 2, C.ENCODING_PCM_16BIT)
        assertEquals(StereoLevels.ZERO, out.value)

        val stereoBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(16384).putShort(8192)
            .putShort(-1000).putShort(4000)
        stereoBuf.flip()
        tap.handleBuffer(stereoBuf)
        assertEquals(0.5f, out.value.left, 0.01f)
        assertEquals(0.25f, out.value.right, 0.01f)

        // Immediate follow-up within 33 ms is throttled (no new object emitted)
        val prev = out.value
        nowNs += 5_000_000L
        val silentBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0).putShort(0).putShort(0).putShort(0)
        silentBuf.flip()
        tap.handleBuffer(silentBuf)
        assertTrue(out.value === prev)

        // After 40 ms, decay publishes updated values
        nowNs += 40_000_000L
        silentBuf.rewind()
        tap.handleBuffer(silentBuf)
        assertTrue(out.value.left < 0.5f)

        // Mono copies L peak into R
        tap.flush(48_000, 1, C.ENCODING_PCM_16BIT)
        nowNs += 50_000_000L
        val monoBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(8192).putShort(4096)
        monoBuf.flip()
        tap.handleBuffer(monoBuf)
        assertEquals(out.value.left, out.value.right, 0.001f)

        // Non-PCM16 encoding is ignored
        tap.flush(48_000, 2, C.ENCODING_PCM_FLOAT)
        nowNs += 50_000_000L
        stereoBuf.rewind()
        tap.handleBuffer(stereoBuf)
        assertEquals(StereoLevels.ZERO, out.value)

        // Flush resets to shared ZERO instance
        tap.flush(48_000, 2, C.ENCODING_PCM_16BIT)
        assertTrue(out.value === StereoLevels.ZERO)
    }

    @Test
    fun talkMusicClassifierDetectsTalkThenRecoversToMusicAndResets() {
        var nowMs = 0L
        val states = mutableListOf<Pair<DuckState, Float>>()
        val classifier = TalkMusicClassifier(clockMs = { nowMs }) { s, score -> states.add(s to score) }

        // Speech-like bursty mid-only frames with zero HF sustain and no bass periodicity.
        fun speechFrame(idx: Int): ByteArray {
            val fft = ByteArray(512)
            val amp = if (idx % 7 < 2) 120 else 5
            for (k in 7..40) {
                fft[k * 2] = amp.toByte()
                fft[k * 2 + 1] = 0
            }
            return fft
        }

        // Feed ~14 seconds of speech frames at 50 ms cadence (20 Hz).
        for (i in 0 until 280) {
            nowMs += 50L
            classifier.onFft(speechFrame(i))
        }
        assertTrue("Expected classifier to switch to TALK, got $states", states.any { it.first == DuckState.TALK })

        // Strong rhythmic beat + steady mid + sustained HF should recover to MUSIC.
        fun musicFrame(idx: Int): ByteArray {
            val fft = ByteArray(512)
            val bassAmp = if (idx % 10 < 2) 120 else 20 // 0.5 s beat period
            for (k in 1..4) fft[k * 2] = bassAmp.toByte()
            for (k in 7..78) fft[k * 2] = 40.toByte()
            for (k in 93..180) fft[k * 2] = 35.toByte()
            return fft
        }

        for (i in 0 until 200) {
            nowMs += 50L
            classifier.onFft(musicFrame(i))
        }
        assertEquals(DuckState.MUSIC, states.last().first)

        // Reset clears internal history without crashing.
        classifier.reset()
        nowMs += 50L
        classifier.onFft(speechFrame(0))
    }

    @Test
    fun audioTapHubRejectsInvalidSessionAndCleansUp() {
        val hub = AudioTapHub()
        val consumer = object : AudioTapHub.Consumer {}
        assertFalse(hub.acquire(0, consumer))
        assertFalse(hub.active)
        hub.release(consumer)
        assertFalse(hub.active)
    }

    @Test
    fun duckControllerHandlesMediaItemGatingAndRelease() = runTest {
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = ctx.getSharedPreferences("duck-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val container = AppContainer(
            prefs = prefs,
            settingsStore = PrefsRadioSettings(ctx),
            tokenStore = object : TokenStore {
                override fun load(): AuthState? = null
                override fun save(state: AuthState?) {}
            },
        )

        var playing = true
        var volume = 1f
        var currentItem: MediaItem? = MediaItem.Builder().setMediaId(Favorites.LIVE_ID).build()
        val listeners = mutableListOf<Player.Listener>()
        val fakePlayer = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addListener" -> { listeners.add(args[0] as Player.Listener); null }
                "removeListener" -> { listeners.remove(args[0] as Player.Listener); null }
                "isPlaying" -> playing
                "getVolume" -> volume
                "setVolume" -> { volume = args[0] as Float; null }
                "getCurrentMediaItem" -> currentItem
                "equals" -> false
                "hashCode" -> 0
                "toString" -> "FakePlayer"
                else -> null
            }
        } as Player

        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val controller = DuckController(fakePlayer, container, scope)
        container.setDuckEnabled(true)
        container.audioSessionId.value = 42
        advanceUntilIdle()
        controller.onIsPlayingChanged(true)

        // Switching to a scanner / server-duck / WX item must detach ducking.
        for (id in listOf(
            PlaybackService.SCANNER_PREFIX + "ems:all",
            PlaybackService.ARCHIVE_PREFIX + "1",
            PlaybackService.WX_ID,
            PlaybackService.LIVE_DUCK_ID,
        )) {
            currentItem = MediaItem.Builder().setMediaId(id).build()
            controller.onMediaItemTransition(currentItem, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            assertFalse(container.duckStatus.value.active)
        }

        // Passing an FFT frame while detached is a safe no-op.
        controller.onFft(ByteArray(512))
        controller.release()
    }
}
