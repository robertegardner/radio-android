package io.rg2.radio.wear

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.rg2.radio.wear.tile.RadioWearTileService
import io.rg2.radio.wear.ui.RadioWearApp
import io.rg2.radio.wear.ui.theme.RadioWearTheme

/**
 * Single-activity Wear host. Supports Tile deep-link quick actions
 * (`extra_quick_action`) on both cold launch and `onNewIntent`.
 */
class MainActivity : ComponentActivity() {

    private var pendingQuickAction by mutableStateOf<String?>(null)

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* best-effort */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingQuickAction = intent?.getStringExtra(RadioWearTileService.EXTRA_QUICK_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            RadioWearTheme {
                RadioWearApp(
                    quickAction = pendingQuickAction,
                    onQuickActionConsumed = { pendingQuickAction = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingQuickAction = intent.getStringExtra(RadioWearTileService.EXTRA_QUICK_ACTION)
    }
}
