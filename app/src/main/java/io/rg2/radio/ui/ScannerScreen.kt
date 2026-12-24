package io.rg2.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import io.rg2.radio.BuildConfig
import io.rg2.radio.RadioApp
import io.rg2.radio.data.AtcPreset
import io.rg2.radio.data.EmsFeed
import io.rg2.radio.data.P25ArchiveCall
import io.rg2.radio.data.P25FilterState
import io.rg2.radio.data.R2State
import io.rg2.radio.data.ScannerCatalog
import io.rg2.radio.data.ScannerSource
import io.rg2.radio.ui.theme.Amber
import io.rg2.radio.ui.theme.SignalBad
import io.rg2.radio.ui.theme.SignalGood
import io.rg2.radio.ui.theme.SignalWarn
import kotlinx.coroutines.delay

private val MoswinGreen = Color(0xFF6DF09B)

@Composable
fun ScannerRoute(
    modifier: Modifier = Modifier,
    posture: FoldingPosture = FoldingPosture.FLAT,
    onTextFocusChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as RadioApp
    val vm: ScannerViewModel = viewModel(factory = ScannerViewModel.factory(app))
    val controller = rememberMediaController()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val r2State by vm.r2State.collectAsStateWithLifecycle()

    var isPlaying by remember { mutableStateOf(false) }
    var showFilterDialog by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        fun sync() { isPlaying = c.isPlaying }
        sync()
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) = sync()
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }

    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        vm.playback.collect { cmd ->
            when (cmd) {
                is ScannerPlayback.Play -> {
                    val item = MediaItem.Builder()
                        .setMediaId(cmd.mediaId)
                        .setRequestMetadata(
                            MediaItem.RequestMetadata.Builder().setMediaUri(cmd.url.toUri()).build(),
                        )
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(cmd.title)
                                .setStation(cmd.title)
                                .setArtist(cmd.subtitle)
                                .build(),
                        )
                        .build()
                    c.setMediaItem(item)
                    c.prepare()
                    c.play()
                }
                ScannerPlayback.Stop -> c.pause()
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.refreshAll()
        while (true) {
            delay(CALL_REFRESH_MS)
            vm.refreshArchiveCalls()
        }
    }

    ScannerScreen(
        modifier = modifier,
        posture = posture,
        ui = ui,
        r2State = r2State,
        isPlaying = isPlaying,
        controlsEnabled = controller != null,
        showFilterDialog = showFilterDialog,
        onToggleFilterDialog = { showFilterDialog = it },
        onSelectEmsFeed = vm::selectEmsFeed,
        onSelectAviationTab = vm::selectAviationTab,
        onTuneAtcPreset = vm::tuneAtcPreset,
        onTuneAtcDirect = vm::tuneAtcDirect,
        onSetLatch = vm::setLatchMode,
        onSetFilterDefault = vm::setFilterDefault,
        onToggleTalkgroup = vm::toggleTalkgroupFilter,
        onSearchQueryChange = vm::updateSearchQuery,
        onSearchSubmit = vm::searchArchive,
        onPlayArchiveCall = vm::playArchiveCall,
        onRefresh = vm::refreshAll,
        onTextFocusChanged = onTextFocusChanged,
        onPlayPause = {
            val c = controller ?: return@ScannerScreen
            when {
                c.currentMediaItem == null -> vm.selectEmsFeed(ui.emsFeed)
                c.isPlaying -> c.pause()
                else -> c.play()
            }
        },
    )
}

