package io.rg2.radio.wear.tile

import android.content.Context
import android.graphics.Color
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Chip
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.rg2.radio.wear.MainActivity
import io.rg2.radio.wear.WearApp

/**
 * Wear OS Tile giving one-tap launch into FM, Stereo Duck (`/fm-duck.mp3`),
 * NOAA Weather (`/wx.mp3`), and MOSWIN EMS (`/ems.mp3`), plus active weather
 * alert status when present.
 */
class RadioWearTileService : TileService() {

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest,
    ): ListenableFuture<TileBuilders.Tile> {
        val container = (application as WearApp).container
        val title = container.activeSourceTitle.value.ifBlank { "RG2 Radio" }
        val alertEvent = container.activeWxAlertEvent.value
        val deviceParams = requestParams.deviceConfiguration

        val layout = buildTileLayout(deviceParams, title, alertEvent)
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(60_000L)
            .setTileTimeline(
                TimelineBuilders.Timeline.fromLayoutElement(layout),
            )
            .build()
        return Futures.immediateFuture(tile)
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(
            ResourceBuilders.Resources.Builder()
                .setVersion(RESOURCES_VERSION)
                .build(),
        )

    internal fun buildTileLayout(
        deviceParams: DeviceParametersBuilders.DeviceParameters,
        stationTitle: String,
        alertEvent: String?,
        context: Context = this,
    ): LayoutElementBuilders.LayoutElement {
        val primaryLabel = if (alertEvent != null) "WX: $alertEvent" else stationTitle
        val primaryColor = if (alertEvent != null) ALERT_RED else AMBER

        val row1 = LayoutElementBuilders.Row.Builder()
            .addContent(quickChip("FM", ACTION_PLAY_FM, deviceParams, context = context))
            .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(6f)).build())
            .addContent(quickChip("DUCK", ACTION_PLAY_DUCK, deviceParams, context = context))
            .build()

        val row2 = LayoutElementBuilders.Row.Builder()
            .addContent(quickChip("WX", ACTION_PLAY_WX, deviceParams, isAlert = alertEvent != null, context = context))
            .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(6f)).build())
            .addContent(quickChip("EMS", ACTION_PLAY_EMS, deviceParams, context = context))
            .build()

        val grid = LayoutElementBuilders.Column.Builder()
            .addContent(row1)
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(6f)).build())
            .addContent(row2)
            .build()

        return PrimaryLayout.Builder(deviceParams)
            .setResponsiveContentInsetEnabled(true)
            .setPrimaryLabelTextContent(
                Text.Builder(context, primaryLabel)
                    .setColor(argb(primaryColor))
                    .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                    .setMaxLines(1)
                    .build(),
            )
            .setContent(grid)
            .build()
    }

    private fun quickChip(
        label: String,
        action: String,
        deviceParams: DeviceParametersBuilders.DeviceParameters,
        isAlert: Boolean = false,
        context: Context = this,
    ): LayoutElementBuilders.LayoutElement {
        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId(action)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(context.packageName)
                            .setClassName(MainActivity::class.java.name)
                            .addKeyToExtraMapping(
                                EXTRA_QUICK_ACTION,
                                ActionBuilders.stringExtra(action),
                            )
                            .build(),
                    )
                    .build(),
            )
            .build()

        val colors = if (isAlert) {
            ChipColors(argb(ALERT_RED), argb(Color.WHITE))
        } else {
            ChipColors(argb(SURFACE), argb(AMBER))
        }

        return Chip.Builder(context, clickable, deviceParams)
            .setWidth(dp(74f))
            .setChipColors(colors)
            .setPrimaryLabelContent(label)
            .build()
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val AMBER = 0xFFFFAE3A.toInt()
        private const val SURFACE = 0xFF1B1B22.toInt()
        private const val ALERT_RED = 0xFFE0533D.toInt()

        const val EXTRA_QUICK_ACTION = "extra_quick_action"
        const val ACTION_PLAY_FM = "play_fm"
        const val ACTION_PLAY_DUCK = "play_duck"
        const val ACTION_PLAY_WX = "play_wx"
        const val ACTION_PLAY_EMS = "play_ems"
        const val ACTION_PLAY_EMS_FILTERED = "play_ems_filtered"
    }
}
