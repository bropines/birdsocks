package io.github.bropines.birdsocks.ui

import android.annotation.SuppressLint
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
import io.github.bropines.birdsocks.core.RouteState
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The home-screen widgets. They draw their stored model (WidgetModels.kt) and nothing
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
private val paramPeerId = ActionParameters.Key<String>("peer_id")
private val paramCopyLabel = ActionParameters.Key<String>("copy_label")
private val paramCopyMode = ActionParameters.Key<String>("copy_mode")
private val paramCopyKind = ActionParameters.Key<String>("copy_kind")
private val paramCopyExpectedIp = ActionParameters.Key<String>("copy_expected_ip")
private val paramCopyExpectedPort = ActionParameters.Key<String>("copy_expected_port")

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

/** Converts a stored widget scale percentage (80..125) to a layout multiplier. */
private fun widgetScale(scalePct: Int): Float =
    scalePct.coerceIn(GlobalSettings.WIDGET_SCALE_MIN, GlobalSettings.WIDGET_SCALE_MAX) / 100f

/** A small icon button: the refresh in a header. */
@Composable
private fun IconAction(icon: Int, label: String, onClick: Action, tint: ColorProvider, scale: Float = 1f) {
    Box(modifier = GlanceModifier.size((32f * scale).dp).clickable(onClick), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = label,
            modifier = GlanceModifier.size((20f * scale).dp),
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
        // Android subtracts 8dp of launcher padding per edge from a 110dp host.
        private val BAR = DpSize(88.dp, 32.dp)
        private val CARD = DpSize(110.dp, 100.dp)
        private val DETAILED = DpSize(110.dp, 150.dp)
        private val TALL = DpSize(110.dp, 190.dp)
        private val WIDE = DpSize(250.dp, 170.dp)
    }

    override val stateDefinition = WidgetStateDef
    // Each layout is drawn into whatever box the launcher has, so a breakpoint is the height
    // its content needs: below it the next smaller layout is used.
    override val sizeMode = SizeMode.Exact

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
            size.width < BAR.width || size.height < BAR.height -> ServiceTiny(model)
            size.height < CARD.height || size.width.value < 166f * widgetScale(model.scalePct) -> ServiceBar(model)
            size.width >= WIDE.width && size.height >= WIDE.height -> ServiceWide(model)
            size.height >= TALL.height -> ServiceTall(model)
            else -> ServiceCard(model, details = size.height >= DETAILED.height)
        }
    }

    @Composable
    private fun ServiceTiny(model: ServiceWidgetModel) {
        val s = widgetScale(model.scalePct)
        Box(modifier = GlanceModifier.fillMaxSize().appWidgetBackground(), contentAlignment = Alignment.Center) {
            RoundToggle(model, diameter = minOf(48f * s, LocalSize.current.width.value, LocalSize.current.height.value).toInt())
        }
    }

    @Composable
    private fun ServiceBar(model: ServiceWidgetModel) {
        val size = LocalSize.current
        val compact = size.width.value < 184f * widgetScale(model.scalePct)
        val s = minOf(widgetScale(model.scalePct), size.height.value / 48f,
            if (compact) size.width.value / 110f else 1.25f)
        Row(
            modifier = widgetSurface()
                .padding(horizontal = ((if (compact) 7f else 12f) * s).dp, vertical = (6f * s).dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (compact) {
                    val font = LocalContext.current.resources.configuration.fontScale.coerceAtLeast(1f)
                    val short = model.shortStatus.ifEmpty { model.statusText }
                    val label = if (short.sumOf { if (it.code >= 0x2e80) 11 else 7 } * font <= size.width.value / s - 65f) short else "!"
                    StatusLine(model, 11f * s, label)
                }
                else StatusLine(model, 14f * s)
                if (model.name.isNotEmpty()) {
                    Text(
                        text = model.name,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = ((if (compact) 9f else 12f) * s).sp),
                        maxLines = 1
                    )
                }
            }
            Spacer(GlanceModifier.width(((if (compact) 3f else 8f) * s).dp))
            RoundToggle(model, diameter = (36f * s).toInt())
        }
    }

    /** A small card: the state, the device's name, with room the details, and the button. */
    @Composable
    private fun ServiceCard(model: ServiceWidgetModel, details: Boolean) {
        val s = widgetScale(model.scalePct)
        Column(
            modifier = widgetSurface()
                .padding(horizontal = (14f * s).dp, vertical = (12f * s).dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            StatusLine(model, 18f * s)
            NameLine(model, 13f * s)
            if (details && (model.exitLabel.isNotEmpty() || model.address.isNotEmpty())) {
                Spacer(GlanceModifier.defaultWeight())
                Details(model, s)
            }
            Spacer(GlanceModifier.defaultWeight())
            ToggleButton(model, height = (40f * s).toInt(), s = s)
        }
    }

    /** A 2×2 and taller: the state large, the name under it, the details in the middle and a tall button. */
    @Composable
    private fun ServiceTall(model: ServiceWidgetModel) {
        val s = widgetScale(model.scalePct)
        Column(
            modifier = widgetSurface()
                .padding(horizontal = (16f * s).dp, vertical = (14f * s).dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            BrandRow(model, s)
            Spacer(GlanceModifier.defaultWeight())
            StatusLine(model, 22f * s)
            NameLine(model, 14f * s)
            if (model.exitLabel.isNotEmpty() || model.address.isNotEmpty()) {
                Spacer(GlanceModifier.defaultWeight())
                Details(model, s)
            }
            Spacer(GlanceModifier.defaultWeight())
            ToggleButton(model, height = (48f * s).toInt(), s = s)
        }
    }

    /** A wide card: the same story on the left, the round toggle large on the right. */
    @Composable
    private fun ServiceWide(model: ServiceWidgetModel) {
        val s = widgetScale(model.scalePct)
        Row(
            modifier = widgetSurface()
                .padding(horizontal = (18f * s).dp, vertical = (16f * s).dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                BrandRow(model, s)
                Spacer(GlanceModifier.defaultWeight())
                StatusLine(model, 24f * s)
                NameLine(model, 15f * s)
                Spacer(GlanceModifier.defaultWeight())
                Details(model, s)
            }
            Spacer(GlanceModifier.width((16f * s).dp))
            RoundToggle(model, diameter = (72f * s).toInt())
        }
    }

    @Composable
    private fun NameLine(model: ServiceWidgetModel, sizeSp: Float) {
        if (model.name.isEmpty()) return
        Text(
            text = model.name,
            style = TextStyle(color = GlanceTheme.colors.primary, fontSize = sizeSp.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
    }

    /** "BirdSocks" and the refresh button, quiet, above the state. */
    @Composable
    private fun BrandRow(model: ServiceWidgetModel, s: Float) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(
                text = "BirdSocks",
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (13f * s).sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
        }
    }

    /** The exit node and this device's NetBird address (tap to copy), when there are any. */
    @Composable
    private fun Details(model: ServiceWidgetModel, s: Float) {
        Column {
            if (model.exitLabel.isNotEmpty()) {
                Text(
                    text = model.exitLabel,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (14f * s).sp),
                    maxLines = 1
                )
            }
            if (model.address.isNotEmpty()) {
                Row(
                    modifier = GlanceModifier.padding(top = (2f * s).dp).clickable(
                        actionRunCallback<CopyAddressAction>(actionParametersOf(paramAddress to model.address))
                    ),
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Text(
                        text = model.address,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (14f * s).sp, fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width((6f * s).dp))
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_copy),
                        contentDescription = model.copyLabel,
                        modifier = GlanceModifier.size((16f * s).dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant)
                    )
                }
            }
        }
    }

    @Composable
    private fun ToggleButton(model: ServiceWidgetModel, height: Int, s: Float) {
        Button(
            text = model.toggleLabel,
            onClick = toggleAction(),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = if (model.on) GlanceTheme.colors.error else GlanceTheme.colors.primary,
                contentColor = if (model.on) GlanceTheme.colors.onError else GlanceTheme.colors.onPrimary
            ),
            style = TextStyle(fontSize = (16f * s).sp, fontWeight = FontWeight.Medium),
            modifier = GlanceModifier.fillMaxWidth().height(height.dp),
            maxLines = 1
        )
    }

    /** The coloured dot and the state, at [sizeSp]. */
    @Composable
    private fun StatusLine(model: ServiceWidgetModel, sizeSp: Float, label: String = model.statusText) {
        Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = (sizeSp * 2f / 3f).sp))
            Spacer(GlanceModifier.width((sizeSp / 3f).dp))
            Text(
                text = label,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = sizeSp.sp,
                    fontWeight = if (sizeSp >= 18f) FontWeight.Bold else FontWeight.Medium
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
abstract class BirdSocksWidgetReceiver : GlanceAppWidgetReceiver() {
    // Both paths call goAsync(), which can take the pending broadcast result only once.
    // repaintFromSystem updates the model first, then calls GlanceAppWidget.update itself.
    @SuppressLint("MissingSuperCall")
    final override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        WidgetUpdates.repaintFromSystem(this, context)
}

class ServiceToggleWidgetReceiver : BirdSocksWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ServiceToggleWidget()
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
        val s = widgetScale(model.scalePct)
        Column(
            modifier = widgetSurface()
                .padding(start = (12f * s).dp, end = (12f * s).dp, top = (10f * s).dp, bottom = (6f * s).dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = (4f * s).dp, bottom = (8f * s).dp),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (16f * s).sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = model.subtitle,
                        style = TextStyle(
                            color = if (model.active) GlanceTheme.colors.primary else GlanceTheme.colors.outline,
                            fontSize = (13f * s).sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
            }

            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (model.running && model.rows.isNotEmpty()) {
                    item(ID_DIRECT) {
                        ExitRowView(
                            title = "${if (model.active) "○" else "●"}  ${model.directLabel}",
                            detail = null,
                            selected = !model.active,
                            dimmed = false,
                            scale = s,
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
                            scale = s,
                            onClick = selectAction(row.id, model.account)
                        )
                    }
                } else {
                    item(ID_EMPTY) {
                        Text(
                            text = model.emptyText,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = (12f * s).sp),
                            modifier = GlanceModifier.padding(horizontal = (4f * s).dp, vertical = (2f * s).dp),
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
    private fun ExitRowView(title: String, detail: String?, selected: Boolean, dimmed: Boolean, scale: Float, onClick: Action) {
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
        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = (6f * scale).dp)) {
            Column(
                modifier = tile.fillMaxWidth()
                    .height(((if (detail == null) 44f else 54f) * scale).dp)
                    .padding(horizontal = (14f * scale).dp)
                    .clickable(onClick),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Text(text = title, style = TextStyle(color = ink, fontSize = (15f * scale).sp, fontWeight = FontWeight.Medium), maxLines = 1)
                if (detail != null) {
                    Text(text = detail, style = TextStyle(color = ink, fontSize = (12f * scale).sp), maxLines = 1)
                }
            }
        }
    }
}

class ExitNodeWidgetReceiver : BirdSocksWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ExitNodeWidget()
}

