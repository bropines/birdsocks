package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Both panes scroll independently. Keep the dividing gap over the physical hinge. */
@Composable
internal fun AdaptivePanes(
    window: WindowLayout,
    padding: PaddingValues,
    split: Boolean,
    list: Boolean = false,
    secondary: @Composable () -> Unit,
    primary: @Composable () -> Unit,
) {
    val modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
    val fold = window.fold
    val detail: @Composable () -> Unit = {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ReadableWidth { secondary() }
        }
    }
    when {
        !split -> Box(modifier) { ReadableWidth { primary() } }
        fold is Fold.Horizontal -> Column(modifier) {
            Box(Modifier.fillMaxWidth().height((fold.top - padding.calculateTopPadding()).coerceAtLeast(0.dp))) {
                ReadableWidth { primary() }
            }
            Spacer(Modifier.height((fold.bottom - fold.top).coerceAtLeast(0.dp)))
            Box(Modifier.weight(1f)) { detail() }
        }
        else -> Row(modifier) {
            val width = when {
                fold is Fold.Vertical -> fold.start
                list -> window.listPaneWidth
                else -> (window.width * 0.55f).coerceAtMost(ReadableContentWidth)
            }
            Box(Modifier.width(width).fillMaxHeight()) { primary() }
            if (fold is Fold.Vertical) Spacer(Modifier.width((fold.end - fold.start).coerceAtLeast(0.dp)))
            Box(Modifier.weight(1f)) { detail() }
        }
    }
}
