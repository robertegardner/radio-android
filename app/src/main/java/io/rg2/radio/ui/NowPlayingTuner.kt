package io.rg2.radio.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.rg2.radio.BuildConfig
import io.rg2.radio.audio.StereoLevels
import io.rg2.radio.data.Band
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.trackArtist
import io.rg2.radio.data.trackTitle
import io.rg2.radio.ui.theme.Amber
import io.rg2.radio.ui.theme.AmberDim
import io.rg2.radio.ui.theme.RadioSurface
import io.rg2.radio.ui.theme.SignalBad
import io.rg2.radio.ui.theme.SignalGood
import io.rg2.radio.ui.theme.SignalWarn
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun StatusHeader(state: Polled<NowPlaying>) {
    val (dot, label) = when {
        state.data != null -> SignalGood to "ON AIR"
        state.error != null -> SignalBad to "OFFLINE"
        else -> SignalWarn to "CONNECTING"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(
                text = "RG2 RADIO",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 4.sp,
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHA}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
            )
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            letterSpacing = 2.sp,
        )
    }
}

@Composable
internal fun TunerDisplay(
    np: NowPlaying?,
    artworkUrl: String?,
    levelsFlow: StateFlow<StereoLevels>,
    metersActive: Boolean,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(24.dp),
    ) {
        Box {
            // Album art behind the panel (music only), under a scrim so the
            // amber readout and text stay legible.
            if (artworkUrl != null) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    RadioSurface.copy(alpha = 0.62f),
                                    RadioSurface.copy(alpha = 0.90f),
                                ),
                            ),
                        ),
                )
            }

            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BandChip(np?.band)
                    Spacer(Modifier.weight(1f))
                    // The backend gates `pilot` on FM + stereo mode + a fresh
                    // 19 kHz lock, so it alone means "really receiving stereo".
                    StereoLed(lit = np?.pilot == true)
                }

                val unit = when (np?.band) {
                    Band.AM -> "kHz"
                    Band.FM -> "MHz"
                    null -> ""
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = np?.freq ?: "—––.–",
                        color = Amber,
                        fontSize = 60.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                    if (unit.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = unit,
                            color = Amber,
                            fontSize = 18.sp,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }

                Text(
                    text = np.stationName(),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                np.placeLine()?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                LevelMeters(levelsFlow, metersActive)
            }
        }
    }
}

/** Classic tuner STEREO lamp: lit only on a true FM pilot lock. */
@Composable
internal fun StereoLed(lit: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .then(
                    if (lit) Modifier.background(Amber)
                    else Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                ),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "STEREO",
            color = if (lit) Amber else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * L/R channel level meters fed by the player's PCM tap ([StereoLevels]) —
 * genuinely independent needles when the stream is stereo, identical on mono.
 * Collects the ~30 Hz level flow HERE so only the two bars recompose per
 * audio buffer, not the whole screen. [active] is false when paused or when
 * the shared player is on a scanner stream — meters rest at zero.
 */
@Composable
internal fun LevelMeters(levelsFlow: StateFlow<StereoLevels>, active: Boolean) {
    val levels by levelsFlow.collectAsStateWithLifecycle()
    val shown = if (active) levels else StereoLevels.ZERO
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        MeterBar("L", shown.left)
        MeterBar("R", shown.right)
    }
}

@Composable
internal fun MeterBar(label: String, level: Float) {
    val animated by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 70),
        label = "meter$label",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(14.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(animated)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.horizontalGradient(listOf(AmberDim, Amber))),
            )
        }
    }
}

/**
 * Dedicated, static "what's playing and how we know" tile between the tuner and
 * the captions/visualizer. Shows the derived artist/title, a badge declaring the
 * identification source (RDS / Chromaprint / Lyric match), and the raw RDS feed
 * so the live broadcast data is always visible.
 */
@Composable
internal fun TrackIdTile(np: NowPlaying?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val title = np?.trackTitle()
            val artist = np?.trackArtist()
            val source = np?.track?.source

            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("TRACK ID")
                Spacer(Modifier.weight(1f))
                SourceBadge(source)
            }

            if (title != null || artist != null) {
                title?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                artist?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                np?.track?.album?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = "No song identified yet",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 15.sp,
                )
            }

            RdsReadout(np)
        }
    }
}

/** Badge naming the identification source, or "—" when nothing is identified. */
@Composable
internal fun SourceBadge(source: String?) {
    val label = when (source) {
        "rds" -> "RDS"
        "acoustid" -> "CHROMAPRINT"
        "lyrics" -> "LYRIC MATCH"
        else -> "—"
    }
    val identified = source != null
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (identified) Modifier.background(Amber)
                else Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = if (identified) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            letterSpacing = 1.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Raw RDS feed (PS / RadioText / program type) so live broadcast data is always visible. */
@Composable
internal fun RdsReadout(np: NowPlaying?) {
    val rds = np?.rds ?: return
    val ps = rds.ps?.takeIf { it.isNotBlank() }
    val rt = rds.rt?.takeIf { it.isNotBlank() }
    val pty = rds.progType?.takeIf { it.isNotBlank() }
    if (ps == null && rt == null && pty == null) return

    Spacer(Modifier.height(4.dp))
    val head = listOfNotNull(ps?.let { "PS $it" }, pty?.let { "· $it" }).joinToString(" ")
    if (head.isNotBlank()) {
        Text(
            text = "RDS  $head",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    rt?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun BandChip(band: Band?) {
    val text = band?.name ?: "—"
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, Amber, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(text = text, color = Amber, fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
    }
}
