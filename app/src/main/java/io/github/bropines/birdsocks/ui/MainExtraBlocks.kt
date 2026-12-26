package io.github.bropines.birdsocks.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.Exposure
import io.github.bropines.birdsocks.core.GlobalSettings

/** Compact full-width card showing the local DNS proxy status, address, upstream summary, and copy button. */
@Composable
internal fun DnsProxyBlock() {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    var enabled by remember { mutableStateOf(GlobalSettings.isDnsProxyEnabled(context)) }
    var address by remember { mutableStateOf(GlobalSettings.getDnsProxyAddress(context)) }
    var upstream by remember { mutableStateOf(GlobalSettings.getDnsUpstream(context)) }
    var noFallback by remember { mutableStateOf(GlobalSettings.isDnsNoFallback(context)) }
    var keepOrder by remember { mutableStateOf(GlobalSettings.isDnsKeepOrder(context)) }

    fun refresh() {
        enabled = GlobalSettings.isDnsProxyEnabled(context)
        address = GlobalSettings.getDnsProxyAddress(context)
        upstream = GlobalSettings.getDnsUpstream(context)
        noFallback = GlobalSettings.isDnsNoFallback(context)
        keepOrder = GlobalSettings.isDnsKeepOrder(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    val noFallbackLabel = stringResource(R.string.main_dns_proxy_no_fallback)
    val keepOrderLabel = stringResource(R.string.main_dns_proxy_keep_order)
    val summary = remember(upstream, noFallback, keepOrder, noFallbackLabel, keepOrderLabel) {
        buildList {
            if (upstream.isNotBlank()) add(upstream)
            if (noFallback) add(noFallbackLabel)
            if (keepOrder) add(keepOrderLabel)
        }.joinToString(" · ")
    }

    val stateWord = stringResource(
        if (enabled) R.string.main_status_state_on else R.string.main_status_state_off
    )
    val dotColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val copied = stringResource(R.string.settings_lan_copied, address)

    Card(
        onClick = { context.startActivity(Intent(context, DnsActivity::class.java)) },
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        ListItem(
            leadingContent = {
                Icon(
                    Icons.Default.Dns,
                    contentDescription = null,
                    tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            overlineContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = "${stringResource(R.string.main_block_dns_proxy)} · $stateWord",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            headlineContent = {
                Text(
                    text = address,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = summary.takeIf { it.isNotEmpty() }?.let { text ->
                {
                    Text(
                        text = text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            trailingContent = {
                IconButton(onClick = {
                    clipboard.copyText(scope, address)
                    Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                }) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.main_proxy_copy_cd),
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

/** Compact full-width security surface strip built from [Exposure.read]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExposureBlock() {
    val context = LocalContext.current
    var items by remember { mutableStateOf(Exposure.read(context)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        items = Exposure.read(context)
    }

    // Exclude always-on loopback SOCKS5 so the strip focuses on active exposure surfaces.
    val active = items.filter { it.active && it.id != "socks_local" }
    val hasUnsafeLan = active.any { it.id == "socks_lan" && !it.authenticated }
    val hasInternet = active.any { it.scope == Exposure.Scope.INTERNET }

    val openTarget = {
        when {
            hasUnsafeLan -> SettingsSections.open(
                context,
                active.firstOrNull { it.id == "socks_lan" && !it.authenticated }?.settingsSection
                    ?: SettingsSections.ACCESS
            )
            hasInternet -> context.startActivity(Intent(context, ExposeActivity::class.java))
            else -> {
                val section = active.firstOrNull { it.settingsSection.isNotEmpty() }?.settingsSection
                    ?: SettingsSections.ACCESS
                SettingsSections.open(context, section)
            }
        }
    }

    Card(
        onClick = openTarget,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (hasUnsafeLan) Icons.Default.Warning else Icons.Default.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = when {
                        hasUnsafeLan -> MaterialTheme.colorScheme.error
                        hasInternet -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = stringResource(R.string.main_block_exposure),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (active.isEmpty()) {
                    ExposureChip(
                        label = stringResource(R.string.main_exposure_local_only),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    active.forEach { item ->
                        val (container, content) = exposureColors(item)
                        val label = exposureChipLabel(item)
                        ExposureChip(
                            label = label,
                            containerColor = container,
                            contentColor = content,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun exposureColors(item: Exposure.Item): Pair<Color, Color> = when {
    item.id == "socks_lan" && !item.authenticated ->
        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    item.scope == Exposure.Scope.INTERNET ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    item.scope == Exposure.Scope.MESH || item.scope == Exposure.Scope.LAN ->
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    else ->
        MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun exposureChipLabel(item: Exposure.Item): String = when (item.id) {
    "publish" -> stringResource(R.string.main_exposure_publish)
    "inbound" -> stringResource(R.string.main_exposure_inbound)
    "socks_lan" -> stringResource(
        if (item.authenticated) R.string.main_exposure_lan_auth else R.string.main_exposure_lan_open
    )
    "dns_local" -> stringResource(R.string.main_exposure_dns)
    "automation" -> stringResource(R.string.main_exposure_automation)
    else -> item.label
}

@Composable
private fun ExposureChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Empty vertical spacer block; in edit mode shows a tappable pill and a bottom drag handle to resize smoothly. */
@Composable
internal fun SpacerBlock(
    heightDp: Int,
    editing: Boolean,
    onCycleHeight: () -> Unit,
    onHeightChange: (Int) -> Unit = {},
) {
    if (!editing) {
        Spacer(Modifier.fillMaxWidth().height(heightDp.dp))
        return
    }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val currentHeight by rememberUpdatedState(heightDp)
    val currentOnHeightChange by rememberUpdatedState(onHeightChange)
    var dragging by remember { mutableStateOf(false) }
    var dragStartHeight by remember { mutableStateOf(heightDp) }
    var dragAccumPx by remember { mutableFloatStateOf(0f) }

    val shownHeight = if (dragging) {
        (dragStartHeight + with(density) { dragAccumPx.toDp().value })
            .roundToInt()
            .coerceIn(GlobalSettings.MAIN_SPACER_HEIGHT_MIN, GlobalSettings.MAIN_SPACER_HEIGHT_MAX)
    } else {
        heightDp.coerceIn(GlobalSettings.MAIN_SPACER_HEIGHT_MIN, GlobalSettings.MAIN_SPACER_HEIGHT_MAX)
    }

    val colors = MaterialTheme.colorScheme
    val fillColor = if (dragging) colors.primaryContainer.copy(alpha = 0.24f) else colors.surfaceContainerHighest.copy(alpha = 0.25f)
    val hatchColor = if (dragging) colors.primary.copy(alpha = 0.24f) else colors.outlineVariant.copy(alpha = 0.35f)
    val borderColor = if (dragging) colors.primary else colors.outlineVariant.copy(alpha = 0.85f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(shownHeight.dp)
            .drawBehind {
                val radiusPx = minOf(12.dp.toPx(), size.height / 2f)
                val corner = CornerRadius(radiusPx, radiusPx)
                val rectPath = Path().apply {
                    addRoundRect(RoundRect(Rect(Offset.Zero, size), corner))
                }
                drawRoundRect(color = fillColor, cornerRadius = corner)
                clipPath(rectPath) {
                    val step = 10.dp.toPx()
                    val stroke = 1.dp.toPx()
                    var x = -size.height
                    while (x < size.width + size.height) {
                        drawLine(
                            color = hatchColor,
                            start = Offset(x, size.height),
                            end = Offset(x + size.height, 0f),
                            strokeWidth = stroke,
                        )
                        x += step
                    }
                }
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = corner,
                    style = Stroke(
                        width = (if (dragging) 1.5.dp else 1.dp).toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                    ),
                )
                if (dragging) {
                    val guideStroke = 1.5.dp.toPx()
                    drawLine(colors.primary, Offset(radiusPx, 0f), Offset(size.width - radiusPx, 0f), guideStroke)
                    drawLine(colors.primary, Offset(radiusPx, size.height), Offset(size.width - radiusPx, size.height), guideStroke)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Floating M3 capsule centered on the spacer; zero layout height so the spacer
        // keeps its exact WYSIWYG height down to 8 dp.
        Surface(
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
            shadowElevation = if (dragging) 4.dp else 1.dp,
            border = BorderStroke(
                width = 1.dp,
                color = if (dragging) colors.primary else colors.outlineVariant.copy(alpha = 0.75f),
            ),
            modifier = Modifier.layout { measurable, constraints ->
                val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
                layout(p.width, 0) { p.placeRelative(0, -p.height / 2) }
            },
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 3.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Default.DragHandle,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = colors.onSurfaceVariant,
                )
                Text(
                    text = "$shownHeight dp",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = if (dragging) colors.primary else colors.onSurface,
                    maxLines = 1,
                )
                Surface(
                    shape = CircleShape,
                    color = if (dragging) colors.primary else colors.primaryContainer,
                    contentColor = if (dragging) colors.onPrimary else colors.onPrimaryContainer,
                    modifier = Modifier
                        .size(width = 34.dp, height = 24.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                dragStartHeight = currentHeight
                                dragAccumPx = 0f
                                dragging = true
                                var moved = false
                                var lastSent = currentHeight
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    val dy = change.position.y - change.previousPosition.y
                                    dragAccumPx += dy
                                    if (kotlin.math.abs(dragAccumPx) > viewConfiguration.touchSlop) moved = true
                                    change.consume()
                                    val next = (dragStartHeight + dragAccumPx / density.density)
                                        .roundToInt()
                                        .coerceIn(
                                            GlobalSettings.MAIN_SPACER_HEIGHT_MIN,
                                            GlobalSettings.MAIN_SPACER_HEIGHT_MAX,
                                        )
                                    if (next != lastSent) {
                                        lastSent = next
                                        if (next % 8 == 0) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        currentOnHeightChange(next)
                                    }
                                }
                                dragging = false
                                if (!moved) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onCycleHeight()
                                }
                            }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.UnfoldMore, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}
