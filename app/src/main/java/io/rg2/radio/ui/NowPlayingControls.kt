package io.rg2.radio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.rg2.radio.data.Antennas
import io.rg2.radio.data.Band
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.ui.theme.Amber

/**
 * RF settings mirrored from the backend web UI: antenna port, FM stereo/mono,
 * and stream bitrate. Every change restarts the stream server-side (a ~2 s
 * drop the reconnect logic rides out); current state comes from the polls, so
 * the chips light up when the backend confirms.
 */
@Composable
internal fun RfControls(
    np: NowPlaying?,
    bitrate: String?,
    onSetStereo: (Boolean) -> Unit,
    onSetAntenna: (String) -> Unit,
    onSetBitrate: (String) -> Unit,
) {
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("RF")
            Spacer(Modifier.weight(1f))
            np?.antenna?.let {
                Text(
                    text = it.uppercase(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Antennas.ALL.forEach { antenna ->
                OptionChip(
                    text = Antennas.shortLabel(antenna),
                    selected = np?.antenna == antenna,
                    // The HF+ is a separate AM-only device; FM always runs on the dx-R2.
                    enabled = np != null && (antenna != Antennas.HF_PLUS || np.band == Band.AM),
                    onClick = { onSetAntenna(antenna) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val fm = np?.band == Band.FM
            OptionChip("ST", selected = np?.stereo == true, enabled = fm) { onSetStereo(true) }
            OptionChip("MONO", selected = np?.stereo == false, enabled = fm) { onSetStereo(false) }
            Spacer(Modifier.weight(1f))
            OptionChip("128K", selected = bitrate == "128k", enabled = np != null) { onSetBitrate("128k") }
            OptionChip("256K", selected = bitrate == "256k", enabled = np != null) { onSetBitrate("256k") }
        }
    }
}

/** Small amber option chip: filled when selected, outlined otherwise. */
@Composable
internal fun OptionChip(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = if (selected) Amber else MaterialTheme.colorScheme.surface
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.outline
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, if (selected) Amber else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled && !selected) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            letterSpacing = 1.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Live captions (Cardinals play-by-play) when the CC toggle is on and captions
 * are available; otherwise the audio visualizer fills the space. Song/lyric
 * info lives in the tuner display, so it's preserved either way.
 */
@Composable
internal fun ProgramPane(
    np: NowPlaying?,
    captionsOn: Boolean,
    onToggleCaptions: (Boolean) -> Unit,
    vizStyle: VizStyle,
    onVizStyleChange: (VizStyle) -> Unit,
    isPlaying: Boolean,
    audioSessionId: Int,
) {
    val caption = np?.caption?.text?.takeIf { np.mode == "captions" && it.isNotBlank() }
    val showCaption = captionsOn && caption != null

    InfoCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel(if (showCaption) "LIVE CAPTIONS" else "VISUALIZER")
            Spacer(Modifier.weight(1f))
            CaptionToggle(captionsOn, onToggleCaptions)
        }
        if (showCaption) {
            Text(
                text = caption!!,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                lineHeight = 24.sp,
            )
        } else {
            VisualizerPane(
                style = vizStyle,
                onStyleChange = onVizStyleChange,
                isPlaying = isPlaying,
                audioSessionId = audioSessionId,
            )
        }
    }
}

@Composable
internal fun CaptionToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val bg = if (on) Amber else MaterialTheme.colorScheme.surface
    val fg = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, if (on) Amber else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .clickable { onChange(!on) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = if (on) "CC ON" else "CC OFF",
            color = fg,
            fontSize = 12.sp,
            letterSpacing = 1.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun InfoCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        color = Amber,
        fontSize = 11.sp,
        letterSpacing = 2.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
internal fun TransportButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glyph = MaterialTheme.colorScheme.onPrimary
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.size(88.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                isBuffering -> CircularProgressIndicator(
                    color = glyph,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(34.dp),
                )
                isPlaying -> Canvas(Modifier.size(32.dp)) { drawPause(glyph) }
                else -> Canvas(Modifier.size(34.dp)) { drawPlay(glyph) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Canvas glyphs (no icon dependency).
// ---------------------------------------------------------------------------

internal fun DrawScope.drawPlay(color: Color) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.22f, h * 0.12f)
        lineTo(w * 0.22f, h * 0.88f)
        lineTo(w * 0.86f, h * 0.50f)
        close()
    }
    drawPath(path, color)
}

internal fun DrawScope.drawPause(color: Color) {
    val w = size.width
    val h = size.height
    val barW = w * 0.24f
    drawRoundRect(
        color = color,
        topLeft = Offset(w * 0.18f, h * 0.12f),
        size = Size(barW, h * 0.76f),
        cornerRadius = CornerRadius(barW * 0.3f),
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(w * 0.58f, h * 0.12f),
        size = Size(barW, h * 0.76f),
        cornerRadius = CornerRadius(barW * 0.3f),
    )
}
