package io.rg2.radio.wear.ui

import android.content.ComponentName
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.Favorite
import io.rg2.radio.data.Favorites
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.R2State
import io.rg2.radio.data.Station
import io.rg2.radio.data.WxAlertState
import io.rg2.radio.data.toFavorite
import io.rg2.radio.data.trackArtist
import io.rg2.radio.data.trackTitle
import io.rg2.radio.wear.BuildConfig
import io.rg2.radio.wear.WearApp
import io.rg2.radio.wear.playback.WearPlaybackService
import io.rg2.radio.wear.ui.theme.SignalBad

@Composable
fun RadioWearApp(
    quickAction: String? = null,
    onQuickActionConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as WearApp
    val vm: WearViewModel = viewModel(factory = WearViewModel.factory(app))

    var showAccount by remember { mutableStateOf(false) }
    if (showAccount) {
        WearAccountScreen(onDone = { showAccount = false })
        return
    }

    val controller = rememberWearController()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nowPlaying by vm.nowPlaying.collectAsStateWithLifecycle()
    val r2State by vm.r2State.collectAsStateWithLifecycle()
    val wxAlert by vm.wxAlert.collectAsStateWithLifecycle()
    val actionMessage by app.container.actionMessage.collectAsStateWithLifecycle()

    var isPlaying by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }

    LaunchedEffect(quickAction) {
        if (!quickAction.isNullOrBlank()) {
            vm.handleQuickAction(quickAction)
            onQuickActionConsumed()
        }
    }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        fun sync() {
            isPlaying = c.isPlaying
            if (c.isPlaying) starting = false
        }
        sync()
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) = sync()
            override fun onPlaybackStateChanged(state: Int) = sync()
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }

    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        vm.playback.collect { cmd ->
            starting = true
            val item = when (cmd) {
                is WearPlayback.PlayFavorite ->
                    MediaItem.Builder().setMediaId(cmd.favorite.mediaId).build()
                is WearPlayback.PlayDirect ->
                    MediaItem.Builder()
                        .setMediaId(cmd.mediaId)
                        .setMediaMetadata(
                            MediaMetadata.Builder().setTitle(cmd.title).setStation(cmd.title).build(),
                        )
                        .build()
                is WearPlayback.PlayStream ->
                    MediaItem.Builder()
                        .setMediaId(cmd.mediaId)
                        .setRequestMetadata(
                            MediaItem.RequestMetadata.Builder().setMediaUri(cmd.url.toUri()).build(),
                        )
                        .setMediaMetadata(
                            MediaMetadata.Builder().setTitle(cmd.title).setStation(cmd.title).build(),
                        )
                        .build()
            }
            c.setMediaItem(item)
            c.prepare()
            c.play()
        }
    }

    WearHomeContent(
        ui = ui,
        nowPlaying = nowPlaying,
        r2State = r2State,
        wxAlert = wxAlert,
        isPlaying = isPlaying,
        connecting = starting && !isPlaying,
        controlsEnabled = controller != null,
        bannerMessage = actionMessage ?: ui.message,
        onPlayPause = {
            val c = controller ?: return@WearHomeContent
            when {
                c.currentMediaItem == null -> vm.playLiveFm()
                c.isPlaying -> c.pause()
                else -> c.play()
            }
        },
        onSelectSection = vm::selectSection,
        onToggleDuck = vm::toggleServerDuck,
        onPlayFavorite = vm::playFavorite,
        onLoadStations = vm::loadStations,
        onToggleFmMode = vm::toggleFmMode,
        onPlayMultiStation = vm::playMultiStation,
        onPlayEmsAll = vm::playEmsAll,
        onPlayEmsFiltered = vm::playEmsFiltered,
        onToggleTalkgroup = vm::toggleTalkgroupFilter,
        onPlayArchiveClip = vm::playArchiveClip,
        onTuneAtc = { vm.tuneAtc(it) },
        onPlayWeather = vm::playWeather,
        onOpenAccount = { showAccount = true },
    )
}

/**
 * Stateless Wear OS UI so Robolectric Compose tests can render and assert every
 * section directly without binding a live MediaController.
 */
