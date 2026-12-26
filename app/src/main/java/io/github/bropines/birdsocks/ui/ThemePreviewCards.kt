package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A surface / mode option displayed as a mini-UI swatch card. */
internal data class ThemeModeCardItem(
    val id: String,
    val label: String,
    val scheme: ColorScheme,
    val splitScheme: ColorScheme? = null,
)

/** An accent / color palette option displayed as a VKX-inspired swatch card. */
internal data class AccentCardItem(
    val id: String,
    val label: String,
    val scheme: ColorScheme,
    val isDynamic: Boolean = false,
)

/** Full-width row of mini-UI surface/theme preview cards. */
@Composable
internal fun ThemeModePreviewRow(
    items: List<ThemeModeCardItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBorder = MaterialTheme.colorScheme.primary
    val inactiveBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val cardShape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item ->
            val selected = item.id == selectedId
            val source = remember { MutableInteractionSource() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .tvFocusRing(source, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .selectable(
                        selected = selected,
                        interactionSource = source,
                        indication = LocalIndication.current,
                        role = Role.RadioButton,
                        onClick = { onSelect(item.id) },
                    )
                    .semantics { contentDescription = item.label }
                    .padding(vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(cardShape)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) activeBorder else inactiveBorder,
                            shape = cardShape,
                        ),
                ) {
                    if (item.splitScheme != null) {
                        Row(Modifier.fillMaxSize()) {
                            MiniUiHalf(item.scheme, Modifier.weight(1f).fillMaxHeight())
                            MiniUiHalf(item.splitScheme, Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        MiniUiPreview(item.scheme, Modifier.fillMaxSize())
                    }

                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(5.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(activeBorder),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) activeBorder else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MiniUiPreview(scheme: ColorScheme, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(scheme.surface)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Mini top card block
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.2f)
                .clip(RoundedCornerShape(7.dp))
                .background(scheme.surfaceContainerHigh),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(width = 22.dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(scheme.primary),
            )
        }
        // Two bottom mini pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.7f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp))
                    .background(scheme.surfaceVariant),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp))
                    .background(scheme.primaryContainer),
            )
        }
    }
}

@Composable
private fun MiniUiHalf(scheme: ColorScheme, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(scheme.surface)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.2f)
                .clip(RoundedCornerShape(5.dp))
                .background(scheme.surfaceContainerHigh),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.7f)
                .clip(RoundedCornerShape(4.dp))
                .background(scheme.primaryContainer),
        )
    }
}

/** Horizontal scrollable row of VKX-inspired accent/palette preview cards. */
@Composable
internal fun AccentPalettePreviewRow(
    items: List<AccentCardItem>,
    selectedId: String,
    onSelect: (AccentCardItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(16.dp)
    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerLow
    val inactiveBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { item ->
            val selected = item.id == selectedId
            val primary = item.scheme.primary
            val borderColor = if (selected) primary else inactiveBorder
            val source = remember { MutableInteractionSource() }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(72.dp)
                    .tvFocusRing(source, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .selectable(
                        selected = selected,
                        interactionSource = source,
                        indication = LocalIndication.current,
                        role = Role.RadioButton,
                        onClick = { onSelect(item) },
                    )
                    .semantics { contentDescription = item.label }
                    .padding(vertical = 2.dp),
            ) {
                Column(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(cardShape)
                        .background(surfaceBg)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = borderColor,
                            shape = cardShape,
                        )
                        .padding(8.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        // Top-left rounded square in primary
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(primary),
                        )
                        // Top-right radio ring in primary
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .border(2.dp, primary, CircleShape)
                                .background(if (selected) primary else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = item.scheme.onPrimary,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                    }

                    // Bottom 3-step tonal pill: primary / primaryContainer / secondaryContainer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(5.dp)),
                    ) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(primary))
                        Box(Modifier.weight(1f).fillMaxHeight().background(item.scheme.primaryContainer))
                        Box(Modifier.weight(1f).fillMaxHeight().background(item.scheme.secondaryContainer))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
