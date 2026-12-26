package io.github.bropines.birdsocks.ui

import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartIntentActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.Netbird
import io.github.bropines.birdsocks.core.RouteState
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The two home-screen widgets. They draw their stored model (WidgetModels.kt) and nothing
// else: no daemon, preference or resource lookup happens inside a composition, because a
// Glance session recomposes on every update. WidgetUpdates builds and stores the models.

/** A widget's Glance state: its serialized model, which only [WidgetUpdates] writes. Glance deletes it with the widget. */
object WidgetStateKeys {
    val MODEL = stringPreferencesKey("model")
    val CONFIG = stringPreferencesKey("config")
}

val WidgetStateDef: GlanceStateDefinition<Preferences> = PreferencesGlanceStateDefinition

private val paramAccount = ActionParameters.Key<String>("route_account")
private val paramExitNodeId = ActionParameters.Key<String>("exit_node_id")
private val paramAddress = ActionParameters.Key<String>("address")
private val paramCopyValue = ActionParameters.Key<String>("copy_value")
private val paramCopyLabel = ActionParameters.Key<String>("copy_label")
private val paramCopyMode = ActionParameters.Key<String>("copy_mode")
private val paramCopyKind = ActionParameters.Key<String>("copy_kind")
private val paramCopyExpectedIp = ActionParameters.Key<String>("copy_expected_ip")
private val paramAccountName = ActionParameters.Key<String>("account_name")

/** The widget's card: the launcher's background and corner radius on Android 12+, a rounded shape of ours below. */
@Composable
private fun widgetSurface(): GlanceModifier {
    val base = GlanceModifier.fillMaxSize().appWidgetBackground()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        base.background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        base.background(ImageProvider(R.drawable.widget_round_bg), colorFilter = ColorFilter.tint(GlanceTheme.colors.widgetBackground))
    }
}

@Composable
private fun toneColor(tone: WidgetTone): ColorProvider = when (tone) {
    WidgetTone.ON -> GlanceTheme.colors.primary
    WidgetTone.OFF -> GlanceTheme.colors.outline
    WidgetTone.BUSY -> GlanceTheme.colors.tertiary
    WidgetTone.WARN -> GlanceTheme.colors.error
}

/** The round toggle's fill and glyph for [tone]. */
@Composable
private fun toneFill(tone: WidgetTone): Pair<ColorProvider, ColorProvider> = when (tone) {
    WidgetTone.ON -> GlanceTheme.colors.primary to GlanceTheme.colors.onPrimary
    WidgetTone.OFF -> GlanceTheme.colors.surfaceVariant to GlanceTheme.colors.onSurfaceVariant
    WidgetTone.BUSY -> GlanceTheme.colors.tertiaryContainer to GlanceTheme.colors.onTertiaryContainer
    WidgetTone.WARN -> GlanceTheme.colors.errorContainer to GlanceTheme.colors.onErrorContainer
}

@Composable
private fun LoadingContent() {
    Box(modifier = widgetSurface(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = GlanceTheme.colors.primary)
    }
}

/** A small icon button: the refresh in a header. */
@Composable
private fun IconAction(icon: Int, label: String, onClick: Action, tint: ColorProvider) {
    Box(modifier = GlanceModifier.size(32.dp).clickable(onClick), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = label,
            modifier = GlanceModifier.size(20.dp),
            colorFilter = ColorFilter.tint(tint)
        )
    }
}

/**
 * Start/Stop goes through the launcher shortcut's invisible activity: an activity may start
 * a foreground service where a widget's broadcast may be refused, and it asks for the VPN
 * permission when VPN mode needs it.
 */
private fun toggleAction(): Action = actionStartActivity<ToggleActivity>()

/** The power toggle as a disc, coloured by the connection's tone. */
@Composable
private fun RoundToggle(model: ServiceWidgetModel, diameter: Int) {
    val (fill, glyph) = toneFill(model.status.tone)
    Box(
        modifier = GlanceModifier
            .size(diameter.dp)
            .background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(fill))
            .clickable(toggleAction()),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_power),
            contentDescription = "${model.statusText}. ${model.toggleLabel}",
            modifier = GlanceModifier.size((diameter / 2).dp),
            colorFilter = ColorFilter.tint(glyph)
        )
    }
}

/** A stored model, read once outside the composition: none means the widget asks for one. */
private suspend fun requestModelIfMissing(context: Context, id: GlanceId, decode: (String?) -> Any?) {
    val stored = runCatching { getAppWidgetState(context, WidgetStateDef, id)[WidgetStateKeys.MODEL] }.getOrNull()
    if (decode(stored) == null) {
        WidgetUpdates.refresh(context, force = true)
    }
}

private suspend fun toast(text: String, context: Context) = withContext(Dispatchers.Main) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

// ----------------------------------------------------------------
// The switch: 1×1 round toggle, 2×1 bar, 2×2 card, larger cards
// ----------------------------------------------------------------
class ServiceToggleWidget : GlanceAppWidget() {

    companion object {
        private val TINY = DpSize(48.dp, 48.dp)
        private val BAR = DpSize(110.dp, 48.dp)
        private val CARD = DpSize(110.dp, 100.dp)
        private val DETAILED = DpSize(110.dp, 150.dp)
        private val TALL = DpSize(110.dp, 190.dp)
        private val WIDE = DpSize(250.dp, 170.dp)
    }

