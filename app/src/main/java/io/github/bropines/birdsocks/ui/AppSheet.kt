package io.github.bropines.birdsocks.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.focusGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.res.stringResource
import io.github.bropines.birdsocks.R
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The app's modal bottom sheet: Material's [ModalBottomSheet] with the two
 * things every sheet here needs:
 *  - opens straight to Expanded and hides without a half-open stop
 *    ([rememberFullSheetState]), unless a caller supplies its own [sheetState];
 *  - carries the parent composition's locale (`Context`, `Configuration`,
 *    `Resources`) into the sheet's separate window so `stringResource()` never
 *    falls back to the system language on HyperOS;
 *  - bounds content height to the window minus the status bar and top room
 *    ([BoundedSheetContent]), preventing Material's infinite measure/layout
 *    stutter on tall content and keeping landscape sheets clear of the clock.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModalSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberFullSheetState(),
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    content: @Composable ColumnScope.() -> Unit,
) {
    val locals = rememberWindowParentLocals()
    val entry = rememberWindowEntry()
    if (entry != null) {
        // A D-pad scrolling the list must not drag its sheet off the display.
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier.padding(LocalTvSafeArea.current),
            sheetState = sheetState,
            properties = properties,
            sheetGesturesEnabled = false,
            dragHandle = null,
            shape = MaterialTheme.shapes.extraLarge,
            contentWindowInsets = { WindowInsets(0) },
        ) {
            locals.Provide {
                Spacer(Modifier.height(20.dp))
                BoundedSheetContent {
                    Column(Modifier.tvWindowEntered(entry).tvEntryPoint(entry).focusGroup(), content = content)
                    TvWindowEntry(entry)
                }
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        properties = properties,
    ) {
        locals.Provide {
            BoundedSheetContent(content)
        }
    }
}

/**
 * Holds a sheet's state with only Hidden/Expanded stops and a custom
 * [confirmValueChange] guard (for non-dismissible secrets or active tasks).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberGuardedSheetState(
    confirmValueChange: (SheetValue) -> Boolean,
): SheetState = rememberBottomSheetState(
    initialValue = if (LocalDemo.current != null) SheetValue.Expanded else SheetValue.Hidden,
    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    confirmValueChange = confirmValueChange,
)

/**
 * Standard top header for modal sheets. For reading sheets, the close button
 * sits at the top beside the title so long content never pushes it off-screen.
 */
@Composable
fun SheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClose: (() -> Unit)? = null,
    closeContentDescription: String = stringResource(R.string.action_close),
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = if (onClose != null) 12.dp else 24.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        actions()
        if (onClose != null) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = closeContentDescription,
                )
            }
        }
    }
}

/**
 * Scrollable sheet body that handles navigation bar and keyboard insets so
 * forms and long info lists stay usable on small screens and in landscape.
 */
@Composable
fun SheetScrollBody(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 24.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .tvScrollPastStops(scroll)
            .verticalScroll(scroll)
            .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

/**
 * Bottom action row for form/confirmation sheets with navigation bar and IME
 * padding so action buttons sit cleanly above system bars and the keyboard.
 */
@Composable
fun SheetActionRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(8.dp, Alignment.End),
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * Safe bottom spacing for sheets that do not end with a [SheetActionRow].
 */
@Composable
fun SheetFooterSpacer(extra: Dp = 12.dp) {
    Spacer(
        modifier = Modifier
            .navigationBarsPadding()
            .imePadding()
            .height(extra)
    )
}

/**
 * Bounds a sheet's content height to the window minus the status bar and top
 * room, so Material's sheet settles cleanly instead of oscillating on tall
 * content and stays clear of the status bar in landscape.
 */
@Composable
private fun BoundedSheetContent(content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize.height
    val statusBar = WindowInsets.statusBars.getTop(density)
    val ceiling = with(density) { (window - statusBar).toDp() } - SHEET_TOP_ROOM
    Column(
        modifier = if (window > 0) Modifier.heightIn(max = ceiling.coerceAtLeast(0.dp)) else Modifier,
        content = content,
    )
}

private val SHEET_TOP_ROOM = 72.dp

private class WindowParentLocals(
    private val context: Context,
    private val configuration: Configuration,
    private val resources: Resources,
) {
    @Composable
    fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalContext provides context,
            LocalConfiguration provides configuration,
            LocalResources provides resources,
            content = content,
        )
    }
}

@Composable
private fun rememberWindowParentLocals(): WindowParentLocals {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = LocalResources.current
    return remember(context, configuration, resources) {
        WindowParentLocals(context, configuration, resources)
    }
}

/** All confirmation dialogs inherit the same language as sheets. On TV the safe action gets focus. */
@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
) {
    val locals = rememberWindowParentLocals()
    val entry = rememberWindowEntry()
    AlertDialog(
        modifier = Modifier.tvWindowEntered(entry),
        onDismissRequest = onDismissRequest,
        title = { locals.Provide(title) },
        text = { locals.Provide(text) },
        icon = if (icon == null) null else { { locals.Provide(icon) } },
        confirmButton = {
            Box(if (dismissButton == null) Modifier.tvEntryPoint(entry) else Modifier) {
                locals.Provide(confirmButton)
            }
        },
        dismissButton = if (dismissButton == null) null else {
            { Box(Modifier.tvEntryPoint(entry)) { locals.Provide(dismissButton) } }
        },
    )
    TvWindowEntry(entry)
}
