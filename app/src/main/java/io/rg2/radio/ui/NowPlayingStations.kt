package io.rg2.radio.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.rg2.radio.data.Antennas
import io.rg2.radio.data.Favorite
import io.rg2.radio.data.Favorites
import io.rg2.radio.data.NowPlaying
import io.rg2.radio.data.Station
import io.rg2.radio.data.Stations
import io.rg2.radio.data.toFavorite
import io.rg2.radio.ui.theme.Amber

@Composable
internal fun PresetsSection(
    activeFavorite: Favorite?,
    enabled: Boolean,
    onSelect: (Favorite) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("PRESETS")
        Favorites.SEED.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { fav ->
                    PresetCard(
                        fav = fav,
                        active = fav == activeFavorite,
                        enabled = enabled,
                        onClick = { onSelect(fav) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun PresetCard(
    fav: Favorite,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container =
        if (active) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    val borderMod = if (active) Modifier.border(1.5.dp, Amber, RoundedCornerShape(16.dp)) else Modifier
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.then(borderMod),
        colors = CardDefaults.cardColors(containerColor = container),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = fav.label,
                color = if (active) Amber else MaterialTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = fav.sublabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Browsable scanned-station list (collapsed by default — it can run long).
 * Rows show call/city, scan SNR, and the best antenna from the multi-antenna
 * sweep; tapping tunes through the same favorite/mediaId path as presets, so
 * the service auto-selects that antenna on the way in.
 */
@Composable
internal fun StationsSection(
    stations: Polled<Stations>,
    np: NowPlaying?,
    enabled: Boolean,
    onSelect: (Favorite) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val s = stations.data
    val count = (s?.fm?.size ?: 0) + (s?.am?.size ?: 0)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
        ) {
            SectionLabel("STATIONS")
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (count > 0) "$count scanned" else "no scan data",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (expanded) "HIDE" else "SHOW",
                color = Amber,
                fontSize = 11.sp,
                letterSpacing = 2.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (expanded && s != null) {
            StationBandList("FM", s.fm, np, enabled, onSelect)
            StationBandList("AM", s.am, np, enabled, onSelect)
        }
    }
}

@Composable
internal fun StationBandList(
    header: String,
    list: List<Station>,
    np: NowPlaying?,
    enabled: Boolean,
    onSelect: (Favorite) -> Unit,
) {
    if (list.isEmpty()) return
    Text(
        text = header,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 11.sp,
        letterSpacing = 2.sp,
        fontWeight = FontWeight.Bold,
    )
    list.forEach { station ->
        StationRow(
            station = station,
            active = np.isTunedTo(station),
            enabled = enabled,
            onClick = { onSelect(station.toFavorite()) },
        )
    }
}

@Composable
internal fun StationRow(
    station: Station,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val fav = station.toFavorite()
    val borderMod = if (active) Modifier.border(1.5.dp, Amber, RoundedCornerShape(12.dp)) else Modifier
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().then(borderMod),
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface,
        ),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = Favorite.formatFreq(station.band, station.tuneFreq),
                color = if (active) Amber else MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(64.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = station.call ?: fav.label,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (fav.sublabel.isNotBlank()) {
                    Text(
                        text = fav.sublabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                station.snrDb?.let {
                    Text(
                        text = "%.0f dB".format(it),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                station.antenna?.let {
                    Text(
                        text = Antennas.shortLabel(it),
                        color = Amber,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