    override val stateDefinition = WidgetStateDef
    // Each layout is drawn into whatever box the launcher has, so a breakpoint is the height
    // its content needs: below it the next smaller layout is used.
    override val sizeMode = SizeMode.Responsive(setOf(TINY, BAR, CARD, DETAILED, TALL, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        requestModelIfMissing(context, id, ::decodeServiceModel)
        provideContent {
            val encoded = currentState(WidgetStateKeys.MODEL)
            val model = remember(encoded) { decodeServiceModel(encoded) }
            GlanceTheme {
                if (model == null) LoadingContent() else ServiceContent(model)
            }
        }
    }

    @Composable
    private fun ServiceContent(model: ServiceWidgetModel) {
        val size = LocalSize.current
        when {
            size.width < BAR.width -> ServiceTiny(model)
            size.height < CARD.height -> ServiceBar(model)
            size.width >= WIDE.width && size.height >= WIDE.height -> ServiceWide(model)
            size.height >= TALL.height -> ServiceTall(model)
            else -> ServiceCard(model, details = size.height >= DETAILED.height)
        }
    }

    @Composable
    private fun ServiceTiny(model: ServiceWidgetModel) {
        Box(modifier = GlanceModifier.fillMaxSize().appWidgetBackground(), contentAlignment = Alignment.Center) {
            RoundToggle(model, diameter = 48)
        }
    }

    @Composable
    private fun ServiceBar(model: ServiceWidgetModel) {
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                StatusLine(model, 14)
                if (model.name.isNotEmpty()) {
                    Text(
                        text = model.name,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                        maxLines = 1
                    )
                }
            }
            Spacer(GlanceModifier.width(8.dp))
            RoundToggle(model, diameter = 36)
        }
    }

    /** A small card: the state, the device's name, with room the details, and the button. */
    @Composable
    private fun ServiceCard(model: ServiceWidgetModel, details: Boolean) {
        Column(
            modifier = widgetSurface()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            StatusLine(model, 18)
            NameLine(model, 13)
            if (details && (model.exitLabel.isNotEmpty() || model.address.isNotEmpty())) {
                Spacer(GlanceModifier.defaultWeight())
                Details(model)
            }
            Spacer(GlanceModifier.defaultWeight())
            ToggleButton(model, height = 40)
        }
    }

    /** A 2×2 and taller: the state large, the name under it, the details in the middle and a tall button. */
    @Composable
    private fun ServiceTall(model: ServiceWidgetModel) {
        Column(
            modifier = widgetSurface()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            BrandRow(model)
            Spacer(GlanceModifier.defaultWeight())
            StatusLine(model, 22)
            NameLine(model, 14)
            if (model.exitLabel.isNotEmpty() || model.address.isNotEmpty()) {
                Spacer(GlanceModifier.defaultWeight())
                Details(model)
            }
            Spacer(GlanceModifier.defaultWeight())
            ToggleButton(model, height = 48)
        }
    }

    /** A wide card: the same story on the left, the round toggle large on the right. */
    @Composable
    private fun ServiceWide(model: ServiceWidgetModel) {
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                BrandRow(model)
                Spacer(GlanceModifier.defaultWeight())
                StatusLine(model, 24)
                NameLine(model, 15)
                Spacer(GlanceModifier.defaultWeight())
                Details(model)
            }
            Spacer(GlanceModifier.width(16.dp))
            RoundToggle(model, diameter = 72)
        }
    }

    @Composable
    private fun NameLine(model: ServiceWidgetModel, sizeSp: Int) {
        if (model.name.isEmpty()) return
        Text(
            text = model.name,
            style = TextStyle(color = GlanceTheme.colors.primary, fontSize = sizeSp.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
    }

    /** "BirdSocks" and the refresh button, quiet, above the state. */
    @Composable
    private fun BrandRow(model: ServiceWidgetModel) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(
                text = "BirdSocks",
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
        }
    }

    /** The exit node and this device's NetBird address (tap to copy), when there are any. */
    @Composable
    private fun Details(model: ServiceWidgetModel) {
        Column {
            if (model.exitLabel.isNotEmpty()) {
                Text(
                    text = model.exitLabel,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp),
                    maxLines = 1
                )
            }
            if (model.address.isNotEmpty()) {
                Row(
                    modifier = GlanceModifier.padding(top = 2.dp).clickable(
                        actionRunCallback<CopyAddressAction>(actionParametersOf(paramAddress to model.address))
                    ),
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Text(
                        text = model.address,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp, fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_copy),
                        contentDescription = model.copyLabel,
                        modifier = GlanceModifier.size(16.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant)
                    )
                }
            }
        }
    }

    @Composable
    private fun ToggleButton(model: ServiceWidgetModel, height: Int) {
        Button(
            text = model.toggleLabel,
            onClick = toggleAction(),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = if (model.on) GlanceTheme.colors.error else GlanceTheme.colors.primary,
                contentColor = if (model.on) GlanceTheme.colors.onError else GlanceTheme.colors.onPrimary
            ),
            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
            modifier = GlanceModifier.fillMaxWidth().height(height.dp),
            maxLines = 1
        )
    }

    /** The coloured dot and the state, at [sizeSp]. */
    @Composable
    private fun StatusLine(model: ServiceWidgetModel, sizeSp: Int) {
        Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = (sizeSp * 2 / 3).sp))
            Spacer(GlanceModifier.width((sizeSp / 3).dp))
            Text(
                text = model.statusText,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = sizeSp.sp,
                    fontWeight = if (sizeSp >= 18) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }
}

