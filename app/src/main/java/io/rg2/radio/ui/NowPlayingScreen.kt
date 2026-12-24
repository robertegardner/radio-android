package io.rg2.radio.ui

import android.content.ComponentName
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.rg2.radio.DuckMode
import io.rg2.radio.RadioApp
import io.rg2.radio.audio.DuckState
import io.rg2.radio.audio.DuckStatus
import io.rg2.radio.audio.StereoLevels
import io.rg2.radio.data.Band
import io.rg2.radio.data.Favorite
import io.rg2.radio.data.Favorites
import io.rg2.radio.data.FmModeState
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.Station
import io.rg2.radio.data.Stations
import io.rg2.radio.data.StreamUrls
import io.rg2.radio.playback.PlaybackService
import io.rg2.radio.ui.theme.Amber
import io.rg2.radio.ui.theme.SignalBad
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Route: connects the MediaController + ViewModel to the stateless screen.
// ---------------------------------------------------------------------------

@Composable
fun NowPlayingRoute(
    modifier: Modifier = Modifier,
    posture: FoldingPosture = FoldingPosture.FLAT,
    onOpenWeather: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as RadioApp
    val container = app.container
    val viewModel: NowPlayingViewModel = viewModel(factory = NowPlayingViewModel.factory(app))

    val controller = rememberMediaController()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val artworkUrl by viewModel.artworkUrl.collectAsStateWithLifecycle()
    val stations by viewModel.stations.collectAsStateWithLifecycle()
    val bitrate by viewModel.bitrate.collectAsStateWithLifecycle()
    val wxAlert by viewModel.wxAlert.collectAsStateWithLifecycle()
    val fmMode by viewModel.fmMode.collectAsStateWithLifecycle()
    val fmModeBusy by viewModel.fmModeBusy.collectAsStateWithLifecycle()

    val audioSessionId by container.audioSession.collectAsStateWithLifecycle()
    val duckMode by container.duckMode.collectAsStateWithLifecycle()
    val duckEnabled by container.duckEnabled.collectAsStateWithLifecycle()
    val duckStatus by container.duckStatus.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshStackAndFmMode()
    }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isRadioSource by remember { mutableStateOf(true) }
    var captionsOn by rememberSaveable { mutableStateOf(true) }
    var vizStyleName by rememberSaveable { mutableStateOf(VizStyle.BARS.name) }
    val vizStyle = VizStyle.valueOf(vizStyleName)

    val actionMsg by container.actionMessage.collectAsStateWithLifecycle()
    LaunchedEffect(actionMsg) {
        actionMsg?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
            container.actionMessage.value = null
        }
    }
    val authHint by container.authHint.collectAsStateWithLifecycle()

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        fun sync() {
            isPlaying = c.isPlaying
            isBuffering = c.playbackState == Player.STATE_BUFFERING
            val id = c.currentMediaItem?.mediaId
            isRadioSource = id?.startsWith(PlaybackService.SCANNER_PREFIX) != true &&
                id?.startsWith(PlaybackService.ARCHIVE_PREFIX) != true
        }
        sync()
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) = sync()
            override fun onPlaybackStateChanged(state: Int) = sync()
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) = sync()
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }

    Column(modifier) {
        authHint?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
        }
        wxAlert?.active?.let { active ->
            Surface(
                color = SignalBad,
                modifier = Modifier
                    .fillMaxWidth()
                    .adaptiveInteractive()
                    .clickable { onOpenWeather() },
            ) {
                Text(
                    text = "WX ALERT · ${active.event} — tap for NOAA",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
        NowPlayingScreen(
            modifier = Modifier.weight(1f),
            posture = posture,
            state = nowPlaying,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            enabled = controller != null,
            artworkUrl = artworkUrl,
            stations = stations,
            bitrate = bitrate,
            stereoLevels = container.stereoLevels,
            metersActive = isPlaying && isRadioSource,
            captionsOn = captionsOn,
            onToggleCaptions = { captionsOn = it },
            vizStyle = vizStyle,
            onVizStyleChange = { vizStyleName = it.name },
            audioSessionId = audioSessionId,
            duckMode = duckMode,
            duckEnabled = duckEnabled,
            duckStatus = duckStatus,
            onSelectDuckMode = { mode ->
                val wasServer = duckMode == DuckMode.SERVER_STEREO
                container.setDuckMode(mode)
                val nowServer = mode == DuckMode.SERVER_STEREO
                if (wasServer != nowServer && controller != null && isRadioSource) {
                    val mediaId = if (nowServer) PlaybackService.LIVE_DUCK_ID else Favorites.LIVE_ID
                    val item = MediaItem.Builder()
                        .setMediaId(mediaId)
                        .setRequestMetadata(
                            MediaItem.RequestMetadata.Builder()
                                .setMediaUri(StreamUrls.fm(container.settings.streamBaseUrl, nowServer).toUri())
                                .build(),
                        )
                        .build()
                    controller.setMediaItem(item)
                    controller.prepare()
                    controller.play()
                }
            },
            onToggleDuck = { container.setDuckEnabled(it) },
            fmMode = fmMode,
            fmModeBusy = fmModeBusy,
            onToggleFmMode = {
                val target = if (fmMode?.mode == "multi") "single" else "multi"
                viewModel.setFmMode(target)
            },
            onSelectMultiStation = { mount, label ->
                val c = controller ?: return@NowPlayingScreen
                val item = MediaItem.Builder()
                    .setMediaId(PlaybackService.MULTI_PREFIX + mount)
                    .setMediaMetadata(
                        androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(label.ifBlank { mount })
                            .setStation(label.ifBlank { mount })
                            .build(),
                    )
                    .build()
                c.setMediaItem(item)
                c.prepare()
                c.play()
            },
            onSetStereo = viewModel::setStereo,
            onSetAntenna = viewModel::setAntenna,
            onSetBitrate = viewModel::setBitrate,
            onPlayPause = {
                val c = controller ?: return@NowPlayingScreen
                when {
                    c.currentMediaItem == null -> {
                        val id = if (duckMode == DuckMode.SERVER_STEREO) PlaybackService.LIVE_DUCK_ID else Favorites.LIVE_ID
                        c.setMediaItem(MediaItem.Builder().setMediaId(id).build())
                        c.prepare()
                        c.play()
                    }
                    c.isPlaying -> c.pause()
                    else -> c.play()
                }
            },
            onSelectFavorite = { fav ->
                val c = controller ?: return@NowPlayingScreen
                c.setMediaItem(MediaItem.Builder().setMediaId(fav.mediaId).build())
                c.prepare()
                c.play()
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Stateless screen.
// ---------------------------------------------------------------------------

@Composable
internal fun NowPlayingScreen(
    posture: FoldingPosture,
    state: Polled<NowPlaying>,
    isPlaying: Boolean,
    isBuffering: Boolean,
    enabled: Boolean,
    artworkUrl: String?,
    stations: Polled<Stations>,
    bitrate: String?,
    stereoLevels: StateFlow<StereoLevels>,
    metersActive: Boolean,
    captionsOn: Boolean,
    onToggleCaptions: (Boolean) -> Unit,
    vizStyle: VizStyle,
    onVizStyleChange: (VizStyle) -> Unit,
    audioSessionId: Int,
    duckMode: DuckMode,
    duckEnabled: Boolean,
    duckStatus: DuckStatus,
    onSelectDuckMode: (DuckMode) -> Unit,
    onToggleDuck: (Boolean) -> Unit,
    fmMode: FmModeState?,
    fmModeBusy: Boolean,
    onToggleFmMode: () -> Unit,
    onSelectMultiStation: (String, String) -> Unit,
    onSetStereo: (Boolean) -> Unit,
    onSetAntenna: (String) -> Unit,
    onSetBitrate: (String) -> Unit,
    onPlayPause: () -> Unit,
    onSelectFavorite: (Favorite) -> Unit,
    modifier: Modifier = Modifier,
) {
    val np = state.data
    AdaptiveTwoPane(
        modifier = modifier.background(MaterialTheme.colorScheme.background),
        posture = posture,
        primaryPane = { paneMod ->
            val scroll = rememberScrollState()
            Box(paneMod) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    StatusHeader(state)
                    TunerDisplay(np, artworkUrl, stereoLevels, metersActive)
                    RfControls(
                        np = np,
                        bitrate = bitrate,
                        onSetStereo = onSetStereo,
                        onSetAntenna = onSetAntenna,
                        onSetBitrate = onSetBitrate,
                    )
                    // Duck mode selector: Off · Server stereo (/fm-duck.mp3) · Local FFT
                    val context = LocalContext.current
                    val micPermissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission(),
                    ) { granted -> if (granted) onSelectDuckMode(DuckMode.LOCAL_CLASSIFIER) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "TALK DUCKING",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            letterSpacing = 2.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DuckMode.entries.forEach { mode ->
                                val isDuckedNow = mode == DuckMode.LOCAL_CLASSIFIER &&
                                    duckMode == DuckMode.LOCAL_CLASSIFIER &&
                                    duckStatus.active && duckStatus.state == DuckState.TALK
                                FilterChip(
                                    selected = duckMode == mode,
                                    onClick = {
                                        if (mode == DuckMode.LOCAL_CLASSIFIER &&
                                            duckMode != DuckMode.LOCAL_CLASSIFIER &&
                                            !hasRecordPermission(context)
                                        ) {
                                            micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            onSelectDuckMode(mode)
                                        }
                                    },
                                    label = {
                                        Text(
                                            if (isDuckedNow) "Local · Ducked" else mode.label,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    },
                                    modifier = Modifier.adaptiveInteractive(),
                                )
                            }
                        }
                        when (duckMode) {
                            DuckMode.SERVER_STEREO -> Text(
                                text = "duck: server stereo relay (/fm-duck.mp3)",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                            DuckMode.LOCAL_CLASSIFIER -> {
                                val line = when {
                                    duckStatus.active ->
                                        "duck: %s · score %.2f%s".format(
                                            duckStatus.state.name.lowercase(),
                                            duckStatus.score,
                                            if (duckStatus.state == DuckState.TALK) " · volume ducked" else "",
                                        )
                                    duckStatus.note != null -> "duck: ${duckStatus.note}"
                                    else -> "duck: waiting for playback"
                                }
                                Text(
                                    text = line,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            DuckMode.OFF -> Unit
                        }
                    }
                    TrackIdTile(np)
                    ProgramPane(
                        np = np,
                        captionsOn = captionsOn,
                        onToggleCaptions = onToggleCaptions,
                        vizStyle = vizStyle,
                        onVizStyleChange = onVizStyleChange,
                        isPlaying = isPlaying,
                        audioSessionId = audioSessionId,
                    )
                    TransportButton(
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        enabled = enabled,
                        onClick = onPlayPause,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
                VerticalScrollIndicator(scroll, Modifier.align(Alignment.CenterEnd))
            }
        },
        secondaryPane = { paneMod ->
            val scroll = rememberScrollState()
            Box(paneMod) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    fmMode?.let { fm ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "FM MODE · ${fm.mode.uppercase()}",
                                    color = Amber,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                FilterChip(
                                    selected = fm.mode == "multi",
                                    onClick = onToggleFmMode,
                                    enabled = !fmModeBusy,
                                    label = {
                                        Text(
                                            if (fm.mode == "multi") "Switch to Single" else "Switch to Multi-FM",
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    },
                                    modifier = Modifier.adaptiveInteractive(),
                                )
                                if (fm.mode == "multi" && fm.stations.isNotEmpty()) {
                                    fm.stations.forEach { st ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .adaptiveInteractive()
                                                .clickable(enabled = enabled) {
                                                    onSelectMultiStation(st.mount, st.label)
                                                },
                                        ) {
                                            Text(
                                                text = "${st.label.ifBlank { st.freq }} · ${st.mount}",
                                                modifier = Modifier.padding(12.dp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    PresetsSection(
                        activeFavorite = np.activeFavorite(),
                        enabled = enabled,
                        onSelect = onSelectFavorite,
                    )
                    StationsSection(
                        stations = stations,
                        np = np,
                        enabled = enabled,
                        onSelect = onSelectFavorite,
                    )
                }
                VerticalScrollIndicator(scroll, Modifier.align(Alignment.CenterEnd))
            }
        },
    )
}

// ---------------------------------------------------------------------------
// MediaController binding.
// ---------------------------------------------------------------------------

@Composable
internal fun rememberMediaController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            { runCatching { controller = future.get() } },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            MediaController.releaseFuture(future)
            controller = null
        }
    }
    return controller
}

// ---------------------------------------------------------------------------
// NowPlaying display helpers.
// ---------------------------------------------------------------------------

/** Whether [station] matches the currently-tuned band/freq. */
internal fun NowPlaying?.isTunedTo(station: Station): Boolean {
    val np = this ?: return false
    val f = np.freq?.toDoubleOrNull() ?: return false
    if (np.band != station.band) return false
    val epsilon = if (station.band == Band.AM) 0.5 else 0.05
    return abs(station.tuneFreq - f) < epsilon
}

internal fun NowPlaying?.stationName(): String {
    val np = this ?: return "—"
    // Prefer the stable FCC call sign; the RDS PS is often a scrolling/dynamic
    // field (e.g. "KGMOit") that flickers if shown as the station identity.
    return np.fcc?.call?.takeIf { it.isNotBlank() }
        ?: np.rds?.ps?.takeIf { it.isNotBlank() }
        ?: "—"
}

internal fun NowPlaying?.placeLine(): String? {
    val np = this ?: return null
    return listOfNotNull(np.fcc?.city, np.fcc?.state).joinToString(", ").takeIf { it.isNotBlank() }
}

internal fun NowPlaying?.activeFavorite(): Favorite? {
    val np = this ?: return null
    val f = np.freq?.toDoubleOrNull() ?: return null
    return Favorites.SEED.firstOrNull { it.band == np.band && abs(it.freq - f) < 0.05 }
}