// ----------------------------------------------------------------
// Proxy info: compact 4×1 bar and larger card with quick copy chips
// ----------------------------------------------------------------
class ProxyInfoWidget : GlanceAppWidget() {

    override val stateDefinition = WidgetStateDef
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallback = runCatching {
            val (ip, port) = resolveProxyInfo(widgetListenAddress(context), ProxyWidgetMode.LOCAL, null)
            val available = ip.isNotEmpty() && port.isNotEmpty()
            ProxyWidgetModel(
                mode = ProxyWidgetMode.LOCAL,
                title = context.getString(R.string.widget_proxy_title),
                modeLabel = context.getString(R.string.widget_proxy_mode_local),
                ip = ip,
                port = port,
                address = if (available) "${copyUriHost(ip)}:$port" else "",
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
                scalePct = GlobalSettings.getWidgetScale(context),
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
        val scale = widgetScale(model.scalePct)
        val textScale = scale * LocalContext.current.resources.configuration.fontScale.coerceAtLeast(1f)
        val width = size.width.value
        val layout = proxyBarLayout(width, textScale, model.showPower, model.address.length)
        val fittedScale = proxyActionScale(
            width, size.height.value, scale, textScale / scale, copyUriHost(model.ip).length,
            model.copyIpLabel + model.copyPortLabel + model.copyAllLabel, model.showPower,
        )
        when {
            width >= 320f * textScale && size.height.value >= 134f * textScale -> ProxyCard(model)
            layout != ProxyBarLayout.EXPANDED && fittedScale != null && model.available ->
                ProxyBar(model, ProxyBarLayout.EXPANDED, fittedScale)
            layout == ProxyBarLayout.COMPACT -> ProxyCompact(model)
            else -> ProxyBar(model, layout)
        }
    }

    @Composable
    private fun ProxyCompact(model: ProxyWidgetModel) {
        val size = LocalSize.current
        val s = minOf(widgetScale(model.scalePct), size.height.value / 40f)
        val fontScale = LocalContext.current.resources.configuration.fontScale.coerceAtLeast(1f)
        val actions = compactProxyActions(size.width.value, s, fontScale, copyUriHost(model.ip).length, model.copyAllLabel, model.showPower)
        val copyIcon = model.available && actions.copy
        val textWidth = if (model.available) actions.textWidth else 0f
        val split = model.available && model.address.length * 6.8f * s * fontScale > textWidth
        val address = when {
            !model.available -> model.unavailableText
            split -> "${copyUriHost(model.ip)}\n:${model.port}"
            else -> model.address
        }
        // Keep copying available even when a separate icon would crowd out the IP.
        val copy = copyAction(model, kind = "all", label = model.copyAllDesc)
        Row(
            modifier = widgetSurface()
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            val textModifier = GlanceModifier.defaultWeight()
            Column(modifier = if (model.available && !copyIcon) textModifier.clickable(copy) else textModifier) {
                if (!split && textWidth >= 64f * s * fontScale) Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = (9f * s).sp))
                    Spacer(GlanceModifier.width((4f * s).dp))
                    ModeBadge(model.modeLabel, s)
                }
                Text(
                    text = address,
                    style = TextStyle(
                        color = if (model.available) GlanceTheme.colors.onSurface else GlanceTheme.colors.outline,
                        fontSize = (11f * s).sp,
                        fontFamily = if (model.available) FontFamily.Monospace else null
                    ),
                    maxLines = 2
                )
            }
            if (copyIcon) {
                Spacer(GlanceModifier.width((4f * s).dp))
                if (actions.label) {
                    CopyChip(model.copyAllLabel, model.copyAllDesc, enabled = true, emphasized = true, scale = s, onClick = copy)
                } else {
                    IconChip(R.drawable.ic_widget_copy, model.copyAllDesc, enabled = true, scale = s, onClick = copy)
                }
                if (actions.qr) {
                    Spacer(GlanceModifier.width((3f * s).dp))
                    IconChip(R.drawable.ic_widget_qr, model.qrDesc, enabled = true, scale = s,
                        onClick = qrAction(LocalContext.current, model))
                }
            }
            if (model.showPower) {
                Spacer(GlanceModifier.width((2f * s).dp))
                CompactPowerButton(model, s)
            }
        }
    }

    @Composable
    private fun ProxyBar(model: ProxyWidgetModel, layout: ProxyBarLayout, fittedScale: Float? = null) {
        val context = LocalContext.current
        val wide = layout >= ProxyBarLayout.WIDE
        val s = fittedScale ?: widgetScale(model.scalePct)
        val fitted = fittedScale != null
        Row(
            modifier = widgetSurface()
                .padding(horizontal = ((if (fitted) 8f else 12f) * s).dp, vertical = ((if (fitted) 2f else 6f) * s).dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (fitted) {
                    Text(
                        text = copyUriHost(model.ip),
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (11f * s).sp, fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                    Text(
                        text = ":${model.port}",
                        style = TextStyle(color = GlanceTheme.colors.primary, fontSize = (11f * s).sp, fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                } else {
                    Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                        Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = (9f * s).sp))
                        Spacer(GlanceModifier.width((4f * s).dp))
                        Text(
                            text = model.title,
                            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (12f * s).sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Spacer(GlanceModifier.width((6f * s).dp))
                        ModeBadge(model.modeLabel, s)
                    }
                    Text(
                        text = if (model.available) model.address else model.unavailableText,
                        style = TextStyle(
                            color = if (model.available) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.outline,
                            fontSize = (12f * s).sp,
                            fontFamily = if (model.available) FontFamily.Monospace else null
                        ),
                        maxLines = 1
                    )
                }
            }
            if (wide) {
                Spacer(GlanceModifier.width((4f * s).dp))
                // Glance renders at most ten direct children of a Row. Group the copy actions
                // so the link, QR and power button survive even on the widest bar.
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    CopyChip(model.copyIpLabel, model.copyIpDesc, enabled = model.available, emphasized = false, scale = s,
                        onClick = copyAction(model, kind = "ip", label = model.copyIpDesc))
                    Spacer(GlanceModifier.width((3f * s).dp))
                    CopyChip(model.copyPortLabel, model.copyPortDesc, enabled = model.available, emphasized = false, scale = s,
                        onClick = copyAction(model, kind = "port", label = model.copyPortDesc))
                    Spacer(GlanceModifier.width((3f * s).dp))
                    CopyChip(model.copyAllLabel, model.copyAllDesc, enabled = model.available, emphasized = true, scale = s,
                        onClick = copyAction(model, kind = "all", label = model.copyAllDesc))
                }
                // Leave room for the endpoint and larger user-selected text on a 4-column launcher.
                if (layout == ProxyBarLayout.EXPANDED) {
                    Spacer(GlanceModifier.width((3f * s).dp))
                    IconChip(
                        icon = R.drawable.ic_widget_link,
                        label = model.copySagerDesc,
                        enabled = model.available,
                        scale = s,
                        onClick = copyAction(model, kind = "sager", label = model.sagerLabel)
                    )
                    Spacer(GlanceModifier.width((3f * s).dp))
                    IconChip(
                        icon = R.drawable.ic_widget_qr,
                        label = model.qrDesc,
                        enabled = model.available,
                        scale = s,
                        onClick = qrAction(context, model)
                    )
                    if (!fitted) {
                        Spacer(GlanceModifier.width((2f * s).dp))
                        IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
                    }
                }
            } else {
                Spacer(GlanceModifier.width((4f * s).dp))
                CopyChip(model.copyAllLabel, model.copyAllDesc, enabled = model.available, emphasized = true, scale = s,
                    onClick = copyAction(model, kind = "all", label = model.copyAllDesc))
                Spacer(GlanceModifier.width((3f * s).dp))
                IconChip(
                    icon = R.drawable.ic_widget_qr,
                    label = model.qrDesc,
                    enabled = model.available,
                    scale = s,
                    onClick = qrAction(context, model)
                )
            }
            if (model.showPower) {
                CompactPowerButton(model, s)
            }
        }
    }

    @Composable
    private fun ProxyCard(model: ProxyWidgetModel) {
        val context = LocalContext.current
        val s = widgetScale(model.scalePct)
        Column(
            modifier = widgetSurface()
                .padding(horizontal = (14f * s).dp, vertical = (12f * s).dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
                Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = (10f * s).sp))
                Spacer(GlanceModifier.width((6f * s).dp))
                Text(
                    text = model.title,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (15f * s).sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(GlanceModifier.width((8f * s).dp))
                ModeBadge(model.modeLabel, s)
                Spacer(GlanceModifier.defaultWeight())
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
                if (model.showPower) {
                    Spacer(GlanceModifier.width((2f * s).dp))
                    CompactPowerButton(model, s)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = if (model.available) model.address else model.unavailableText,
                style = TextStyle(
                    color = if (model.available) GlanceTheme.colors.onSurface else GlanceTheme.colors.outline,
                    fontSize = (if (model.available) 18f else 14f).times(s).sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = if (model.available) FontFamily.Monospace else null
                ),
                maxLines = 1
            )
            if (model.statusText.isNotEmpty()) {
                Text(
                    text = model.statusText,
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (12f * s).sp),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
                CopyChip(
                    model.copyIpLabel, model.copyIpDesc, enabled = model.available, emphasized = false,
                    modifier = GlanceModifier.defaultWeight(), height = 34, scale = s,
                    onClick = copyAction(model, kind = "ip", label = model.copyIpDesc)
                )
                Spacer(GlanceModifier.width((5f * s).dp))
                CopyChip(
                    model.copyPortLabel, model.copyPortDesc, enabled = model.available, emphasized = false,
                    modifier = GlanceModifier.defaultWeight(), height = 34, scale = s,
                    onClick = copyAction(model, kind = "port", label = model.copyPortDesc)
                )
                Spacer(GlanceModifier.width((5f * s).dp))
                CopyChip(
                    model.copyAllLabel, model.copyAllDesc, enabled = model.available, emphasized = true,
                    modifier = GlanceModifier.defaultWeight(), height = 34, scale = s,
                    onClick = copyAction(model, kind = "all", label = model.copyAllDesc)
                )
                Spacer(GlanceModifier.width((5f * s).dp))
                IconChip(
                    icon = R.drawable.ic_widget_link,
                    label = model.copySagerDesc,
                    enabled = model.available,
                    sizeDp = 34,
                    scale = s,
                    onClick = copyAction(model, kind = "sager", label = model.sagerLabel)
                )
                Spacer(GlanceModifier.width((5f * s).dp))
                IconChip(
                    icon = R.drawable.ic_widget_qr,
                    label = model.qrDesc,
                    enabled = model.available,
                    sizeDp = 34,
                    scale = s,
                    onClick = qrAction(context, model)
                )
            }
        }
    }

    @Composable
    private fun ModeBadge(text: String, scale: Float = 1f) {
        val mod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.background(GlanceTheme.colors.secondaryContainer).cornerRadius(6.dp)
        } else {
            GlanceModifier.background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(GlanceTheme.colors.secondaryContainer))
        }
        Box(modifier = mod.padding(horizontal = (6f * scale).dp, vertical = (1f * scale).dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = (10f * scale).sp, fontWeight = FontWeight.Medium),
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
        scale: Float = 1f,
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
        val inset = if (height == 28) 5f else 8f
        Box(
            modifier = interactive.height((height * scale).dp).padding(horizontal = (inset * scale).dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = TextStyle(
                    color = ink,
                    fontSize = (11f * scale).sp,
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }

    @Composable
    private fun CompactPowerButton(model: ProxyWidgetModel, scale: Float = 1f) {
        val (fill, glyph) = toneFill(model.status.tone)
        Box(
            modifier = GlanceModifier
                .size((28f * scale).dp)
                .background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(fill))
                .clickable(toggleAction()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_power),
                contentDescription = "${model.statusText}. ${model.toggleLabel}",
                modifier = GlanceModifier.size((16f * scale).dp),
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
        scale: Float = 1f,
    ) {
        val fill = if (enabled) GlanceTheme.colors.secondaryContainer else GlanceTheme.colors.surfaceVariant
        val tint = if (enabled) GlanceTheme.colors.onSecondaryContainer else GlanceTheme.colors.outline
        val scaledSize = sizeDp * scale
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.size(scaledSize.dp).background(fill).cornerRadius(8.dp)
        } else {
            GlanceModifier.size(scaledSize.dp).background(ImageProvider(R.drawable.widget_row_bg), colorFilter = ColorFilter.tint(fill))
        }
        val interactive = if (enabled) base.clickable(onClick) else base
        Box(modifier = interactive, contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = label,
                modifier = GlanceModifier.size((scaledSize * 0.56f).dp),
                colorFilter = ColorFilter.tint(tint)
            )
        }
    }

    private fun qrAction(context: Context, model: ProxyWidgetModel): Action =
        actionStartIntentActivity(
            Intent(context, ProxyQrActivity::class.java)
                .putExtra(ProxyQrActivity.EXTRA_MODE, model.mode.name)
                .putExtra(ProxyQrActivity.EXTRA_EXPECTED_IP, model.ip)
                .putExtra(ProxyQrActivity.EXTRA_EXPECTED_PORT, model.port)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )

    private fun copyAction(model: ProxyWidgetModel, kind: String, label: String): Action =
        actionRunCallback<CopyProxyValueAction>(
            actionParametersOf(
                paramCopyLabel to label,
                paramCopyMode to model.mode.name,
                paramCopyKind to kind,
                paramCopyExpectedIp to model.ip,
                paramCopyExpectedPort to model.port,
            )
        )
}