/**
 * The system's update — the widget placed, the 30-minute period, a locale change — repaints
 * from the app's state. Glance's own onUpdate would redraw the stored model as it is, stale
 * after a reboot or a killed process.
 */
class ServiceToggleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ServiceToggleWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

// ----------------------------------------------------------------
// The exit node: a scrolling list under a fixed header
// ----------------------------------------------------------------
class ExitNodeWidget : GlanceAppWidget() {

    private companion object {
        const val ID_DIRECT = 1L
        const val ID_EMPTY = 2L
        /** Node rows sit above the fixed ones, whatever their ID hashes to. */
        const val ID_NODES = 0x1_0000_0000L
    }

    override val stateDefinition = WidgetStateDef
    // The list scrolls and fills whatever height the launcher gives it, so the layout does
    // not depend on the size the launcher reports — HyperOS scales widgets.
    override val sizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        requestModelIfMissing(context, id, ::decodeExitModel)
        provideContent {
            val encoded = currentState(WidgetStateKeys.MODEL)
            val model = remember(encoded) { decodeExitModel(encoded) }
            GlanceTheme {
                if (model == null) LoadingContent() else ExitContent(model)
            }
        }
    }

    @Composable
    private fun ExitContent(model: ExitWidgetModel) {
        Column(
            modifier = widgetSurface()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = model.subtitle,
                        style = TextStyle(
                            color = if (model.active) GlanceTheme.colors.primary else GlanceTheme.colors.outline,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
            }

            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (model.running && model.rows.isNotEmpty()) {
                    item(ID_DIRECT) {
                        ExitRowView(
                            title = "${if (model.active) "○" else "●"}  ${model.directLabel}",
                            detail = null,
                            selected = !model.active,
                            dimmed = false,
                            onClick = selectAction("", model.account)
                        )
                    }
                    items(model.rows, itemId = { ID_NODES + it.id.hashCode() }) { row ->
                        val offline = row.online == false
                        ExitRowView(
                            title = "${if (row.selected) "●" else "○"}  ${row.id}",
                            detail = listOf(row.via, if (offline) model.offlineLabel else "").filter { it.isNotEmpty() }
                                .joinToString(" · ").ifEmpty { null },
                            selected = row.selected,
                            dimmed = offline,
                            onClick = selectAction(row.id, model.account)
                        )
                    }
                } else {
                    item(ID_EMPTY) {
                        Text(
                            text = model.emptyText,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = 13.sp),
                            modifier = GlanceModifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            maxLines = 3
                        )
                    }
                }
            }
        }
    }

    private fun selectAction(id: String, account: String): Action =
        actionRunCallback<SelectExitNodeAction>(actionParametersOf(paramExitNodeId to id, paramAccount to account))

    /** One row: a rounded tile, its name and, for a node, its routing peer under it. */
    @Composable
    private fun ExitRowView(title: String, detail: String?, selected: Boolean, dimmed: Boolean, onClick: Action) {
        val fill = when {
            selected -> GlanceTheme.colors.primary
            dimmed -> GlanceTheme.colors.surfaceVariant
            else -> GlanceTheme.colors.secondaryContainer
        }
        val ink = when {
            selected -> GlanceTheme.colors.onPrimary
            dimmed -> GlanceTheme.colors.outline
            else -> GlanceTheme.colors.onSecondaryContainer
        }
        val tile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.background(fill).cornerRadius(12.dp)
        } else {
            GlanceModifier.background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(fill))
        }
        // The gap under each row is padding of its own item: a lazy list has no spacing.
        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Column(
                modifier = tile.fillMaxWidth()
                    .height(if (detail == null) 44.dp else 54.dp)
                    .padding(horizontal = 14.dp)
                    .clickable(onClick),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Text(text = title, style = TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                if (detail != null) {
                    Text(text = detail, style = TextStyle(color = ink, fontSize = 12.sp), maxLines = 1)
                }
            }
        }
    }
}

/** See [ServiceToggleWidgetReceiver]. */
class ExitNodeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ExitNodeWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

// ----------------------------------------------------------------
// Proxy info: compact 4×1 bar and larger card with quick copy chips
// ----------------------------------------------------------------
class ProxyInfoWidget : GlanceAppWidget() {

    companion object {
        private val COMPACT = DpSize(110.dp, 40.dp)
        private val BAR = DpSize(180.dp, 40.dp)
        private val CARD = DpSize(180.dp, 100.dp)
    }

