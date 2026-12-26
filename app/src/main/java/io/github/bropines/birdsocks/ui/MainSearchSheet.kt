package io.github.bropines.birdsocks.ui

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.MainItem
import io.github.bropines.birdsocks.core.MainLayout
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Unified pull-down quick search sheet for the main screen:
 * searches across both main screen blocks/features ([MainItem]) and all app settings
 * (reusing [SettingsCatalog] and [SettingsSearchState]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun MainSearchSheet(
    layout: MainLayout,
    onOpenItem: (MainItem) -> Unit,
    onAddItem: (MainItem) -> Unit,
    onAddAndEdit: (MainItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }

    // Reuse the existing Settings search engine (EN/RU + history + highlights + unavailable hints).
    var pendingSettingId by remember { mutableStateOf<String?>(null) }
    val settingsSearch = rememberSettingsSearch(initialQuery = null) { section ->
        val settingId = pendingSettingId
        pendingSettingId = null
        onDismiss()
        val intent = SettingsSections.intent(context, section).apply {
            if (!settingId.isNullOrBlank()) {
                putExtra(SettingsActivity.EXTRA_OPEN_SETTING, settingId)
            }
        }
        context.startActivity(intent)
    }

    val query = settingsSearch.query
    val trimmed = query.trim()

    // Prepare localized lookup texts for MainItems so both EN and RU queries work regardless of UI language.
    val mainEntries = remember(context) {
        val enRes = runCatching {
            val cfg = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("en")) }
            context.createConfigurationContext(cfg).resources
        }.getOrNull() ?: context.resources
        val ruRes = runCatching {
            val cfg = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("ru")) }
            context.createConfigurationContext(cfg).resources
        }.getOrNull() ?: context.resources

        MainItem.entries
            .filter(mainItemsOffered)
            .map { item ->
                val spec = item.spec()
                val title = context.getString(spec.title)
                val desc = context.getString(spec.desc)
                val haystack = buildString {
                    append(title.lowercase())
                    append(' ')
                    append(desc.lowercase())
                    append(' ')
                    append(enRes.getString(spec.title).lowercase())
                    append(' ')
                    append(enRes.getString(spec.desc).lowercase())
                    append(' ')
                    append(ruRes.getString(spec.title).lowercase())
                    append(' ')
                    append(ruRes.getString(spec.desc).lowercase())
                }
                MainSearchItemEntry(item = item, spec = spec, title = title, desc = desc, haystack = haystack)
            }
    }

    val visibleMainEntries = remember(mainEntries, layout) {
        val firstUnusedSpacer = MainItem.entries.firstOrNull { it.isSpacer && it !in layout && mainItemsOffered(it) }
        val shownSpacer = firstUnusedSpacer ?: MainItem.entries.firstOrNull { it.isSpacer && mainItemsOffered(it) }
        mainEntries.filter { !it.item.isSpacer || it.item == shownSpacer }
    }

    val hiddenEntries = remember(visibleMainEntries, layout) {
        visibleMainEntries.filter { it.item !in layout }
    }

    val matchingMainEntries = remember(visibleMainEntries, hiddenEntries, layout, trimmed) {
        if (trimmed.isEmpty()) {
            hiddenEntries
        } else {
            val tokens = trimmed.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            visibleMainEntries
                .filter { entry -> tokens.all { token -> token in entry.haystack } }
                .sortedWith(
                    compareByDescending<MainSearchItemEntry> { entry ->
                        entry.title.lowercase().startsWith(trimmed.lowercase())
                    }.thenBy { entry ->
                        if (entry.item !in layout) 0 else 1
                    }
                )
        }
    }

    val settingsResults = settingsSearch.results
    val settingsRows = remember(settingsResults, trimmed) {
        val groups = settingsResults?.groups.orEmpty()
        if (trimmed.isEmpty()) {
            groups.flatMap { it.rows }.distinctBy { it.id }.take(8)
        } else {
            groups.flatMap { it.rows }
        }
    }

    val hasAnyResults = matchingMainEntries.isNotEmpty() || settingsRows.isNotEmpty()

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }

    AppModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { settingsSearch.query = it },
                placeholder = {
                    Text(
                        stringResource(R.string.main_search_hint),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { settingsSearch.query = "" }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.main_search_clear),
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .focusRequester(focusRequester),
            )

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (trimmed.isNotEmpty() && !hasAnyResults) {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.main_search_empty, trimmed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 20.dp),
                        )
                    }
                }

                // A. Main screen blocks & features
                if (matchingMainEntries.isNotEmpty()) {
                    item(key = "heading:main") {
                        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                            Text(
                                text = stringResource(
                                    if (trimmed.isEmpty()) R.string.main_search_section_hidden
                                    else R.string.main_search_section_blocks
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            val anyHidden = matchingMainEntries.any { it.item !in layout }
                            if (anyHidden) {
                                Text(
                                    text = stringResource(R.string.main_search_hidden_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }

                    items(matchingMainEntries, key = { "main:${it.item.id}" }) { entry ->
                        val onScreen = entry.item in layout
                        MainSearchBlockRow(
                            entry = entry,
                            onScreen = onScreen,
                            onClick = {
                                if (onScreen) {
                                    onDismiss()
                                    if (entry.item.opens) {
                                        onOpenItem(entry.item)
                                    }
                                } else if (entry.item.opens) {
                                    onDismiss()
                                    onOpenItem(entry.item)
                                } else {
                                    onAddItem(entry.item)
                                }
                            },
                            onLongClick = if (!onScreen) {
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onAddAndEdit(entry.item)
                                }
                            } else null,
                            onAddClick = { onAddItem(entry.item) },
                        )
                    }
                }

                // B. All app settings (from SettingsCatalog + SettingsSearchState)
                if (settingsRows.isNotEmpty()) {
                    item(key = "heading:settings") {
                        Text(
                            text = stringResource(R.string.main_search_section_settings),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(
                                start = 4.dp,
                                end = 4.dp,
                                top = if (matchingMainEntries.isNotEmpty()) 12.dp else 4.dp,
                                bottom = 4.dp,
                            ),
                        )
                    }

                    items(settingsRows, key = { "setting:${it.id}" }) { row ->
                        MainSearchSettingRow(row = row) {
                            pendingSettingId = row.id
                            settingsSearch.open(row.id)
                        }
                    }
                }
            }
        }
    }
}

private data class MainSearchItemEntry(
    val item: MainItem,
    val spec: MainItemSpec,
    val title: String,
    val desc: String,
    val haystack: String,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MainSearchBlockRow(
    entry: MainSearchItemEntry,
    onScreen: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onAddClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = entry.spec.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (onScreen) "${stringResource(R.string.main_search_on_screen)} · ${entry.desc}" else entry.desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!onScreen) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    onClick = onAddClick,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.main_search_add),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MainSearchSettingRow(
    row: SettingsSearchRow,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    val mark = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        ListItem(
            overlineContent = {
                Text(
                    text = buildAnnotatedString {
                        append(highlightText(row.trail, row.trailMarks, mark))
                        if (row.matched != null) {
                            append(" · ")
                            append(highlightText(row.matched, row.matchedMarks, mark))
                        }
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    text = highlightText(row.summary, row.summaryMarks, mark),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingContent = {
                Icon(
                    imageVector = row.icon,
                    contentDescription = null,
                    tint = if (row.unavailable) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(
                    text = highlightText(row.title, row.titleMarks, mark),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
}

private fun highlightText(text: String, marks: List<IntRange>, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    for (range in marks) {
        addStyle(style, range.first.coerceIn(0, text.length), (range.last + 1).coerceIn(0, text.length))
    }
}