class ProxyInfoWidgetReceiver : BirdSocksWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ProxyInfoWidget()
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
        val s = widgetScale(model.scalePct)
        Row(
            modifier = widgetSurface()
                .padding(horizontal = (12f * s).dp, vertical = (6f * s).dp)
                .clickable(actionStartActivity<PeersActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(text = "●", style = TextStyle(color = toneColor(model.status.tone), fontSize = (10f * s).sp))
                    Spacer(GlanceModifier.width((5f * s).dp))
                    Text(
                        text = model.peersText,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = ((if (wide) 15f else 14f) * s).sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width((6f * s).dp))
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (12f * s).sp),
                        maxLines = 1
                    )
                }
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text(
                        text = if (model.on) (if (wide) model.detailText else model.detailShortText) else model.statusText,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (11f * s).sp),
                        maxLines = 1
                    )
                    if (wide && model.on) {
                        Spacer(GlanceModifier.width((8f * s).dp))
                        ServerDot(model.mgmtLabel, model.mgmtConnected, s)
                        Spacer(GlanceModifier.width((6f * s).dp))
                        ServerDot(model.signalLabel, model.signalConnected, s)
                    }
                }
            }
            if (wide && model.address.isNotEmpty()) {
                Spacer(GlanceModifier.width((8f * s).dp))
                Row(
                    modifier = GlanceModifier.padding(horizontal = (6f * s).dp, vertical = (4f * s).dp).clickable(
                        actionRunCallback<CopyAddressAction>(actionParametersOf(paramAddress to model.address))
                    ),
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Text(
                        text = model.address,
                        style = TextStyle(color = GlanceTheme.colors.primary, fontSize = (12f * s).sp, fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.width((4f * s).dp))
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_copy),
                        contentDescription = model.copyLabel,
                        modifier = GlanceModifier.size((14f * s).dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.primary)
                    )
                }
            }
        }
    }

    @Composable
    private fun ServerDot(label: String, connected: Boolean, scale: Float = 1f) {
        Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(
                text = "●",
                style = TextStyle(
                    color = if (connected) GlanceTheme.colors.primary else GlanceTheme.colors.outline,
                    fontSize = (8f * scale).sp
                )
            )
            Spacer(GlanceModifier.width((2f * scale).dp))
            Text(
                text = label,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (10f * scale).sp),
                maxLines = 1
            )
        }
    }
}