@Composable
fun WearHomeContent(
    ui: WearUiState,
    nowPlaying: NowPlaying?,
    r2State: R2State?,
    wxAlert: WxAlertState?,
    isPlaying: Boolean,
    connecting: Boolean,
    controlsEnabled: Boolean,
    bannerMessage: String,
    onPlayPause: () -> Unit,
    onSelectSection: (WearSection) -> Unit,
    onToggleDuck: () -> Unit,
    onPlayFavorite: (Favorite) -> Unit,
    onLoadStations: () -> Unit,
    onToggleFmMode: () -> Unit,
    onPlayMultiStation: (String, String) -> Unit,
    onPlayEmsAll: () -> Unit,
    onPlayEmsFiltered: () -> Unit,
    onToggleTalkgroup: (Int) -> Unit,
    onPlayArchiveClip: (P25ArchiveCall) -> Unit,
    onTuneAtc: (AtcPreset) -> Unit,
    onPlayWeather: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val listState = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
        ) {
            // Active severe weather alert banner always floats above hero.
            wxAlert?.active?.let { alert ->
                item {
                    Chip(
                        label = {
                            Text(
                                text = "WX: ${alert.event}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = { Text("Tap to listen NOAA", maxLines = 1) },
                        onClick = onPlayWeather,
                        colors = ChipDefaults.chipColors(
                            backgroundColor = SignalBad,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item { NowPlayingHeader(nowPlaying, bannerMessage, connecting) }

            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onPlayPause,
                        enabled = controlsEnabled,
                    ) {
                        Text(if (isPlaying) "❚❚" else "▶")
                    }
                    CompactChip(
                        label = { Text(if (ui.serverDuckEnabled) "DUCK ON" else "DUCK") },
                        onClick = onToggleDuck,
                        colors = if (ui.serverDuckEnabled) {
                            ChipDefaults.primaryChipColors()
                        } else {
                            ChipDefaults.secondaryChipColors()
                        },
                    )
                }
            }

            // Compact section switcher keeps the watch list short and snappy.
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    WearSection.entries.forEach { sec ->
                        val active = ui.section == sec
                        CompactChip(
                            label = {
                                Text(
                                    text = when (sec) {
                                        WearSection.RADIO -> "FM"
                                        WearSection.SCANNER -> "P25"
                                        WearSection.WEATHER -> "WX"
                                    },
                                    maxLines = 1,
                                )
                            },
                            onClick = { onSelectSection(sec) },
                            colors = if (active) {
                                ChipDefaults.primaryChipColors()
                            } else {
                                ChipDefaults.secondaryChipColors()
                            },
                        )
                    }
                }
            }

            when (ui.section) {
                WearSection.RADIO -> {
                    item { ListHeader { Text("RADIO") } }
                    items(Favorites.SEED) { fav ->
                        SourceChip(
                            label = fav.label,
                            secondary = fav.sublabel,
                            active = ui.activeMediaId == fav.mediaId,
                            enabled = controlsEnabled,
                            onClick = { onPlayFavorite(fav) },
                        )
                    }

                    // Show Multi-FM switcher only if backend supports /api/fm-mode (PR #101).
                    ui.fmMode?.let { fm ->
                        item { ListHeader { Text("FM MODE · ${fm.mode.uppercase()}") } }
                        item {
                            SourceChip(
                                label = if (fm.mode == "multi") "Switch to Single" else "Switch to Multi",
                                secondary = "dx-R2 mode",
                                active = fm.mode == "multi",
                                enabled = controlsEnabled && !ui.busy,
                                onClick = onToggleFmMode,
                            )
                        }
                        if (fm.mode == "multi" && fm.stations.isNotEmpty()) {
                            items(fm.stations) { st ->
                                val mediaId = WearPlaybackService.MULTI_PREFIX + st.mount
                                SourceChip(
                                    label = st.label.ifBlank { st.freq.ifBlank { st.mount } },
                                    secondary = st.title.ifBlank { "${st.listeners} listening" },
                                    active = ui.activeMediaId == mediaId,
                                    enabled = controlsEnabled,
                                    onClick = { onPlayMultiStation(st.mount, st.label) },
                                )
                            }
                        }
                    }

                    item {
                        if (ui.stations.isEmpty()) {
                            SourceChip(
                                label = "Load Scanned",
                                secondary = "FM & AM stations",
                                active = false,
                                enabled = true,
                                onClick = onLoadStations,
                            )
                        } else {
                            ListHeader { Text("SCANNED") }
                        }
                    }
                    if (ui.stations.isNotEmpty()) {
                        items(ui.stations.take(20)) { st: Station ->
                            val fav = st.toFavorite()
                            SourceChip(
                                label = fav.label,
                                secondary = st.snrDb?.let { "%.0f dB".format(it) } ?: fav.sublabel,
                                active = ui.activeMediaId == fav.mediaId,
                                enabled = controlsEnabled,
                                onClick = { onPlayFavorite(fav) },
                            )
                        }
                    }
                }

                WearSection.SCANNER -> {
                    item {
                        val modeLabel = r2State?.let {
                            val latch = if (it.latched) " · LATCH" else ""
                            "R2 · ${it.mode.uppercase()}$latch"
                        } ?: "SCANNER"
                        ListHeader { Text(modeLabel) }
                    }
                    item {
                        SourceChip(
                            label = "EMS All",
                            secondary = "/ems.mp3",
                            active = ui.activeMediaId == WearPlaybackService.SCANNER_PREFIX + "ems:all",
                            enabled = controlsEnabled && !ui.busy,
                            onClick = onPlayEmsAll,
                        )
                    }
                    item {
                        SourceChip(
                            label = "EMS Filtered",
                            secondary = "/ems-filtered.mp3",
                            active = ui.activeMediaId == WearPlaybackService.SCANNER_PREFIX + "ems:filtered",
                            enabled = controlsEnabled && !ui.busy,
                            onClick = onPlayEmsFiltered,
                        )
                    }

                    val tgs = ui.filterState?.talkgroups.orEmpty().take(6)
                    if (tgs.isNotEmpty()) {
                        item { ListHeader { Text("FILTER TG") } }
                        items(tgs) { tg ->
                            val effective = ui.filterState?.tg?.get(tg.tgid.toString())
                                ?: ui.filterState?.default
                                ?: "play"
                            val playing = effective == "play"
                            SourceChip(
                                label = tg.label.ifBlank { "TG ${tg.tgid}" },
                                secondary = if (playing) "PLAY · ${tg.calls24h}/24h" else "MUTED · ${tg.calls24h}/24h",
                                active = playing,
                                enabled = !ui.busy,
                                onClick = { onToggleTalkgroup(tg.tgid) },
                            )
                        }
                    }

                    if (ui.recentCalls.isNotEmpty()) {
                        item { ListHeader { Text("RECENT CALLS") } }
                        items(ui.recentCalls.take(8)) { call ->
                            val mediaId = WearPlaybackService.ARCHIVE_PREFIX + call.id
                            SourceChip(
                                label = call.displayLabel,
                                secondary = call.transcript?.takeIf { it.isNotBlank() }
                                    ?: "%.1fs clip".format(call.duration),
                                active = ui.activeMediaId == mediaId,
                                enabled = controlsEnabled,
                                onClick = { onPlayArchiveClip(call) },
                            )
                        }
                    }

                    item { ListHeader { Text("AVIATION") } }
                    items(ui.atcPresets) { preset ->
                        val mediaId = WearPlaybackService.SCANNER_PREFIX + "atc:${preset.freqWithUnit}"
                        SourceChip(
                            label = preset.label,
                            secondary = "${preset.freq} · ${preset.sub.ifBlank { "AM" }}",
                            active = ui.activeMediaId == mediaId,
                            enabled = controlsEnabled && !ui.busy,
                            onClick = { onTuneAtc(preset) },
                        )
                    }
                }

                WearSection.WEATHER -> {
                    item { ListHeader { Text("NOAA WEATHER") } }
                    item {
                        SourceChip(
                            label = "Listen NOAA WX",
                            secondary = "/wx.mp3 · NWR001",
                            active = ui.activeMediaId == WearPlaybackService.WX_ID,
                            enabled = controlsEnabled,
                            onClick = onPlayWeather,
                        )
                    }
                    item {
                        Text(
                            text = when {
                                wxAlert?.active != null -> "Active: ${wxAlert.active?.event}"
                                wxAlert?.decoder == true -> "SAME decoder active · no alerts"
                                else -> "No active weather alerts"
                            },
                            style = MaterialTheme.typography.body2,
                            color = MaterialTheme.colors.onBackground,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    val recent = wxAlert?.recent.orEmpty().take(5)
                    if (recent.isNotEmpty()) {
                        item { ListHeader { Text("RECENT ALERTS") } }
                        items(recent) { a ->
                            SourceChip(
                                label = a.event.ifBlank { a.eventCode },
                                secondary = a.station.ifBlank { a.tier },
                                active = false,
                                enabled = true,
                                onClick = onPlayWeather,
                            )
                        }
                    }
                }
            }

            item {
                SourceChip(
                    label = "Account",
                    secondary = "Device-code sign in",
                    active = false,
                    enabled = true,
                    onClick = onOpenAccount,
                )
            }

            item {
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHA}",
                    color = MaterialTheme.colors.onBackground.copy(alpha = 0.5f),
                    style = MaterialTheme.typography.caption3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun NowPlayingHeader(np: NowPlaying?, message: String, connecting: Boolean) {
    val station = np?.rds?.ps?.takeIf { it.isNotBlank() }
        ?: np?.fcc?.call?.takeIf { it.isNotBlank() }
    val title = np?.trackTitle()
    val artist = np?.trackArtist()
    val freq = np?.freq

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "RG2 RADIO",
            color = MaterialTheme.colors.primary,
            style = MaterialTheme.typography.title3,
        )
        val line = when {
            title != null && artist != null -> "$artist — $title"
            title != null -> title
            station != null && freq != null -> "$station · $freq"
            station != null -> station
            freq != null -> freq
            else -> "Pick a source below"
        }
        Text(
            text = when {
                message.isNotBlank() -> message
                connecting -> "Connecting…"
                else -> line
            },
            color = MaterialTheme.colors.onBackground,
            style = MaterialTheme.typography.body2,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SourceChip(
    label: String,
    secondary: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Chip(
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = { Text(secondary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onClick = onClick,
        enabled = enabled,
        colors = if (active) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun rememberWearController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, WearPlaybackService::class.java))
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
