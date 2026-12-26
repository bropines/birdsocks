package io.github.bropines.birdsocks.ui.settings

import io.github.bropines.birdsocks.ui.settingAnchor
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.bropines.birdsocks.ui.isTv
import io.github.bropines.birdsocks.ui.tvFocusRing
import io.github.bropines.birdsocks.ui.HelpText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.Gestures
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.PeerSwipe
import io.github.bropines.birdsocks.core.SegmentedChipItem
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.StatusHold
import io.github.bropines.birdsocks.core.StatusSwipe
import io.github.bropines.birdsocks.ui.AppModalSheet
import io.github.bropines.birdsocks.ui.MainHiddenRow
import io.github.bropines.birdsocks.ui.MainLayoutRow
import io.github.bropines.birdsocks.ui.ModeTile
import io.github.bropines.birdsocks.ui.ModeTileRow
import io.github.bropines.birdsocks.ui.PickerOption
import io.github.bropines.birdsocks.ui.PickerSheet
import io.github.bropines.birdsocks.ui.TunnelSection
import io.github.bropines.birdsocks.ui.SettingsCard
import io.github.bropines.birdsocks.ui.SettingsClickableItem
import io.github.bropines.birdsocks.ui.SettingsSwitchItem
import io.github.bropines.birdsocks.ui.SheetFooterSpacer
import io.github.bropines.birdsocks.ui.SheetHeader
import io.github.bropines.birdsocks.ui.SheetScrollBody
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import io.github.bropines.birdsocks.ui.AccentCardItem
import io.github.bropines.birdsocks.ui.AccentPalettePreviewRow
import io.github.bropines.birdsocks.ui.ThemeModeCardItem
import io.github.bropines.birdsocks.ui.ThemeModePreviewRow
import io.github.bropines.birdsocks.ui.WidgetScaleSettingsCard
import io.github.bropines.birdsocks.ui.theme.presetColorScheme
import io.github.bropines.birdsocks.ui.theme.toAmoled
import io.github.bropines.birdsocks.ui.theme.toHighContrast
import io.github.bropines.birdsocks.ui.theme.findActivity
import androidx.compose.ui.platform.LocalContext

/** The theme the Activity draws with, and how to change it; held by the Activity so a change repaints at once. */
class Appearance(
    val theme: String, val onTheme: (String) -> Unit,
    val preset: String, val onPreset: (String) -> Unit,
    val dynamicColor: Boolean, val onDynamicColor: (Boolean) -> Unit,
    val amoled: Boolean, val onAmoled: (Boolean) -> Unit
)

data class PresetItem(val id: String, val color: Color, val name: String)