class MeshPulseWidgetReceiver : BirdSocksWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MeshPulseWidget()
}

// ----------------------------------------------------------------
// Account switcher: profiles with active dot; switches only when stopped
// ----------------------------------------------------------------
class AccountSwitcherWidget : GlanceAppWidget() {

    private companion object {
        const val ID_EMPTY = 1L
        const val ID_PROFILES = 0x1_0000_0000L
        val CARD = DpSize(110.dp, 100.dp)
    }

    override val stateDefinition = WidgetStateDef
    override val sizeMode = SizeMode.Exact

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
        val active = model.rows.firstOrNull { it.active }
        val width = LocalSize.current.width.value
        val s = minOf(widgetScale(model.scalePct), width / 137f)
        val hint = if (model.rows.isEmpty()) model.emptyText else if (!model.canSwitch) model.runningHint else ""
        Row(
            modifier = widgetSurface()
                .padding(horizontal = (12f * s).dp, vertical = (6f * s).dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = "●",
                style = TextStyle(color = toneColor(model.status.tone), fontSize = (10f * s).sp)
            )
            Spacer(GlanceModifier.width((6f * s).dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = active?.displayName ?: model.title,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (13f * s).sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                if (hint.isNotEmpty() && width >= 168f * s && LocalSize.current.height.value >= 58f * s) {
                    Text(
                        text = hint,
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = (10f * s).sp),
                        maxLines = 2
                    )
                }
            }
            IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
        }
    }

    @Composable
    private fun AccountCard(model: AccountSwitcherWidgetModel) {
        val context = LocalContext.current
        val s = widgetScale(model.scalePct)
        Column(
            modifier = widgetSurface()
                .padding(start = (12f * s).dp, end = (12f * s).dp, top = (10f * s).dp, bottom = (6f * s).dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = (4f * s).dp, bottom = (6f * s).dp),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = model.title,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (15f * s).sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    if (!model.canSwitch && model.rows.isNotEmpty()) {
                        Text(
                            text = model.runningHint,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = (11f * s).sp),
                            maxLines = 1
                        )
                    }
                }
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
            }
            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (model.rows.isEmpty()) {
                    item(ID_EMPTY) {
                        Text(
                            text = model.emptyText,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = (12f * s).sp),
                            modifier = GlanceModifier.padding(horizontal = (4f * s).dp, vertical = (6f * s).dp),
                            maxLines = 2
                        )
                    }
                } else {
                    items(model.rows, itemId = { ID_PROFILES + it.name.hashCode() }) { row ->
                        val onClick = if (model.canSwitch && !row.active) {
                            actionStartIntentActivity(
                                Intent(context, MainActivity::class.java).putExtra(EXTRA_WIDGET_ACCOUNT, row.name)
                            )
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
                        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = (5f * s).dp)) {
                            Row(
                                modifier = tile.fillMaxWidth().height((36f * s).dp).padding(horizontal = (12f * s).dp).clickable(onClick),
                                verticalAlignment = Alignment.Vertical.CenterVertically
                            ) {
                                Text(
                                    text = "${if (row.active) "●" else "○"}  ${row.displayName}",
                                    style = TextStyle(color = ink, fontSize = (13f * s).sp, fontWeight = if (row.active) FontWeight.Bold else FontWeight.Medium),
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

class AccountSwitcherWidgetReceiver : BirdSocksWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AccountSwitcherWidget()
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
        val s = widgetScale(model.scalePct)
        Column(
            modifier = widgetSurface()
                .padding(start = (12f * s).dp, end = (12f * s).dp, top = (10f * s).dp, bottom = (6f * s).dp)
                .clickable(actionStartActivity<PeersActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = (4f * s).dp, bottom = (6f * s).dp),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Text(
                    text = model.title,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = (15f * s).sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
                IconAction(R.drawable.ic_widget_refresh, model.refreshLabel, actionRunCallback<RefreshWidgetsAction>(), GlanceTheme.colors.onSurfaceVariant, s)
            }
            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                if (!model.running || model.rows.isEmpty()) {
                    item(ID_EMPTY) {
                        Text(
                            text = model.emptyText,
                            style = TextStyle(color = GlanceTheme.colors.outline, fontSize = (12f * s).sp),
                            modifier = GlanceModifier.padding(horizontal = (4f * s).dp, vertical = (6f * s).dp),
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
                            actionRunCallback<CopyAddressAction>(actionParametersOf(paramAddress to row.ip, paramPeerId to row.id))
                        } else {
                            actionStartActivity<PeersActivity>()
                        }
                        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = (5f * s).dp)) {
                            Column(
                                modifier = tile.fillMaxWidth().padding(horizontal = (12f * s).dp, vertical = (7f * s).dp).clickable(click)
                            ) {
                                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                                    Text(text = "●", style = TextStyle(color = dotColor, fontSize = (9f * s).sp))
                                    Spacer(GlanceModifier.width((5f * s).dp))
                                    Text(
                                        text = row.name,
                                        style = TextStyle(color = ink, fontSize = (13f * s).sp, fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        modifier = GlanceModifier.defaultWeight()
                                    )
                                    if (badge.isNotEmpty()) {
                                        Text(
                                            text = badge,
                                            style = TextStyle(color = ink, fontSize = (10f * s).sp),
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (row.ip.isNotEmpty()) {
                                    Text(
                                        text = row.ip,
                                        style = TextStyle(color = ink, fontSize = (11f * s).sp, fontFamily = FontFamily.Monospace),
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

class PinnedPeersWidgetReceiver : BirdSocksWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PinnedPeersWidget()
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

/** Copy only if the local device or this exact peer still owns the address on screen. */
class CopyAddressAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val address = parameters[paramAddress].orEmpty()
        if (address.isEmpty()) return
        val app = context.applicationContext
        val res = wrapContextWithLocale(app)
        val full = NetbirdState.status.value?.fullStatus
        if (!NetbirdState.isRunning || currentWidgetAddress(full, parameters[paramPeerId]) != address) {
            toast(res.getString(R.string.widget_data_changed), app)
            WidgetUpdates.refresh(app, force = true)
            return
        }
        withContext(Dispatchers.Main) {
            app.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(res.getString(R.string.widget_copy_ip), address))
            Toast.makeText(app, res.getString(R.string.copied_to_clipboard, address), Toast.LENGTH_SHORT).show()
        }
    }
}

/** Resolve the entire endpoint at tap time, even for the separate IP and port buttons. */
class CopyProxyValueAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext
        val res = wrapContextWithLocale(app)
        val mode = ProxyWidgetMode.entries.firstOrNull { it.name == parameters[paramCopyMode] } ?: return
        val lanIp = if (mode == ProxyWidgetMode.LAN && GlobalSettings.isSocksLanShared(app)) {
            withContext(Dispatchers.IO) { NetAddr.lanIpv4() }
        } else null
        val currentMode = decodeProxyConfig(getAppWidgetState(app, WidgetStateDef, glanceId)[WidgetStateKeys.CONFIG]).mode
        val endpoint = verifiedWidgetEndpoint(
            parameters[paramCopyExpectedIp], parameters[paramCopyExpectedPort],
            widgetListenAddress(app), mode,
            lanIp.takeIf { GlobalSettings.isSocksLanShared(app) },
        )
        if (endpoint == null || mode != currentMode) {
            toast(res.getString(R.string.widget_data_changed), app)
            WidgetUpdates.refresh(app, force = true)
            return
        }

        val label = parameters[paramCopyLabel].orEmpty().ifEmpty { res.getString(R.string.widget_copy_ip) }
        var sensitive = false
        val value = when (parameters[paramCopyKind]) {
            "ip" -> NetAddr.host(endpoint)
            "port" -> NetAddr.port(endpoint)?.toString() ?: return
            "all" -> endpoint
            "sager" -> {
                val user = GlobalSettings.getSocksUser(app)
                val pass = GlobalSettings.getSocksPass(app)
                sensitive = user.isNotBlank() && pass.isNotBlank()
                sagerLink(endpoint, user, pass)
            }
            else -> return
        }
        withContext(Dispatchers.Main) {
            val message = res.getString(R.string.copied_to_clipboard, if (sensitive) label else value)
            copyToClipboard(app, label, value, message, sensitive = sensitive)
        }
    }
}
