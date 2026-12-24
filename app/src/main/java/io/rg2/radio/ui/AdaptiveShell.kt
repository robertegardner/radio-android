package io.rg2.radio.ui

import android.app.Activity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlin.math.roundToInt

enum class AppTab(val label: String, val icon: ImageVector) {
    RADIO("Radio", Icons.Filled.Radio),
    SCANNER("Scanner", Icons.Filled.Podcasts),
    WEATHER("Weather", Icons.Filled.Cloud),
    ACCOUNT("Account", Icons.Filled.Person),
}

enum class FoldingPosture { FLAT, TABLETOP, BOOK }

fun foldingPostureOf(layoutInfo: WindowLayoutInfo?): FoldingPosture {
    val feature = layoutInfo?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
        ?: return FoldingPosture.FLAT
    return when {
        feature.state == FoldingFeature.State.HALF_OPENED &&
            feature.orientation == FoldingFeature.Orientation.HORIZONTAL -> FoldingPosture.TABLETOP
        feature.state == FoldingFeature.State.HALF_OPENED &&
            feature.orientation == FoldingFeature.Orientation.VERTICAL -> FoldingPosture.BOOK
        else -> FoldingPosture.FLAT
    }
}

@Composable
fun rememberFoldingPosture(
    activity: Activity?,
    overrideFlow: Flow<WindowLayoutInfo>? = null,
): FoldingPosture {
    val layoutFlow = remember(activity, overrideFlow) {
        when {
            overrideFlow != null -> overrideFlow
            activity != null -> WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
            else -> flowOf()
        }
    }
    val info by layoutFlow.collectAsStateWithLifecycle(initialValue = null)
    return foldingPostureOf(info)
}

/** Shared >=48dp interactive target + hand pointer modifier (Adaptive Tier 1). */
fun Modifier.adaptiveInteractive(): Modifier =
    this.minimumInteractiveComponentSize()
        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        .pointerHoverIcon(PointerIcon.Hand)

/** Adaptive root navigation shell (`<600dp` bottom bar, `>=600dp` NavigationRail). */
@Composable
fun AdaptiveScaffold(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        if (useRail) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    modifier = Modifier
                        .widthIn(min = 88.dp)
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .testTag("nav_rail"),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Spacer(Modifier.height(12.dp))
                    AppTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = tab == selectedTab,
                            onClick = { onSelectTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier
                                .adaptiveInteractive()
                                .testTag("nav_item_${tab.name.lowercase()}"),
                        )
                    }
                }
                content(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                content(Modifier.weight(1f).fillMaxWidth())
                NavigationBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .testTag("nav_bar"),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == selectedTab,
                            onClick = { onSelectTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier
                                .adaptiveInteractive()
                                .testTag("nav_item_${tab.name.lowercase()}"),
                        )
                    }
                }
            }
        }
        }
    }
}

/**
 * Adaptive 2-pane container honoring:
 *  - Foldable [FoldingPosture.TABLETOP] (top/bottom split)
 *  - Foldable [FoldingPosture.BOOK] (equal left/right split)
 *  - Desktop `>= 1360dp` (draggable split divider clamped >= 260dp/pane)
 *  - Tablet/fold `600..1359dp` (2-pane with primary >= 420dp)
 *  - Compact `< 600dp` (stacked single pane)
 */
@Composable
fun AdaptiveTwoPane(
    posture: FoldingPosture,
    primaryPane: @Composable (Modifier) -> Unit,
    secondaryPane: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val totalWidthDp = maxWidth
        val density = LocalDensity.current

        when {
            posture == FoldingPosture.TABLETOP -> {
                Column(Modifier.fillMaxSize().testTag("pane_tabletop")) {
                    primaryPane(Modifier.weight(1f).fillMaxWidth())
                    Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    secondaryPane(Modifier.weight(1f).fillMaxWidth())
                }
            }
            posture == FoldingPosture.BOOK -> {
                Row(Modifier.fillMaxSize().testTag("pane_book")) {
                    primaryPane(Modifier.weight(1f).fillMaxHeight())
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    secondaryPane(Modifier.weight(1f).fillMaxHeight())
                }
            }
            totalWidthDp >= 1360.dp -> {
                var splitFraction by rememberSaveable { mutableFloatStateOf(0.55f) }
                val latestWidthPx by rememberUpdatedState(with(density) { totalWidthDp.toPx() })
                val minPanePx by rememberUpdatedState(with(density) { 260.dp.toPx() })
                Row(Modifier.fillMaxSize().testTag("pane_desktop")) {
                    primaryPane(Modifier.weight(splitFraction).fillMaxHeight())
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .fillMaxHeight()
                            .pointerHoverIcon(PointerIcon.Crosshair)
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures { _, dragAmount ->
                                    val w = latestWidthPx.coerceAtLeast(1f)
                                    val minFrac = (minPanePx / w).coerceIn(0.2f, 0.45f)
                                    splitFraction = (splitFraction + dragAmount / w).coerceIn(minFrac, 1f - minFrac)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .height(48.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                    secondaryPane(Modifier.weight(1f - splitFraction).fillMaxHeight())
                }
            }
            totalWidthDp >= 600.dp -> {
                val primaryWeight = (420f / totalWidthDp.value.coerceAtLeast(420f)).coerceIn(0.52f, 0.64f)
                Row(Modifier.fillMaxSize().testTag("pane_two")) {
                    primaryPane(
                        Modifier
                            .weight(primaryWeight)
                            .widthIn(min = 420.dp)
                            .fillMaxHeight(),
                    )
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    secondaryPane(Modifier.weight(1f - primaryWeight).fillMaxHeight())
                }
            }
            else -> {
                Column(Modifier.fillMaxSize().testTag("pane_single")) {
                    primaryPane(Modifier.fillMaxWidth())
                    secondaryPane(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Icon button with tooltip and >=48dp interactive target for desktop hover parity. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconTooltipButton(
    tooltip: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.adaptiveInteractive(),
        ) {
            Icon(icon, contentDescription = tooltip)
        }
    }
}

/** Bounded desktop-safe dialog where `Esc` dismisses with zero prior `Tab`s. */
@Composable
fun DismissibleDialog(
    onDismiss: () -> Unit,
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 640.dp)
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                },
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                content()
            }
        }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
    }
}

/** Subtle vertical scrollbar thumb for overflowing scrollable panes. */
@Composable
fun VerticalScrollIndicator(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    if (scrollState.maxValue <= 0) return
    val fraction = (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(4.dp)
            .padding(vertical = 8.dp),
    ) {
        val thumbHeight = 36.dp
        val travelPx = with(LocalDensity.current) { (maxHeight - thumbHeight).coerceAtLeast(0.dp).toPx() }
        Box(
            Modifier
                .offset { IntOffset(0, (fraction * travelPx).roundToInt()) }
                .width(4.dp)
                .height(thumbHeight)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
        )
    }
}
