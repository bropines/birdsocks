package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import kotlin.math.roundToInt

/** Settings card controlling launcher widget scaling with a live Compose preview. */
@Composable
internal fun WidgetScaleSettingsCard() {
    val context = LocalContext.current
    var scalePct by remember { mutableIntStateOf(GlobalSettings.getWidgetScale(context)) }
    val scale = scalePct.coerceIn(GlobalSettings.WIDGET_SCALE_MIN, GlobalSettings.WIDGET_SCALE_MAX) / 100f

    SettingsCard(stringResource(R.string.widget_scale_section)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .settingAnchor(stringResource(R.string.widget_scale_title), outset = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HelpText(stringResource(R.string.widget_scale_desc))

            // Live Compose preview on a subtle launcher-like backdrop
            val backdropColors = listOf(
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(backdropColors))
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Compact ProxyInfoWidget preview
                    Surface(
                        shape = RoundedCornerShape((16f * scale).dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 2.dp,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                horizontal = (12f * scale).dp,
                                vertical = (8f * scale).dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size((7f * scale).dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                    Spacer(Modifier.width((5f * scale).dp))
                                    Text(
                                        text = stringResource(R.string.widget_proxy_title),
                                        fontSize = (12f * scale).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width((5f * scale).dp))
                                    Surface(
                                        shape = RoundedCornerShape((5f * scale).dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.widget_proxy_mode_local),
                                            fontSize = (9f * scale).sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(
                                                horizontal = (5f * scale).dp,
                                                vertical = (1f * scale).dp,
                                            ),
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Spacer(Modifier.height((2f * scale).dp))
                                Text(
                                    text = GlobalSettings.DEFAULT_SOCKS_ADDRESS,
                                    fontSize = (11f * scale).sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width((6f * scale).dp))
                            Surface(
                                shape = RoundedCornerShape((8f * scale).dp),
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Text(
                                    text = stringResource(R.string.widget_proxy_copy_all),
                                    fontSize = (10f * scale).sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(
                                        horizontal = (7f * scale).dp,
                                        vertical = (4f * scale).dp,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // Compact ServiceToggleWidget preview
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 2.dp,
                        modifier = Modifier.size((44f * scale).dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.PowerSettingsNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size((22f * scale).dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.widget_scale_label, scalePct),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        scalePct = GlobalSettings.WIDGET_SCALE_DEFAULT
                        GlobalSettings.setWidgetScale(context, scalePct)
                        WidgetUpdates.request(context, force = true)
                    },
                    enabled = scalePct != GlobalSettings.WIDGET_SCALE_DEFAULT,
                ) {
                    Text(stringResource(R.string.widget_scale_reset))
                }
            }

            Slider(
                value = scalePct.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 5f).roundToInt() * 5)
                        .coerceIn(GlobalSettings.WIDGET_SCALE_MIN, GlobalSettings.WIDGET_SCALE_MAX)
                    if (snapped != scalePct) {
                        scalePct = snapped
                        GlobalSettings.setWidgetScale(context, snapped)
                    }
                },
                onValueChangeFinished = {
                    WidgetUpdates.request(context, force = true)
                },
                valueRange = GlobalSettings.WIDGET_SCALE_MIN.toFloat()..GlobalSettings.WIDGET_SCALE_MAX.toFloat(),
                steps = 8,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
