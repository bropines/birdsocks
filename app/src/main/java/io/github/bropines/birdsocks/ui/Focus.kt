package io.github.bropines.birdsocks.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal val isTv: Boolean
    @Composable get() = LocalTelevision.current
        ?: televisionMode(LocalConfiguration.current.uiMode, leanback = false, touch = true)

/** Text-only rows in a list otherwise give the remote no way into the list. */
@Composable
internal fun Modifier.tvReadingStop(): Modifier {
    if (!isTv) return this
    val source = remember { MutableInteractionSource() }
    return tvFocusRing(source, MaterialTheme.shapes.extraSmall).focusable(interactionSource = source)
}

/**
 * The ring around what the remote is on, in the colours and the measure of the
 * one Material's ripple draws on a television: 2dp of
 * `secondary` along the edge and 2dp of `onSecondary` inside it, so that one of
 * the two shows on any container. Drawn within the element's own bounds, where
 * no clipping parent cuts it.
 *
 * A plain function of [focused], whatever the device: a row that tracks its own
 * focus passes it in, and a preview — which cannot press a key — passes true.
 */
@Composable
@ReadOnlyComposable
fun Modifier.focusRing(focused: Boolean, shape: Shape = MaterialTheme.shapes.medium): Modifier {
    if (!focused) return this
    val colors = MaterialTheme.colorScheme
    // The later border is drawn first: the inner line goes down, the edge over its outer half.
    return border(FocusRingStroke, colors.secondary, shape).border(FocusRingStroke * 2, colors.onSecondary, shape)
}

private val FocusRingStroke = 2.dp

/**
 * [focusRing] from a target's own [source] — the interaction source its click
 * was given. For a target that turned its indication off (`indication = null`)
 * and would take the remote's focus without showing it; and, placed before the
 * clip, for a row that clips itself to [shape] ahead of its click: it lays the
 * same two lines over Material's, corners included.
 */
@Composable
fun Modifier.tvFocusRing(source: InteractionSource, shape: Shape = MaterialTheme.shapes.medium): Modifier {
    if (!isTv) return this
    val focused by source.collectIsFocusedAsState()
    return focusRing(focused, shape)
}

/**
 * `clickable` for a container that draws a shape of its own and is clicked through its
 * modifier — a Card or a Surface with `Modifier.clickable`, a row of a sheet.
 */
@Composable
internal fun Modifier.shapedClickable(shape: Shape, enabled: Boolean = true, onClick: () -> Unit): Modifier {
    if (!isTv) return clip(shape).clickable(enabled = enabled, onClick = onClick)
    val source = remember { MutableInteractionSource() }
    return tvFocusRing(source, shape)
        .clip(shape)
        .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
}

/**
 * Takes a target out of the remote's way: a control inside a row that is a
 * button itself — the ⓘ of a folded explanation, a switch the row toggles — or
 * one a remote has a key for. Touch and a pointer still reach it.
 */
@Composable
fun Modifier.tvNoFocus(): Modifier = if (isTv) focusProperties { canFocus = false } else this

/**
 * Where the remote starts in a window that opens over a screen — a dialog. Its [requester] is
 * on the element to start on ([tvEntryPoint]), the window's container watches for the remote
 * ([tvWindowEntered]) and [TvWindowEntry] sends it in for whoever did not ask for it.
 */
@Stable
internal class WindowEntry {
    internal val requester = FocusRequester()

    /** Something in the window has the remote, whoever asked: nobody is to be sent in. */
    internal var entered = false

    /** The request was made and landed. */
    internal var asked = false

    /** Asks for the focus, once: it stays asked when the request succeeded. */
    internal fun ask() {
        if (entered || asked) return
        asked = runCatching { requester.requestFocus() }.getOrDefault(false)
    }
}

/** A window's entry on a television, null elsewhere: every modifier and effect below is then the identity. */
@Composable
internal fun rememberWindowEntry(): WindowEntry? = if (isTv) remember { WindowEntry() } else null

/** On the window's container: the remote is in once something in the window has it. */
internal fun Modifier.tvWindowEntered(entry: WindowEntry?): Modifier =
    if (entry == null) this else onFocusChanged { if (it.hasFocus) entry.entered = true }

/**
 * On the element a window starts on, or on a container the remote is sent into as a whole. It
 * asks as the element is placed, the first moment a request can succeed:
 * whatever inside it asks for the remote itself comes later, and has the last word.
 */
internal fun Modifier.tvEntryPoint(entry: WindowEntry?): Modifier =
    if (entry == null) this else focusRequester(entry.requester).onGloballyPositioned { entry.ask() }

private const val WINDOW_ENTRY_TRIES = 20
private const val WINDOW_ENTRY_RETRY_MS = 100L

/**
 * The second try for [tvEntryPoint], for a window whose element was not there to be asked when
 * it was first placed: the remote is offered a few times, until something has it.
 */
@Composable
internal fun TvWindowEntry(entry: WindowEntry?) {
    if (entry == null) return
    LaunchedEffect(entry) {
        // A frame for the window to be placed, and for what asks for the remote itself to do so.
        withFrameNanos { }
        repeat(WINDOW_ENTRY_TRIES) {
            if (entry.entered || entry.asked) return@LaunchedEffect
            entry.ask()
            delay(WINDOW_ENTRY_RETRY_MS)
        }
    }
}
