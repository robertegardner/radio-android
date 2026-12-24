package io.rg2.radio.wear.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.rg2.radio.data.AdminRequiredException
import io.rg2.radio.data.Favorite
import io.rg2.radio.data.LiveStreamBuffering
import io.rg2.radio.data.RadioApi
import io.rg2.radio.data.StreamUrls
import io.rg2.radio.data.TuneRequest
import io.rg2.radio.wear.MainActivity
import io.rg2.radio.wear.R
import io.rg2.radio.wear.WearApp
import io.rg2.radio.wear.tile.RadioWearTileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The watch's standalone playback engine. Configured with [LiveStreamBuffering]
 * for V2 Icecast 8 KB (voice) and 64 KB (FM) burst sizes, publishes Wear OS
 * [OngoingActivity] status while streaming, and refreshes [RadioWearTileService].
 */
@OptIn(UnstableApi::class)
class WearPlaybackService : MediaSessionService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession

    private val container by lazy { (application as WearApp).container }
    private val api: RadioApi by lazy { container.api }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var reconnectAttempts = 0

    override fun onCreate() {
        super.onCreate()
        ensureOngoingChannel()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                LiveStreamBuffering.MIN_BUFFER_MS,
                LiveStreamBuffering.MAX_BUFFER_MS,
                LiveStreamBuffering.BUFFER_FOR_PLAYBACK_MS,
                LiveStreamBuffering.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .build()

        player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    OkHttpDataSource.Factory(container.httpClient),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(ReconnectListener())
        player.addListener(StatePublisherListener())

        session = MediaSession.Builder(this, LiveStreamPlayer(player))
            .setCallback(Callback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        clearOngoingNotification()
        container.isPlayingFlow.value = false
        session.release()
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    private inner class ReconnectListener : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (generateSequence(error as Throwable?) { it.cause }
                    .any { it is io.rg2.radio.auth.SignInRequiredException }
            ) {
                container.actionMessage.value = "Sign in (Account) to listen away from home"
                return
            }
            if (reconnectAttempts >= LiveStreamBuffering.MAX_RECONNECTS) {
                Log.w(TAG, "giving up reconnect after $reconnectAttempts", error)
                return
            }
            val attempt = ++reconnectAttempts
            val waitMs = LiveStreamBuffering.reconnectDelayMs(attempt)
            Log.i(TAG, "stream error (${error.errorCodeName}); reconnect #$attempt in ${waitMs}ms")
            scope.launch {
                delay(waitMs)
                player.prepare()
                player.play()
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) reconnectAttempts = 0
        }
    }

    private inner class StatePublisherListener : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            container.isPlayingFlow.value = isPlaying
            updateOngoingAndTile(isPlaying)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val title = mediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
                ?: "RG2 Radio"
            container.activeSourceTitle.value = title
            updateOngoingAndTile(player.isPlaying)
        }
    }

    private fun updateOngoingAndTile(isPlaying: Boolean) {
        val title = container.activeSourceTitle.value.ifBlank { "RG2 Radio" }
        if (isPlaying) {
            val launchIntent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val touchIntent = PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notifBuilder = NotificationCompat.Builder(this, ONGOING_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_ongoing_radio)
                .setContentTitle(title)
                .setContentText("Streaming live")
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setContentIntent(touchIntent)

            val ongoingStatus = Status.Builder()
                .addTemplate(title)
                .build()
            OngoingActivity.Builder(applicationContext, ONGOING_NOTIFICATION_ID, notifBuilder)
                .setStaticIcon(R.drawable.ic_ongoing_radio)
                .setTouchIntent(touchIntent)
                .setStatus(ongoingStatus)
                .build()
                .apply(applicationContext)

            getSystemService(NotificationManager::class.java)
                ?.notify(ONGOING_NOTIFICATION_ID, notifBuilder.build())
        } else {
            clearOngoingNotification()
        }
        runCatching {
            TileService.getUpdater(this).requestUpdate(RadioWearTileService::class.java)
        }
    }

    private fun clearOngoingNotification() {
        getSystemService(NotificationManager::class.java)?.cancel(ONGOING_NOTIFICATION_ID)
    }

    private fun ensureOngoingChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            ONGOING_CHANNEL_ID,
            "Live Stream",
            NotificationManager.IMPORTANCE_LOW,
        )
        nm.createNotificationChannel(ch)
    }

    private inner class Callback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val base = container.settings.streamBaseUrl
            val duck = container.settings.serverDuckEnabled
            val resolved = mediaItems.map { item ->
                val fav = Favorite.fromMediaId(item.mediaId)
                when {
                    fav != null -> {
                        tune(fav)
                        streamItem(fav, StreamUrls.fm(base, duck))
                    }
                    item.mediaId == LIVE_DUCK_ID ->
                        simpleItem(LIVE_DUCK_ID, StreamUrls.fm(base, serverDuck = true), "FM Stereo Duck")
                    item.mediaId == WX_ID ->
                        simpleItem(WX_ID, StreamUrls.wx(base), "NOAA Weather")
                    item.mediaId.startsWith(MULTI_PREFIX) -> {
                        val mount = item.mediaId.removePrefix(MULTI_PREFIX)
                        val title = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
                            ?: mount
                        simpleItem(item.mediaId, StreamUrls.multiFm(base, mount), title)
                    }
                    item.mediaId.startsWith(SCANNER_PREFIX) ||
                        item.mediaId.startsWith(ARCHIVE_PREFIX) -> scannerItem(item)
                    item.mediaId == LIVE_ID ->
                        simpleItem(LIVE_ID, StreamUrls.fm(base, duck), if (duck) "FM Stereo Duck" else "Radio")
                    item.localConfiguration != null -> item
                    else -> simpleItem(LIVE_ID, StreamUrls.fm(base, duck), "Radio")
                }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    private fun tune(fav: Favorite) {
        scope.launch {
            runCatching { api.tune(TuneRequest(freq = fav.freq, band = fav.band)) }
                .onSuccess { if (it.ok) Log.i(TAG, "tuned ${fav.label}") else Log.w(TAG, "tune rejected: ${it.error}") }
                .onFailure {
                    Log.w(TAG, "tune failed", it)
                    if (it is AdminRequiredException || it is io.rg2.radio.auth.SignInRequiredException) {
                        container.actionMessage.value = it.message
                    }
                }
        }
    }

    private fun streamItem(fav: Favorite, url: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(fav.mediaId)
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(fav.label)
                    .setStation(fav.label)
                    .setSubtitle(fav.sublabel)
                    .setIsPlayable(true)
                    .build(),
            )
            .build()

    private fun simpleItem(mediaId: String, url: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setStation(title).setIsPlayable(true).build(),
            )
            .build()

    private fun scannerItem(item: MediaItem): MediaItem {
        val uri = item.requestMetadata.mediaUri ?: return item
        return item.buildUpon().setUri(uri).build()
    }

    companion object {
        private const val TAG = "WearPlaybackService"
        private const val ONGOING_CHANNEL_ID = "rg2_wear_ongoing"
        private const val ONGOING_NOTIFICATION_ID = 4102

        const val SCANNER_PREFIX = "scanner:"
        const val ARCHIVE_PREFIX = "archive:"
        const val MULTI_PREFIX = "multi:"
        const val LIVE_ID = "live"
        const val LIVE_DUCK_ID = "live_duck"
        const val WX_ID = "wx"
    }
}
