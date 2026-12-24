package io.rg2.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.rg2.radio.RadioApp
import io.rg2.radio.data.WxAlertState
import io.rg2.radio.playback.PlaybackService
import io.rg2.radio.ui.theme.SignalBad
import io.rg2.radio.ui.theme.SignalGood

@Composable
fun WeatherRoute(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as RadioApp
    val vm: WeatherViewModel = viewModel(factory = WeatherViewModel.factory(app))
    val controller = rememberMediaController()
    val polled by vm.alertState.collectAsStateWithLifecycle()
    val manual by vm.manualState.collectAsStateWithLifecycle()
    val alertState = manual ?: polled.data

    WeatherScreen(
        modifier = modifier,
        alertState = alertState,
        error = polled.error,
        onRefresh = vm::refresh,
        onListenWx = {
            val c = controller ?: return@WeatherScreen
            val item = MediaItem.Builder()
                .setMediaId(PlaybackService.WX_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("NOAA Weather")
                        .setStation("NWR001")
                        .build(),
                )
                .build()
            c.setMediaItem(item)
            c.prepare()
            c.play()
        },
    )
}

@Composable
fun WeatherScreen(
    alertState: WxAlertState?,
    error: String?,
    onRefresh: () -> Unit,
    onListenWx: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(20.dp)
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "NOAA WEATHER",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconTooltipButton(
                    tooltip = "Refresh alerts",
                    icon = Icons.Filled.Refresh,
                    onClick = onRefresh,
                )
            }

            alertState?.active?.let { active ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SignalBad),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "ACTIVE ALERT · ${active.eventCode}",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = active.event,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (active.station.isNotBlank()) {
                            Text(
                                text = "Station ${active.station} · Tier ${active.tier}",
                                color = Color.White.copy(alpha = 0.9f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = when {
                            alertState?.decoder == true -> "SAME Decoder Active"
                            error != null -> "Alert feed unreachable: $error"
                            else -> "NOAA Weather Radio (NWR001 · /wx.mp3)"
                        },
                        color = if (alertState?.decoder == true) SignalGood else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = onListenWx,
                        modifier = Modifier.adaptiveInteractive(),
                    ) {
                        Text("Listen Live /wx.mp3", maxLines = 1, softWrap = false)
                    }
                }
            }

            val recent = alertState?.recent.orEmpty()
            if (recent.isNotEmpty()) {
                Text("Recent SAME Alerts", style = MaterialTheme.typography.titleMedium)
                recent.forEach { a ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(a.event.ifBlank { a.eventCode }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = listOf(a.station, a.tier, a.issued).filter { it.isNotBlank() }.joinToString(" · "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
        VerticalScrollIndicator(scroll, Modifier.align(Alignment.CenterEnd))
    }
}