/** Settings → Appearance & language. */
@Composable
internal fun AppearanceSection(a: Appearance) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (a.theme) {
        "light" -> false
        "dark", "contrast" -> true
        else -> systemDark
    }
    val dynamicSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    val baseLight = if (a.dynamicColor && dynamicSupported) dynamicLightColorScheme(context) else presetColorScheme(a.preset, isDark = false)
    val baseDark = if (a.dynamicColor && dynamicSupported) dynamicDarkColorScheme(context) else presetColorScheme(a.preset, isDark = true)
    val amoledDark = baseDark.toAmoled()
    val contrastDark = baseDark.toHighContrast()

    SettingsCard(stringResource(R.string.settings_sect_personalization)) {
        val selectedModeId = when {
            a.theme == "contrast" -> "contrast"
            a.theme == "dark" && a.amoled -> "amoled"
            else -> a.theme
        }
        val modeItems = listOf(
            ThemeModeCardItem(
                id = "system",
                label = stringResource(R.string.settings_theme_system),
                scheme = baseLight,
                splitScheme = baseDark,
            ),
            ThemeModeCardItem(
                id = "light",
                label = stringResource(R.string.settings_theme_light),
                scheme = baseLight,
            ),
            ThemeModeCardItem(
                id = "dark",
                label = stringResource(R.string.settings_theme_dark),
                scheme = baseDark,
            ),
            ThemeModeCardItem(
                id = "amoled",
                label = stringResource(R.string.settings_theme_amoled),
                scheme = amoledDark,
            ),
            ThemeModeCardItem(
                id = "contrast",
                label = stringResource(R.string.settings_theme_contrast),
                scheme = contrastDark,
            ),
        )
        Column(Modifier.settingAnchor(stringResource(R.string.settings_theme_title), outset = 6.dp)) {
            Text(stringResource(R.string.settings_theme_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            ThemeModePreviewRow(
                items = modeItems,
                selectedId = selectedModeId,
                onSelect = { modeId ->
                    when (modeId) {
                        "system" -> a.onTheme("system")
                        "light" -> a.onTheme("light")
                        "dark" -> {
                            a.onTheme("dark")
                            if (a.amoled) a.onAmoled(false)
                        }
                        "amoled" -> {
                            a.onTheme("dark")
                            if (!a.amoled) a.onAmoled(true)
                        }
                        "contrast" -> {
                            a.onTheme("contrast")
                            if (a.amoled) a.onAmoled(false)
                        }
                    }
                },
            )
        }

        Spacer(Modifier.height(14.dp))
        val accentItems = buildList {
            if (dynamicSupported) {
                val dynScheme = if (effectiveDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                add(
                    AccentCardItem(
                        id = "dynamic",
                        label = stringResource(R.string.settings_preset_dynamic),
                        scheme = dynScheme,
                        isDynamic = true,
                    )
                )
            }
            val presets = listOf(
                "default" to R.string.settings_preset_default,
                "lavender" to R.string.settings_preset_lavender,
                "emerald" to R.string.settings_preset_emerald,
                "teal" to R.string.settings_preset_teal,
                "sapphire" to R.string.settings_preset_sapphire,
                "coral" to R.string.settings_preset_coral,
                "amber" to R.string.settings_preset_amber,
                "monochrome" to R.string.settings_preset_monochrome,
                "tokionight" to R.string.settings_preset_tokionight,
            )
            presets.forEach { (id, labelRes) ->
                val scheme = presetColorScheme(id, effectiveDark).let {
                    when {
                        a.theme == "contrast" -> it.toHighContrast()
                        effectiveDark && a.amoled -> it.toAmoled()
                        else -> it
                    }
                }
                add(
                    AccentCardItem(
                        id = id,
                        label = stringResource(labelRes),
                        scheme = scheme,
                    )
                )
            }
        }
        val selectedAccentId = if (a.dynamicColor && dynamicSupported) "dynamic" else a.preset
        Column(Modifier.settingAnchor(stringResource(R.string.settings_palette_title), outset = 6.dp)) {
            Text(stringResource(R.string.settings_palette_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            AccentPalettePreviewRow(
                items = accentItems,
                selectedId = selectedAccentId,
                onSelect = { item ->
                    if (item.isDynamic) {
                        a.onDynamicColor(true)
                    } else {
                        if (a.dynamicColor) a.onDynamicColor(false)
                        a.onPreset(item.id)
                    }
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.settings_lang_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        LanguagePicker(Modifier.settingAnchor(stringResource(R.string.settings_lang_title), outset = 6.dp))

        var currentScale by remember { mutableIntStateOf(GlobalSettings.getUiScale(context)) }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.settingAnchor(stringResource(R.string.settings_ui_scale_title), outset = 6.dp)) {
            Text(stringResource(R.string.settings_ui_scale_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            HelpText(stringResource(R.string.settings_ui_scale_desc))
            Spacer(Modifier.height(8.dp))
            SlidingSegmentedChips(
                items = GlobalSettings.UI_SCALES.map { SegmentedChipItem("$it%") },
                selectedIndex = GlobalSettings.UI_SCALES.indexOf(currentScale).coerceAtLeast(0),
                onOptionSelected = { idx ->
                    val percent = GlobalSettings.UI_SCALES[idx]
                    if (percent != currentScale) {
                        currentScale = percent
                        GlobalSettings.setUiScale(context, percent)
                        context.findActivity()?.recreate()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                height = 38.dp
            )
        }

        if (dynamicSupported) {
            Spacer(Modifier.height(12.dp))
            SettingsSwitchItem(stringResource(R.string.settings_dynamic_color_title), stringResource(R.string.settings_dynamic_color_desc), Icons.Default.Palette, a.dynamicColor, onCheckedChange = a.onDynamicColor)
        }
        SettingsSwitchItem(stringResource(R.string.settings_amoled_black_title), stringResource(R.string.settings_amoled_black_desc), Icons.Default.Contrast, a.amoled, onCheckedChange = a.onAmoled)
        AppIconRow()
    }
    WidgetScaleSettingsCard()
    // The main screen's arrangement: its editor, and what was taken off it (ui/MainHiddenItems.kt).
    SettingsCard(stringResource(R.string.settings_main_screen)) {
        MainLayoutRow()
        MainHiddenRow()
    }
    GesturesCard()
}

private data class SwipeArea(
    val title: Int,
    val desc: Int,
    val icon: ImageVector,
    val keyToEnd: String,
    val keyToStart: String,
    val choices: List<Pair<String, Int>>,
    val toEnd: (android.content.Context) -> String,
    val toStart: (android.content.Context) -> String,
)

private fun peerSwipeLabel(s: PeerSwipe) = when (s) {
    PeerSwipe.NONE -> R.string.gesture_none
    PeerSwipe.COPY_IP -> R.string.gesture_peer_copy_ip
    PeerSwipe.COPY_NAME -> R.string.gesture_peer_copy_name
    PeerSwipe.COPY_AS -> R.string.gesture_peer_copy_as
    PeerSwipe.DETAILS -> R.string.gesture_peer_details
}

internal fun statusHoldLabel(h: StatusHold): Int = when (h) {
    StatusHold.NONE -> R.string.gesture_none
    StatusHold.TUNNEL_MODE -> R.string.gesture_status_hold_mode
    StatusHold.OPEN_SETTINGS -> R.string.gesture_status_hold_settings
    StatusHold.OPEN_ACCOUNTS -> R.string.gesture_status_hold_accounts
}

private fun statusSwipeLabel(s: StatusSwipe) = when (s) {
    StatusSwipe.NONE -> R.string.gesture_none
    StatusSwipe.NEXT_ACCOUNT -> R.string.gesture_status_next_account
    StatusSwipe.PREV_ACCOUNT -> R.string.gesture_status_prev_account
    StatusSwipe.EXIT_NODE_TOGGLE -> R.string.gesture_status_exit_toggle
    StatusSwipe.EXIT_NODE_PICKER -> R.string.gesture_status_exit_picker
    StatusSwipe.RECONNECT -> R.string.gesture_status_reconnect
    StatusSwipe.OPEN_PEERS -> R.string.gesture_status_open_peers
    StatusSwipe.OPEN_LOGS -> R.string.gesture_status_open_logs
    StatusSwipe.OPEN_SETTINGS -> R.string.gesture_status_open_settings
    StatusSwipe.OPEN_NETWORKS -> R.string.gesture_status_open_networks
    StatusSwipe.OPEN_DNS -> R.string.gesture_status_open_dns
    StatusSwipe.OPEN_DIAGNOSTICS -> R.string.gesture_status_open_diagnostics
}

private val peerSwipeArea = SwipeArea(
    R.string.gestures_peer_title, R.string.gestures_peer_desc, Icons.Default.Devices,
    Gestures.KEY_PEER_TO_END, Gestures.KEY_PEER_TO_START,
    PeerSwipe.entries.map { it.id to peerSwipeLabel(it) },
    { Gestures.peerToEnd(it).id }, { Gestures.peerToStart(it).id },
)

private val statusSwipeArea = SwipeArea(
    R.string.gestures_status_title, R.string.gestures_status_desc, Icons.Default.Swipe,
    Gestures.KEY_STATUS_TO_END, Gestures.KEY_STATUS_TO_START,
    StatusSwipe.entries.map { it.id to statusSwipeLabel(it) },
    { Gestures.statusToEnd(it).id }, { Gestures.statusToStart(it).id },
)

/** Settings → Appearance → Gestures: back preview and configurable swipes. */
@Composable
private fun GesturesCard() {
    val context = LocalContext.current
    SettingsCard(stringResource(R.string.gestures_section)) {
        var predictiveBack by remember { mutableStateOf(Gestures.predictiveBack(context)) }
        SettingsSwitchItem(
            stringResource(R.string.gestures_back_title),
            stringResource(R.string.gestures_back_desc),
            Icons.Default.SwipeLeft,
            predictiveBack
        ) {
            Gestures.setPredictiveBack(context, it)
            predictiveBack = it
        }

        val holdChoices = remember {
            StatusHold.entries.filter { it != StatusHold.TUNNEL_MODE || TunnelSection.AVAILABLE }
        }
        var hold by remember { mutableStateOf(Gestures.statusHold(context)) }
        var pickingHold by remember { mutableStateOf(false) }
        SettingsClickableItem(
            title = stringResource(R.string.gestures_status_hold_title),
            subtitle = stringResource(statusHoldLabel(hold)),
            icon = Icons.Default.TouchApp,
            onClick = { pickingHold = true }
        )
        if (pickingHold) {
            PickerSheet(
                title = stringResource(R.string.gestures_status_hold_title),
                options = holdChoices.map { PickerOption(it, stringResource(statusHoldLabel(it))) },
                selected = hold,
                onPick = {
                    Gestures.set(context, Gestures.KEY_STATUS_HOLD, it.id)
                    hold = it
                },
                onDismiss = { pickingHold = false },
            )
        }

        val chosen = remember {
            mutableStateMapOf(
                peerSwipeArea.keyToEnd to peerSwipeArea.toEnd(context),
                peerSwipeArea.keyToStart to peerSwipeArea.toStart(context),
                statusSwipeArea.keyToEnd to statusSwipeArea.toEnd(context),
                statusSwipeArea.keyToStart to statusSwipeArea.toStart(context),
            )
        }
        var picking by remember { mutableStateOf<SwipeArea?>(null) }
        val toEndWord = stringResource(R.string.gestures_to_end)
        val toStartWord = stringResource(R.string.gestures_to_start)

        val peerLabels = peerSwipeArea.choices.associate { (id, res) -> id to stringResource(res) }
        SettingsClickableItem(
            title = stringResource(R.string.gestures_peer_title),
            subtitle = "${stringResource(R.string.gestures_peer_desc)}. " + stringResource(
                R.string.gestures_summary,
                peerLabels[chosen[peerSwipeArea.keyToEnd]].orEmpty(),
                peerLabels[chosen[peerSwipeArea.keyToStart]].orEmpty(),
            ),
            icon = peerSwipeArea.icon,
            onClick = { picking = peerSwipeArea }
        )

        val statusLabels = statusSwipeArea.choices.associate { (id, res) -> id to stringResource(res) }
        SettingsClickableItem(
            title = stringResource(R.string.gestures_status_title),
            subtitle = "${stringResource(R.string.gestures_status_desc)}. " + stringResource(
                R.string.gestures_summary,
                statusLabels[chosen[statusSwipeArea.keyToEnd]].orEmpty(),
                statusLabels[chosen[statusSwipeArea.keyToStart]].orEmpty(),
            ),
            icon = statusSwipeArea.icon,
            onClick = { picking = statusSwipeArea }
        )

        picking?.let { area ->
            val title = stringResource(area.title)
            val options = area.choices.map { (id, res) -> id to stringResource(res) }
            SwipeChoiceSheet(
                title = title,
                directions = listOf(toEndWord to area.keyToEnd, toStartWord to area.keyToStart),
                options = options,
                chosen = { chosen[it] },
                onChoose = { key, id ->
                    Gestures.set(context, key, id)
                    chosen[key] = id
                },
                onDismiss = { picking = null },
            )
        }
    }
}

/**
 * One swipe's two directions in one sheet: under each direction's name, its choices as chips,
 * the current one selected. A tap applies at once; the sheet stays until it is closed.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SwipeChoiceSheet(
    title: String,
    directions: List<Pair<String, String>>,
    options: List<Pair<String, String>>,
    chosen: (key: String) -> String?,
    onChoose: (key: String, id: String) -> Unit,
    onDismiss: () -> Unit,
) {
    AppModalSheet(onDismissRequest = onDismiss) {
        SheetHeader(title = title, onClose = onDismiss)
        SheetScrollBody(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            directions.forEachIndexed { i, (word, key) ->
                Text(
                    word,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (i == 0) 4.dp else 12.dp)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    options.forEach { (id, label) ->
                        FilterChip(
                            selected = chosen(key) == id,
                            onClick = { onChoose(key, id) },
                            label = { Text(label) },
                            shape = MaterialTheme.shapes.small,
                        )
                    }
                }
            }
        }
        SheetFooterSpacer(24.dp)
    }
}