    override val stateDefinition = WidgetStateDef
    override val sizeMode = SizeMode.Responsive(setOf(COMPACT, BAR, CARD))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallback = runCatching {
            val (ip, port) = resolveProxyInfo(GlobalSettings.getSocksAddress(context), ProxyWidgetMode.LOCAL, null)
            val available = ip.isNotEmpty() && port.isNotEmpty()
            ProxyWidgetModel(
                mode = ProxyWidgetMode.LOCAL,
                title = context.getString(R.string.widget_proxy_title),
                modeLabel = context.getString(R.string.widget_proxy_mode_local),
                ip = ip,
                port = port,
                address = if (available) "$ip:$port" else "",
                available = available,
                copyIpLabel = context.getString(R.string.widget_proxy_copy_ip),
                copyPortLabel = context.getString(R.string.widget_proxy_copy_port),
                copyAllLabel = context.getString(R.string.widget_proxy_copy_all),
                copyIpDesc = context.getString(R.string.widget_proxy_copy_ip_desc),
                copyPortDesc = context.getString(R.string.widget_proxy_copy_port_desc),
                copyAllDesc = context.getString(R.string.widget_proxy_copy_all_desc),
                copySagerDesc = context.getString(R.string.widget_proxy_copy_sager_desc),
                qrDesc = context.getString(R.string.widget_proxy_qr_desc),
                sagerLabel = context.getString(R.string.widget_proxy_sager_label),
                refreshLabel = context.getString(R.string.widget_refresh),
                toggleLabel = context.getString(R.string.main_status_action_start),
            )
        }.getOrNull()
        requestModelIfMissing(context, id, ::decodeProxyModel)
        provideContent {
            val encoded = currentState(WidgetStateKeys.MODEL)
            val model = remember(encoded) { decodeProxyModel(encoded) } ?: fallback
            GlanceTheme {
                if (model == null) LoadingContent() else ProxyContent(model)
            }
        }
    }

    @Composable
    private fun ProxyContent(model: ProxyWidgetModel) {
        val size = LocalSize.current
        when {
            size.height >= CARD.height -> ProxyCard(model)
            size.width < BAR.width -> ProxyCompact(model)
            else -> ProxyBar(model)
        }
    }

    @Composable
    private fun ProxyCompact(model: ProxyWidgetModel) {
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = 9.sp))
                    Spacer(GlanceModifier.width(4.dp))
                    ModeBadge(model.modeLabel)
                }
                Text(
                    text = if (model.available) model.address else model.unavailableText,
                    style = TextStyle(
                        color = if (model.available) GlanceTheme.colors.onSurface else GlanceTheme.colors.outline,
                        fontSize = 11.sp,
                        fontFamily = if (model.available) FontFamily.Monospace else null
                    ),
                    maxLines = 1
                )
            }
            if (model.available) {
                Spacer(GlanceModifier.width(4.dp))
                IconAction(
                    icon = R.drawable.ic_widget_copy,
                    label = model.copyAllDesc,
                    onClick = copyAction(model, kind = "all", value = model.address, label = model.copyAllDesc),
                    tint = GlanceTheme.colors.primary
                )
            }
            if (model.showPower) {
                Spacer(GlanceModifier.width(2.dp))
                CompactPowerButton(model)
            }
        }
    }

    @Composable
    private fun ProxyBar(model: ProxyWidgetModel) {
        val context = LocalContext.current
        val wide = LocalSize.current.width >= 280.dp
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = 9.sp))
                    Spacer(GlanceModifier.width(4.dp))
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    ModeBadge(model.modeLabel)
                }
                Text(
                    text = if (model.available) model.address else model.unavailableText,
                    style = TextStyle(
                        color = if (model.available) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.outline,
                        fontSize = 12.sp,
                        fontFamily = if (model.available) FontFamily.Monospace else null
                    ),
                    maxLines = 1
                )
            }
            if (wide) {
                Spacer(GlanceModifier.width(4.dp))
                CopyChip(model.copyIpLabel, model.copyIpDesc, enabled = model.available, emphasized = false,
                    onClick = copyAction(model, kind = "ip", value = model.ip, label = model.copyIpDesc))
                Spacer(GlanceModifier.width(3.dp))
                CopyChip(model.copyPortLabel, model.copyPortDesc, enabled = model.available, emphasized = false,
                    onClick = copyAction(model, kind = "port", value = model.port, label = model.copyPortDesc))
                Spacer(GlanceModifier.width(3.dp))
                CopyChip(model.copyAllLabel, model.copyAllDesc, enabled = model.available, emphasized = true,
                    onClick = copyAction(model, kind = "all", value = model.address, label = model.copyAllDesc))
                Spacer(GlanceModifier.width(3.dp))
                IconChip(
                    icon = R.drawable.ic_widget_link,
                    label = model.copySagerDesc,
                    enabled = model.available,
                    onClick = copyAction(model, kind = "sager", value = model.address, label = model.sagerLabel)
                )
                Spacer(GlanceModifier.width(3.dp))
                IconChip(
                    icon = R.drawable.ic_widget_qr,
                    label = model.qrDesc,
                    enabled = model.available,
                    onClick = qrAction(context, model)
                )
                Spacer(GlanceModifier.width(2.dp))
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
            } else {
                Spacer(GlanceModifier.width(4.dp))
                CopyChip(model.copyAllLabel, model.copyAllDesc, enabled = model.available, emphasized = true,
                    onClick = copyAction(model, kind = "all", value = model.address, label = model.copyAllDesc))
                Spacer(GlanceModifier.width(3.dp))
                IconChip(
                    icon = R.drawable.ic_widget_qr,
                    label = model.qrDesc,
                    enabled = model.available,
                    onClick = qrAction(context, model)
                )
            }
            if (model.showPower) {
                CompactPowerButton(model)
            }
        }
    }

    @Composable
    private fun ProxyCard(model: ProxyWidgetModel) {
        val context = LocalContext.current
        Column(
            modifier = widgetSurface()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
                Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = 10.sp))
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = model.title,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(GlanceModifier.width(8.dp))
                ModeBadge(model.modeLabel)
                Spacer(GlanceModifier.defaultWeight())
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
                if (model.showPower) {
                    Spacer(GlanceModifier.width(2.dp))
                    CompactPowerButton(model)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = if (model.available) model.address else model.unavailableText,
                style = TextStyle(
                    color = if (model.available) GlanceTheme.colors.onSurface else GlanceTheme.colors.outline,
                    fontSize = if (model.available) 18.sp else 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = if (model.available) FontFamily.Monospace else null
                ),
                maxLines = 1
            )
            if (model.statusText.isNotEmpty()) {
                Text(
                    text = model.statusText,
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
                CopyChip(
                    model.copyIpLabel, model.copyIpDesc, enabled = model.available, emphasized = false,
                    modifier = GlanceModifier.defaultWeight(), height = 34,
                    onClick = copyAction(model, kind = "ip", value = model.ip, label = model.copyIpDesc)
                )
                Spacer(GlanceModifier.width(5.dp))
                CopyChip(
                    model.copyPortLabel, model.copyPortDesc, enabled = model.available, emphasized = false,
                    modifier = GlanceModifier.defaultWeight(), height = 34,
                    onClick = copyAction(model, kind = "port", value = model.port, label = model.copyPortDesc)
                )
                Spacer(GlanceModifier.width(5.dp))
                CopyChip(
                    model.copyAllLabel, model.copyAllDesc, enabled = model.available, emphasized = true,
                    modifier = GlanceModifier.defaultWeight(), height = 34,
                    onClick = copyAction(model, kind = "all", value = model.address, label = model.copyAllDesc)
                )
                Spacer(GlanceModifier.width(5.dp))
                IconChip(
                    icon = R.drawable.ic_widget_link,
                    label = model.copySagerDesc,
                    enabled = model.available,
                    sizeDp = 34,
                    onClick = copyAction(model, kind = "sager", value = model.address, label = model.sagerLabel)
                )
                Spacer(GlanceModifier.width(5.dp))
                IconChip(
                    icon = R.drawable.ic_widget_qr,
                    label = model.qrDesc,
                    enabled = model.available,
                    sizeDp = 34,
                    onClick = qrAction(context, model)
                )
            }
        }
    }

    @Composable
    private fun ModeBadge(text: String) {
        val mod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.background(GlanceTheme.colors.secondaryContainer).cornerRadius(6.dp)
        } else {
            GlanceModifier.background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(GlanceTheme.colors.secondaryContainer))
        }
        Box(modifier = mod.padding(horizontal = 6.dp, vertical = 1.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = 10.sp, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
        }
    }

    @Composable
    private fun CopyChip(
        text: String,
        contentDescription: String,
        enabled: Boolean,
        emphasized: Boolean,
        onClick: Action,
        modifier: GlanceModifier = GlanceModifier,
        height: Int = 28,
    ) {
        val fill = when {
            !enabled -> GlanceTheme.colors.surfaceVariant
            emphasized -> GlanceTheme.colors.primary
            else -> GlanceTheme.colors.secondaryContainer
        }
        val ink = when {
            !enabled -> GlanceTheme.colors.outline
            emphasized -> GlanceTheme.colors.onPrimary
            else -> GlanceTheme.colors.onSecondaryContainer
        }
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            modifier.background(fill).cornerRadius(8.dp)
        } else {
            modifier.background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(fill))
        }
        val interactive = if (enabled) base.clickable(onClick) else base
        Box(
            modifier = interactive.height(height.dp).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = TextStyle(
                    color = ink,
                    fontSize = 11.sp,
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }

    @Composable
    private fun CompactPowerButton(model: ProxyWidgetModel) {
        val (fill, glyph) = toneFill(model.status.tone)
        Box(
            modifier = GlanceModifier
                .size(28.dp)
                .background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(fill))
                .clickable(toggleAction()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_power),
                contentDescription = "${model.statusText}. ${model.toggleLabel}",
                modifier = GlanceModifier.size(16.dp),
                colorFilter = ColorFilter.tint(glyph)
            )
        }
    }

    @Composable
    private fun IconChip(
        icon: Int,
        label: String,
        enabled: Boolean,
        onClick: Action,
        sizeDp: Int = 28,
    ) {
        val fill = if (enabled) GlanceTheme.colors.secondaryContainer else GlanceTheme.colors.surfaceVariant
        val tint = if (enabled) GlanceTheme.colors.onSecondaryContainer else GlanceTheme.colors.outline
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.size(sizeDp.dp).background(fill).cornerRadius(8.dp)
        } else {
            GlanceModifier.size(sizeDp.dp).background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(fill))
        }
        val interactive = if (enabled) base.clickable(onClick) else base
        Box(modifier = interactive, contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = label,
                modifier = GlanceModifier.size((sizeDp * 0.56f).dp),
                colorFilter = ColorFilter.tint(tint)
            )
        }
    }

    private fun qrAction(context: Context, model: ProxyWidgetModel): Action =
        actionStartIntentActivity(
            Intent(context, ProxyQrActivity::class.java)
                .putExtra(ProxyQrActivity.EXTRA_MODE, model.mode.name)
                .putExtra(ProxyQrActivity.EXTRA_EXPECTED_IP, model.ip)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )

    private fun copyAction(model: ProxyWidgetModel, kind: String, value: String, label: String): Action =
        actionRunCallback<CopyProxyValueAction>(
            actionParametersOf(
                paramCopyValue to value,
                paramCopyLabel to label,
                paramCopyMode to model.mode.name,
                paramCopyKind to kind,
                paramCopyExpectedIp to model.ip,
            )
        )
}

