package io.rg2.radio

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import io.rg2.radio.ui.AccountRoute
import io.rg2.radio.ui.AdaptiveScaffold
import io.rg2.radio.ui.AppTab
import io.rg2.radio.ui.NowPlayingRoute
import io.rg2.radio.ui.ScannerRoute
import io.rg2.radio.ui.WeatherRoute
import io.rg2.radio.ui.rememberFoldingPosture
import io.rg2.radio.ui.rememberMediaController
import io.rg2.radio.ui.theme.RadioTheme

/**
 * Single-activity Adaptive Tier 1 host (phone, foldable tabletop/book, tablet,
 * Chromebook/desktop). Supports Compose-safe keyboard shortcuts (`Space`
 * play/pause when no text field is focused, `Ctrl+1..4` tab switching) and
 * announces them via [onProvideKeyboardShortcuts].
 */
class MainActivity : ComponentActivity() {

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* best-effort */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        enableEdgeToEdge()
        setContent {
            RadioTheme {
                val posture = rememberFoldingPosture(this)
                var tab by rememberSaveable { mutableStateOf(AppTab.RADIO) }
                var isTextInputFocused by rememberSaveable { mutableStateOf(false) }
                val controller = rememberMediaController()

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusable()
                        .onKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown || isTextInputFocused) {
                                return@onKeyEvent false
                            }
                            when {
                                ev.isCtrlPressed && ev.key == Key.One -> { tab = AppTab.RADIO; true }
                                ev.isCtrlPressed && ev.key == Key.Two -> { tab = AppTab.SCANNER; true }
                                ev.isCtrlPressed && ev.key == Key.Three -> { tab = AppTab.WEATHER; true }
                                ev.isCtrlPressed && ev.key == Key.Four -> { tab = AppTab.ACCOUNT; true }
                                ev.key == Key.Spacebar -> {
                                    val c = controller ?: return@onKeyEvent false
                                    if (c.isPlaying) c.pause() else c.play()
                                    true
                                }
                                else -> false
                            }
                        },
                ) {
                    AdaptiveScaffold(
                        selectedTab = tab,
                        onSelectTab = { tab = it },
                    ) { paneModifier ->
                        when (tab) {
                            AppTab.RADIO -> NowPlayingRoute(
                                modifier = paneModifier,
                                posture = posture,
                                onOpenWeather = { tab = AppTab.WEATHER },
                            )
                            AppTab.SCANNER -> ScannerRoute(
                                modifier = paneModifier,
                                posture = posture,
                                onTextFocusChanged = { isTextInputFocused = it },
                            )
                            AppTab.WEATHER -> WeatherRoute(modifier = paneModifier)
                            AppTab.ACCOUNT -> AccountRoute(
                                modifier = paneModifier,
                                onTextFocusChanged = { isTextInputFocused = it },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onProvideKeyboardShortcuts(
        data: MutableList<KeyboardShortcutGroup>,
        menu: Menu?,
        deviceId: Int,
    ) {
        val group = KeyboardShortcutGroup(
            "Radio Controls",
            listOf(
                KeyboardShortcutInfo("Play / Pause", KeyEvent.KEYCODE_SPACE, 0),
                KeyboardShortcutInfo("Radio", KeyEvent.KEYCODE_1, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo("Scanner", KeyEvent.KEYCODE_2, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo("Weather", KeyEvent.KEYCODE_3, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo("Account", KeyEvent.KEYCODE_4, KeyEvent.META_CTRL_ON),
            ),
        )
        data.add(group)
    }
}
