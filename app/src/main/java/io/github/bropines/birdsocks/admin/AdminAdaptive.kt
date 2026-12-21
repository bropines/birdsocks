package io.github.bropines.birdsocks.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.admin.areas.AdminAreas
import io.github.bropines.birdsocks.ui.Fold
import io.github.bropines.birdsocks.ui.WindowLayout
import io.github.bropines.birdsocks.ui.rememberWindowLayout

internal class AdminDetailPane {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
}

internal val LocalAdminPane = staticCompositionLocalOf<AdminDetailPane?> { null }

internal val WindowLayout.showAdminRail get() = listDetail && fold !is Fold.Horizontal
internal val WindowLayout.showAdminDetails get() = showAdminRail && (width >= 900.dp || fold is Fold.Vertical)

/** The rail and the dashboard use the same permission and deployment checks. */
@Composable
internal fun AdminWorkspace(model: AdminViewModel, content: @Composable () -> Unit) {
    val window = rememberWindowLayout()
    val ready = model.phase == AdminViewModel.Phase.READY
    val rail = ready && window.showAdminRail
    val pane = remember(model.route, model.account?.id) { AdminDetailPane() }
    val detail = if (ready && window.showAdminDetails) pane.content else null
    val hinge = window.fold as? Fold.Vertical
    Row(Modifier.fillMaxSize()) {
        if (rail) {
            NavigationRail {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    NavigationRailItem(
                        selected = model.route.isHome,
                        onClick = model::back,
                        icon = { Icon(Icons.Default.Home, stringResource(R.string.admin_title)) },
                    )
                    AdminAreas.all.filter { it.visibleFor(model) }.forEach { area ->
                        NavigationRailItem(
                            selected = model.route.areaId == area.id,
                            onClick = { model.navigate(AdminRoute(area.id)) },
                            icon = { Icon(area.icon, stringResource(area.title)) },
                            label = { Text(stringResource(area.title), maxLines = 2) },
                            alwaysShowLabel = false,
                        )
                    }
                }
            }
        }
        val listWidth = when {
            detail == null -> Modifier.weight(1f)
            hinge != null -> Modifier.width((hinge.start - 80.dp).coerceAtLeast(240.dp))
            else -> Modifier.width(window.listPaneWidth)
        }
        Box(listWidth.fillMaxHeight()) {
            CompositionLocalProvider(LocalAdminPane provides pane.takeIf { ready && window.showAdminDetails }) {
                content()
            }
        }
        if (detail != null) {
            if (hinge != null) Spacer(Modifier.width(hinge.end - hinge.start)) else VerticalDivider()
            Surface(Modifier.weight(1f).fillMaxHeight()) { detail() }
        }
    }
}

/** Keep the detail's state in the original screen and render its current body beside the list. */
@Composable
internal fun AdminDetailPane.Show(onDismiss: () -> Unit, body: @Composable () -> Unit) {
    val currentBody by rememberUpdatedState(body)
    val dismiss by rememberUpdatedState(onDismiss)
    BackHandler { dismiss() }
    DisposableEffect(this) {
        val render: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                IconButton(modifier = Modifier.align(Alignment.End), onClick = { dismiss() }) {
                    Icon(Icons.Default.Close, stringResource(R.string.action_close))
                }
                currentBody()
            }
        }
        content = render
        onDispose { if (content === render) content = null }
    }
}