/** See [ServiceToggleWidgetReceiver]. */
class ProxyInfoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ProxyInfoWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

// ----------------------------------------------------------------
// Mesh pulse: online/total peers, Direct/Relay, Mgmt/Signal dots, NetBird IP
// ----------------------------------------------------------------
class MeshPulseWidget : GlanceAppWidget() {

    companion object {
        private val COMPACT = DpSize(110.dp, 40.dp)
        private val WIDE = DpSize(220.dp, 40.dp)
    }

    override val stateDefinition = WidgetStateDef
    override val sizeMode = SizeMode.Responsive(setOf(COMPACT, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallback = MeshPulseWidgetModel(
            title = context.getString(R.string.widget_pulse_title),
            statusText = context.getString(R.string.widget_pulse_offline),
            refreshLabel = context.getString(R.string.widget_refresh),
            copyLabel = context.getString(R.string.widget_copy_ip),
        )
        requestModelIfMissing(context, id, ::decodePulseModel)
        provideContent {
            val encoded = currentState(WidgetStateKeys.MODEL)
            val model = remember(encoded) { decodePulseModel(encoded) } ?: fallback
            GlanceTheme {
                PulseContent(model)
            }
        }
    }

    @Composable
    private fun PulseContent(model: MeshPulseWidgetModel) {
        val wide = LocalSize.current.width >= WIDE.width
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clickable(actionStartActivity<PeersActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = 10.sp))
                    Spacer(GlanceModifier.width(5.dp))
                    Text(
                        text = model.peersText,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = if (wide) 15.sp else 14.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                        maxLines = 1
                    )
                }
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(
                        text = if (model.on) (if (wide) model.detailText else model.detailShortText) else model.statusText,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                        maxLines = 1
                    )
                    if (wide && model.on) {
                        Spacer(GlanceModifier.width(8.dp))
                        ServerDot(model.mgmtLabel, model.mgmtConnected)
                        Spacer(GlanceModifier.width(6.dp))
                        ServerDot(model.signalLabel, model.signalConnected)
                    }
                }
            }
            if (wide && model.address.isNotEmpty()) {
                Spacer(GlanceModifier.width(8.dp))
                Row(
                    modifier = GlanceModifier.padding(horizontal = 6.dp, vertical = 4.dp).clickable(
                        actionRunCallback<CopyAddressAction>(actionParametersOf(paramAddress to model.address))
                    ),
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Text(
                        text = model.address,
                        style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_copy),
                        contentDescription = model.copyLabel,
                        modifier = GlanceModifier.size(14.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.primary)
                    )
                }
            }
        }
    }

    @Composable
    private fun ServerDot(label: String, connected: Boolean) {
        Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(
                text = "●",
                style = TextStyle(
                    color = if (connected) GlanceTheme.colors.primary else GlanceTheme.colors.outline,
                    fontSize = 8.sp
                )
            )
            Spacer(GlanceModifier.width(2.dp))
            Text(
                text = label,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp),
                maxLines = 1
            )
        }
    }
}