@Composable
fun ScannerScreen(
    ui: ScannerUiState,
    r2State: Polled<R2State>,
    isPlaying: Boolean,
    controlsEnabled: Boolean,
    showFilterDialog: Boolean,
    onToggleFilterDialog: (Boolean) -> Unit,
    onSelectEmsFeed: (EmsFeed) -> Unit,
    onSelectAviationTab: () -> Unit,
    onTuneAtcPreset: (AtcPreset) -> Unit,
    onTuneAtcDirect: (String) -> Unit,
    onSetLatch: (Boolean) -> Unit,
    onSetFilterDefault: (String) -> Unit,
    onToggleTalkgroup: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onPlayArchiveCall: (P25ArchiveCall) -> Unit,
    onRefresh: () -> Unit,
    onTextFocusChanged: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    modifier: Modifier = Modifier,
    posture: FoldingPosture = FoldingPosture.FLAT,
) {
    var directFreq by rememberSaveable { mutableStateOf("") }

    if (showFilterDialog) {
        TalkgroupFilterDialog(
            filter = ui.filterState,
            onDismiss = { onToggleFilterDialog(false) },
            onSetDefault = onSetFilterDefault,
            onToggleTalkgroup = onToggleTalkgroup,
        )
    }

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
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ScannerHeader(r2State, onRefresh = onRefresh, onOpenFilter = { onToggleFilterDialog(true) })

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = ui.source == ScannerSource.MOSWIN,
                            onClick = { onSelectEmsFeed(ui.emsFeed) },
                            label = { Text("MOSWIN P25", maxLines = 1, softWrap = false) },
                            modifier = Modifier.adaptiveInteractive(),
                        )
                        FilterChip(
                            selected = ui.source == ScannerSource.AVIATION,
                            onClick = onSelectAviationTab,
                            label = { Text("Aviation", maxLines = 1, softWrap = false) },
                            modifier = Modifier.adaptiveInteractive(),
                        )
                    }

                    // Live R2 mode + latch card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val mode = r2State.data?.mode?.uppercase() ?: "CONNECTING"
                            val latched = r2State.data?.latched == true
                            Text(
                                text = "DISCONE R2 · $mode${if (latched) " · LATCHED" else ""}",
                                color = if (ui.source == ScannerSource.MOSWIN) MoswinGreen else Amber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Latch mode (skip 30m auto-return)", style = MaterialTheme.typography.bodySmall)
                                Switch(
                                    checked = ui.latchMode,
                                    onCheckedChange = onSetLatch,
                                    modifier = Modifier.adaptiveInteractive(),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onPlayPause,
                                    enabled = controlsEnabled,
                                    modifier = Modifier.adaptiveInteractive(),
                                ) {
                                    Text(if (isPlaying) "Pause" else "Listen", maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = { onToggleFilterDialog(true) },
                                    modifier = Modifier.adaptiveInteractive(),
                                ) {
                                    Text("TG Filter", maxLines = 1, softWrap = false)
                                }
                            }
                            if (ui.statusMessage.isNotBlank()) {
                                Text(ui.statusMessage, color = Amber, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    // Live feeds / presets for selected mode
                    if (ui.source == ScannerSource.MOSWIN) {
                        Text("Live P25 Feeds", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScannerCatalog.EMS_FEEDS.forEach { feed ->
                                FilterChip(
                                    selected = ui.emsFeed.slug == feed.slug,
                                    onClick = { onSelectEmsFeed(feed) },
                                    label = { Text(feed.name, maxLines = 1, softWrap = false) },
                                    enabled = controlsEnabled && !ui.busy,
                                    modifier = Modifier.adaptiveInteractive(),
                                )
                            }
                        }
                    } else {
                        Text("Air-Band Presets (/api/atc-presets)", style = MaterialTheme.typography.titleSmall)
                        ui.atcPresets.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { preset ->
                                    val active = ui.activeAtcFreq == preset.freqWithUnit
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .adaptiveInteractive()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (active) Amber.copy(alpha = 0.22f)
                                                else MaterialTheme.colorScheme.surface,
                                            )
                                            .border(
                                                1.dp,
                                                if (active) Amber else MaterialTheme.colorScheme.outlineVariant,
                                                RoundedCornerShape(12.dp),
                                            )
                                            .clickable(enabled = controlsEnabled && !ui.busy) {
                                                onTuneAtcPreset(preset)
                                            }
                                            .padding(12.dp),
                                    ) {
                                        Column {
                                            Text(preset.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${preset.freq} ${preset.sub.ifBlank { "AM" }}",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            )
                                        }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = directFreq,
                                onValueChange = { directFreq = it },
                                label = { Text("Direct ATC MHz") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { onTuneAtcDirect(directFreq) }),
                                modifier = Modifier.weight(1f).onFocusChanged { onTextFocusChanged(it.isFocused) },
                            )
                            Button(
                                onClick = { onTuneAtcDirect(directFreq) },
                                enabled = controlsEnabled && !ui.busy && directFreq.isNotBlank(),
                                modifier = Modifier.adaptiveInteractive(),
                            ) { Text("Tune", maxLines = 1, softWrap = false) }
                        }
                    }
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
                        .padding(20.dp)
                        .widthIn(max = 680.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("P25 ARCHIVE & TRANSCRIPTS", style = MaterialTheme.typography.titleMedium)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = ui.searchQuery,
                            onValueChange = onSearchQueryChange,
                            label = { Text("Search Whisper transcripts") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { onTextFocusChanged(it.isFocused) },
                        )
                        IconTooltipButton(
                            tooltip = "Search archive",
                            icon = Icons.Filled.Search,
                            onClick = onSearchSubmit,
                        )
                    }

                    val calls = ui.searchResults ?: ui.archiveCalls
                    if (calls.isEmpty()) {
                        Text(
                            text = if (ui.searchResults != null) "No matching calls." else "No recent P25 calls loaded yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        calls.forEach { call ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .adaptiveInteractive()
                                    .clickable(enabled = controlsEnabled) { onPlayArchiveCall(call) },
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            text = call.displayLabel,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "%.1fs".format(call.duration),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                    if (!call.transcript.isNullOrBlank()) {
                                        Text(call.transcript.orEmpty(), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                VerticalScrollIndicator(scroll, Modifier.align(Alignment.CenterEnd))
            }
        },
    )
}

@Composable
private fun ScannerHeader(
    r2State: Polled<R2State>,
    onRefresh: () -> Unit,
    onOpenFilter: () -> Unit,
) {
    val dot = when {
        r2State.error != null -> SignalBad
        r2State.data != null -> SignalGood
        else -> SignalWarn
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "RG2 SCANNER",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "V2 P25 · ATC · v${BuildConfig.VERSION_NAME}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
        }
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        IconTooltipButton(tooltip = "Talkgroup filter", icon = Icons.Filled.FilterList, onClick = onOpenFilter)
        IconTooltipButton(tooltip = "Refresh scanner", icon = Icons.Filled.Refresh, onClick = onRefresh)
    }
}

@Composable
private fun TalkgroupFilterDialog(
    filter: P25FilterState?,
    onDismiss: () -> Unit,
    onSetDefault: (String) -> Unit,
    onToggleTalkgroup: (Int) -> Unit,
) {
    DismissibleDialog(onDismiss = onDismiss, title = "Live Talkgroup Filter") {
        if (filter == null) {
            Text("Talkgroup filter unavailable.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filter.default == "play",
                    onClick = { onSetDefault("play") },
                    label = { Text("Default: Play", maxLines = 1, softWrap = false) },
                    modifier = Modifier.adaptiveInteractive(),
                )
                FilterChip(
                    selected = filter.default == "mute",
                    onClick = { onSetDefault("mute") },
                    label = { Text("Default: Mute", maxLines = 1, softWrap = false) },
                    modifier = Modifier.adaptiveInteractive(),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                filter.talkgroups.take(20).forEach { tg ->
                    val effective = filter.tg[tg.tgid.toString()] ?: filter.default
                    val playing = effective == "play"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .adaptiveInteractive()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onToggleTalkgroup(tg.tgid) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tg.label.ifBlank { "TG ${tg.tgid}" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${tg.calls24h} calls / 24h",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            if (playing) "PLAY" else "MUTE",
                            color = if (playing) MoswinGreen else SignalBad,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        Button(onClick = onDismiss, modifier = Modifier.adaptiveInteractive()) {
            Text("Done", maxLines = 1, softWrap = false)
        }
    }
}

private const val CALL_REFRESH_MS = 10_000L
