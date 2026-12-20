package io.github.bropines.birdsocks.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R

/** Equal-height row of [ModeTile] cards (ported from TailSocks). */
@Composable
internal fun ModeTileRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

/**
 * One selectable mode tile: circular icon badge, title, and on the currently
 * active mode a filled container plus an "Active" label (or a checkmark badge
 * when [nested] is true). Danger modes (such as Root) use error tones.
 */
@Composable
internal fun ModeTile(
    title: String,
    icon: ImageVector,
    active: Boolean,
    viewing: Boolean = active,
    danger: Boolean = false,
    busy: Boolean = false,
    nested: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        when {
            active && danger -> scheme.errorContainer
            active -> scheme.primaryContainer
            viewing -> scheme.secondaryContainer
            else -> scheme.surfaceContainerHigh
        },
        label = "modeTileBg"
    )
    val contentColor = when {
        active && danger -> scheme.onErrorContainer
        active -> scheme.onPrimaryContainer
        viewing -> scheme.onSecondaryContainer
        else -> scheme.onSurfaceVariant
    }
    val accent = when {
        danger -> scheme.error
        active || viewing -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    val border = when {
        active -> null
        viewing -> BorderStroke(1.5.dp, if (danger) scheme.error else scheme.primary)
        else -> BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f))
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.95f else 1f,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "modeTileScale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = MaterialTheme.shapes.large,
        color = container,
        border = border,
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = if (nested) 84.dp else 104.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics {
                selected = active
                role = Role.RadioButton
            }
    ) {
        if (nested && active) {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.TopEnd) {
                Icon(Icons.Default.Check, null, tint = contentColor, modifier = Modifier.size(16.dp))
            }
        }
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = if (nested) 8.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier
                    .size(if (nested) 34.dp else 40.dp)
                    .background(
                        if (active) accent else accent.copy(alpha = 0.14f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = if (active) scheme.onPrimary else accent
                    )
                } else {
                    Icon(
                        icon,
                        null,
                        tint = if (active) (if (danger) scheme.onError else scheme.onPrimary) else accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (active || viewing) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = if (nested) 2 else 1,
                textAlign = TextAlign.Center
            )
            if (!nested) {
                AnimatedVisibility(active) {
                    Text(
                        stringResource(R.string.nb_mode_active),
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.85f),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}