/** See [ServiceToggleWidgetReceiver]. */
class MeshPulseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MeshPulseWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

// ----------------------------------------------------------------
// Account switcher: profiles with active dot; switches only when stopped
// ----------------------------------------------------------------
class AccountSwitcherWidget : GlanceAppWidget() {

    private companion object {
        const val ID_EMPTY = 1L
        const val ID_PROFILES = 0x1_0000_0000L
        val BAR = DpSize(110.dp, 40.dp)
        val CARD = DpSize(110.dp, 100.dp)
    }

    override val stateDefinition = WidgetStateDef
    override val sizeMode = SizeMode.Responsive(setOf(BAR, CARD))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallback = AccountSwitcherWidgetModel(
            title = context.getString(R.string.widget_accounts_title),
            emptyText = context.getString(R.string.widget_accounts_empty),
            refreshLabel = context.getString(R.string.widget_refresh),
        )
        requestModelIfMissing(context, id, ::decodeAccountModel)
        provideContent {
            val encoded = currentState(WidgetStateKeys.MODEL)
            val model = remember(encoded) { decodeAccountModel(encoded) } ?: fallback
            GlanceTheme {
                AccountContent(model)
            }
        }
    }

    @Composable
    private fun AccountContent(model: AccountSwitcherWidgetModel) {
        if (LocalSize.current.height < CARD.height) {
            AccountBar(model)
        } else {
            AccountCard(model)
        }
    }

    @Composable
    private fun AccountBar(model: AccountSwitcherWidgetModel) {
        val active = model.rows.firstOrNull { it.active } ?: model.rows.firstOrNull()
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = "●",
                style = TextStyle(color = toneColor(model.status.tone), fontSize = 10.sp)
            )
            Spacer(GlanceModifier.width(6.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = active?.displayName ?: model.title,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                if (!model.canSwitch && model.runningHint.isNotEmpty()) {
                    Text(
                        text = model.runningHint,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp),
                        maxLines = 1
                    )
                }
            }
            IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
        }
    }

    @Composable
    private fun AccountCard(model: AccountSwitcherWidgetModel) {
        Column(
            modifier = widgetSurface()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    if (!model.canSwitch && model.rows.isNotEmpty()) {
                        Text(
                            text = model.runningHint,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = 11.sp),
                            maxLines = 1
                        )
                    }
                }
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
            }
            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (model.rows.isEmpty()) {
                    item(ID_EMPTY) {
                        Text(
                            text = model.emptyText,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = 12.sp),
                            modifier = GlanceModifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            maxLines = 2
                        )
                    }
                } else {
                    items(model.rows, itemId = { ID_PROFILES + it.name.hashCode() }) { row ->
                        val onClick = if (model.canSwitch && !row.active) {
                            actionRunCallback<SwitchAccountWidgetAction>(actionParametersOf(paramAccountName to row.name))
                        } else {
                            actionStartActivity<MainActivity>()
                        }
                        val fill = if (row.active) GlanceTheme.colors.primary else GlanceTheme.colors.secondaryContainer
                        val ink = if (row.active) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSecondaryContainer
                        val tile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            GlanceModifier.background(fill).cornerRadius(10.dp)
                        } else {
                            GlanceModifier.background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(fill))
                        }
                        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 5.dp)) {
                            Row(
                                modifier = tile.fillMaxWidth().height(36.dp).padding(horizontal = 12.dp).clickable(onClick),
                                verticalAlignment = Alignment.Vertical.CenterVertically
                            ) {
                                Text(
                                    text = "${if (row.active) "●" else "○"}  ${row.displayName}",
                                    style = TextStyle(color = ink, fontSize = 13.sp, fontWeight = if (row.active) FontWeight.Bold else FontWeight.Medium),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** See [ServiceToggleWidgetReceiver]. */
class AccountSwitcherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AccountSwitcherWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

// ----------------------------------------------------------------
// Pinned peers: scrollable list with online dot, IP (tap to copy), latency/relayed
// ----------------------------------------------------------------
class PinnedPeersWidget : GlanceAppWidget() {

    private companion object {
        const val ID_EMPTY = 1L
        const val ID_PEERS = 0x1_0000_0000L
    }

    override val stateDefinition = WidgetStateDef
    override val sizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallback = PinnedPeersWidgetModel(
            title = context.getString(R.string.widget_pinned_peers_title),
            emptyText = context.getString(R.string.widget_pinned_peers_empty),
            refreshLabel = context.getString(R.string.widget_refresh),
            copyLabel = context.getString(R.string.widget_copy_ip),
        )
        requestModelIfMissing(context, id, ::decodePinnedPeersModel)
        provideContent {
            val encoded = currentState(WidgetStateKeys.MODEL)
            val model = remember(encoded) { decodePinnedPeersModel(encoded) } ?: fallback
            GlanceTheme {
                PinnedPeersContent(model)
            }
        }
    }

    @Composable
    private fun PinnedPeersContent(model: PinnedPeersWidgetModel) {
        Column(
            modifier = widgetSurface()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)
                .clickable(actionStartActivity<PeersActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Text(
                    text = model.title,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant)
            }
            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (!model.running || model.rows.isEmpty()) {
                    item(ID_EMPTY) {
                        Text(
                            text = model.emptyText,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = 12.sp),
                            modifier = GlanceModifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            maxLines = 3
                        )
                    }
                } else {
                    items(model.rows, itemId = { ID_PEERS + it.id.hashCode() }) { row ->
                        val fill = if (row.online) GlanceTheme.colors.secondaryContainer else GlanceTheme.colors.surfaceVariant
                        val ink = if (row.online) GlanceTheme.colors.onSecondaryContainer else GlanceTheme.colors.outline
                        val dotColor = if (row.online) GlanceTheme.colors.primary else GlanceTheme.colors.outline
                        val badge = buildList {
                            row.latencyMs?.let { add("${it}ms") }
                            if (row.relayed) add(model.relayedLabel)
                        }.joinToString(" · ")
                        val tile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            GlanceModifier.background(fill).cornerRadius(10.dp)
                        } else {
                            GlanceModifier.background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(fill))
                        }
                        val click = if (row.ip.isNotEmpty()) {
                            actionRunCallback<CopyAddressAction>(actionParametersOf(paramAddress to row.ip))
                        } else {
                            actionStartActivity<PeersActivity>()
                        }
                        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 5.dp)) {
                            Column(
                                modifier = tile.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp).clickable(click)
                            ) {
                                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                                    Text(text = "●", style = TextStyle(color = dotColor, fontSize = 9.sp))
                                    Spacer(GlanceModifier.width(5.dp))
                                    Text(
                                        text = row.name,
                                        style = TextStyle(color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        modifier = GlanceModifier.defaultWeight()
                                    )
                                    if (badge.isNotEmpty()) {
                                        Text(
                                            text = badge,
                                            style = TextStyle(color = ink, fontSize = 10.sp),
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (row.ip.isNotEmpty()) {
                                    Text(
                                        text = row.ip,
                                        style = TextStyle(color = ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** See [ServiceToggleWidgetReceiver]. */
class PinnedPeersWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PinnedPeersWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

// ----------------------------------------------------------------
// Action callbacks
// ----------------------------------------------------------------

/** The refresh button: the exit nodes read afresh, every instance repainted. */
class RefreshWidgetsAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetUpdates.refresh(context, force = true, rereadNetworks = true)
    }
}

/** A row of the exit-node widget: that exit node, or none for Direct. */
class SelectExitNodeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext
        val res = wrapContextWithLocale(app)
        val id = parameters[paramExitNodeId] ?: return
        if (!NetbirdState.isRunning) {
            toast(res.getString(R.string.widget_exit_stopped), app)
            WidgetUpdates.refresh(app, force = true)
            return
        }
        val message = runCatching {
            // Only the in-app picker can confirm switching off network profiles.
            RouteState.select(res, parameters[paramAccount].orEmpty(), id, confirmed = false)
            if (id.isEmpty()) res.getString(R.string.widget_toast_exit_off)
            else res.getString(R.string.widget_toast_exit_on, id)
        }.getOrElse { it.message ?: it.toString() }
        toast(message, app)
        WidgetUpdates.refresh(app)
    }
}

/** This device's NetBird address on the switch: to the clipboard, with the app's usual toast. */
class CopyAddressAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val address = parameters[paramAddress].orEmpty()
        if (address.isEmpty()) return
        val app = context.applicationContext
        val res = wrapContextWithLocale(app)
        withContext(Dispatchers.Main) {
            app.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(res.getString(R.string.widget_copy_ip), address))
            Toast.makeText(app, res.getString(R.string.copied_to_clipboard, address), Toast.LENGTH_SHORT).show()
        }
    }
}

/** Copies a proxy value (IP, port, IP:port, or SagerNet link), re-checking the LAN IP when in LAN mode. */
class CopyProxyValueAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val rawValue = parameters[paramCopyValue].orEmpty()
        val kind = parameters[paramCopyKind]
        if (rawValue.isEmpty() && kind != "sager") return
        val app = context.applicationContext
        val res = wrapContextWithLocale(app)
        val label = parameters[paramCopyLabel].orEmpty().ifEmpty { res.getString(R.string.widget_copy_ip) }
        val mode = parameters[paramCopyMode]
        val expectedIp = parameters[paramCopyExpectedIp].orEmpty()

        val listenAddress = GlobalSettings.getSocksAddress(app)
        val currentLan = if (mode == ProxyWidgetMode.LAN.name && (kind == "ip" || kind == "all" || kind == "sager")) {
            if (!GlobalSettings.isSocksLanShared(app)) {
                toast(res.getString(R.string.widget_proxy_lan_unavailable), app)
                WidgetUpdates.refresh(app, force = true)
                return
            }
            val ip = NetAddr.lanIpv4()
            if (ip.isNullOrBlank()) {
                toast(res.getString(R.string.widget_proxy_lan_unavailable), app)
                WidgetUpdates.refresh(app, force = true)
                return
            }
            if (expectedIp.isNotEmpty() && ip != expectedIp) {
                toast(res.getString(R.string.proxy_lan_changed), app)
                WidgetUpdates.refresh(app, force = true)
                return
            }
            ip
        } else null

        if (kind == "sager") {
            val resolvedMode = if (mode == ProxyWidgetMode.LAN.name) ProxyWidgetMode.LAN else ProxyWidgetMode.LOCAL
            val (ip, port) = resolveProxyInfo(listenAddress, resolvedMode, currentLan)
            if (ip.isEmpty() || port.isEmpty()) {
                toast(res.getString(R.string.widget_proxy_lan_unavailable), app)
                WidgetUpdates.refresh(app, force = true)
                return
            }
            val user = GlobalSettings.getSocksUser(app)
            val pass = GlobalSettings.getSocksPass(app)
            val hasCreds = user.isNotBlank() && pass.isNotBlank()
            val link = sagerLink("${copyUriHost(ip)}:$port", user, pass)
            withContext(Dispatchers.Main) {
                SensitiveClipboard.copy(app, label, link, sensitive = hasCreds)
                val toastText = if (hasCreds) res.getString(R.string.copied_to_clipboard, label)
                else res.getString(R.string.copied_to_clipboard, link)
                Toast.makeText(app, toastText, Toast.LENGTH_SHORT).show()
            }
            return
        }

        var valueToCopy = rawValue
        if (currentLan != null) {
            valueToCopy = if (kind == "ip") currentLan else {
                val port = NetAddr.port(listenAddress)
                if (port != null) "$currentLan:$port" else rawValue
            }
        }

        withContext(Dispatchers.Main) {
            app.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(label, valueToCopy))
            Toast.makeText(app, res.getString(R.string.copied_to_clipboard, valueToCopy), Toast.LENGTH_SHORT).show()
        }
    }
}

/** Switches the active profile from [AccountSwitcherWidget]; stopped state has no daemon IPC, so open the app. */
class SwitchAccountWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val name = parameters[paramAccountName].orEmpty()
        if (name.isEmpty()) return
        val app = context.applicationContext
        val res = wrapContextWithLocale(app)
        toast(res.getString(R.string.widget_accounts_switch_open_app), app)
        withContext(Dispatchers.Main) {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
