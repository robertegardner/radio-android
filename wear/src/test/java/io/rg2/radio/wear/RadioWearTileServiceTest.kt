package io.rg2.radio.wear

import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.rg2.radio.wear.tile.RadioWearTileService
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = WearApp::class)
class RadioWearTileServiceTest {

    private fun deviceParams(): DeviceParametersBuilders.DeviceParameters =
        DeviceParametersBuilders.DeviceParameters.Builder()
            .setScreenWidthDp(225)
            .setScreenHeightDp(225)
            .setScreenDensity(2f)
            .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND)
            .build()

    @Test
    fun buildTileLayoutWorksWithAndWithoutWxAlert() {
        val ctx = RuntimeEnvironment.getApplication()
        val service = RadioWearTileService()
        val params = deviceParams()

        val normal = service.buildTileLayout(params, "KGMO 100.7", alertEvent = null, context = ctx)
        assertNotNull(normal)

        val alert = service.buildTileLayout(params, "KGMO 100.7", alertEvent = "Tornado Warning", context = ctx)
        assertNotNull(alert)
    }
}
