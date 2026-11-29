package uk.dystopiaowo.artisanmobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme

@Composable
fun ArtisanSurface(
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ArtisanTheme.colors
    val tokens = ArtisanTheme.tokens
    Surface(
        modifier = modifier,
        color = if (raised) colors.surfaceRaised else colors.surface,
        shape = RoundedCornerShape(tokens.shapes.surfaceRadius),
        border = BorderStroke(1.dp, colors.border),
        tonalElevation = if (raised) tokens.elevation.raised else tokens.elevation.surface,
    ) {
        Column(
            modifier = Modifier.padding(tokens.spacing.section),
            content = content,
        )
    }
}

@Composable
fun ArtisanSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ArtisanTheme.colors
    val tokens = ArtisanTheme.tokens
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = colors.textPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(tokens.spacing.section))
        content()
    }
}

@Composable
fun ArtisanMetric(
    label: String,
    value: String,
    unit: String? = null,
    trend: String? = null,
    trendColor: Color? = null,
    detail: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ArtisanTheme.colors
    val tokens = ArtisanTheme.tokens
    ArtisanSurface(modifier = modifier, raised = true) {
        Text(
            text = label,
            color = colors.textSecondary,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = tokens.typography.metricLabelSize,
            ),
        )
        Spacer(modifier = Modifier.height(tokens.spacing.compact))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = colors.textPrimary,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = tokens.typography.metricValueSize,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            unit?.let {
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = it,
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = tokens.typography.metricUnitSize,
                    ),
                )
            }
        }
        detail?.let {
            Spacer(modifier = Modifier.height(tokens.spacing.compact))
            Text(text = it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        trend?.let {
            Spacer(modifier = Modifier.height(tokens.spacing.compact))
            Text(
                text = it,
                color = trendColor ?: colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

enum class ArtisanStatusKind {
    CONNECTED,
    DISCONNECTED,
    WARNING,
    ERROR,
    INFO,
}

@Composable
fun ArtisanStatus(
    label: String,
    kind: ArtisanStatusKind,
    detail: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ArtisanTheme.colors
    val statusColor = when (kind) {
        ArtisanStatusKind.CONNECTED -> colors.success
        ArtisanStatusKind.DISCONNECTED -> colors.textSecondary
        ArtisanStatusKind.WARNING -> colors.warning
        ArtisanStatusKind.ERROR -> colors.danger
        ArtisanStatusKind.INFO -> colors.info
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(statusColor, CircleShape),
        )
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(text = label, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
            detail?.let {
                Text(text = it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

enum class ArtisanActionEmphasis {
    PRIMARY,
    SECONDARY,
}

@Composable
fun ArtisanAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasis: ArtisanActionEmphasis = ArtisanActionEmphasis.PRIMARY,
    enabled: Boolean = true,
) {
    val tokens = ArtisanTheme.tokens
    val shape = RoundedCornerShape(tokens.shapes.controlRadius)
    when (emphasis) {
        ArtisanActionEmphasis.PRIMARY -> Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = ArtisanTheme.colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) { Text(label) }

        ArtisanActionEmphasis.SECONDARY -> OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = shape,
        ) { Text(label) }
    }
}

@Composable
fun ArtisanDeviceRow(
    name: String,
    address: String,
    status: String,
    onConnect: (() -> Unit)? = null,
    onDisconnect: (() -> Unit)? = null,
    onReconnect: (() -> Unit)? = null,
    connectLabel: String,
    disconnectLabel: String,
    reconnectLabel: String,
    modifier: Modifier = Modifier,
) {
    ArtisanSurface(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, color = ArtisanTheme.colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(address, color = ArtisanTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
                ArtisanStatus(status, ArtisanStatusKind.INFO)
            }
            Column(horizontalAlignment = Alignment.End) {
                onConnect?.let {
                    ArtisanAction(connectLabel, it, emphasis = ArtisanActionEmphasis.SECONDARY)
                }
                onDisconnect?.let {
                    ArtisanAction(disconnectLabel, it, emphasis = ArtisanActionEmphasis.SECONDARY)
                }
                onReconnect?.let {
                    ArtisanAction(reconnectLabel, it, emphasis = ArtisanActionEmphasis.SECONDARY)
                }
            }
        }
    }
}

@Composable
fun ArtisanProfileRow(
    displayName: String,
    id: String,
    active: Boolean,
    onSelect: (() -> Unit)? = null,
    activeLabel: String,
    selectableLabel: String,
    modifier: Modifier = Modifier,
) {
    val rowModifier = if (onSelect == null) {
        modifier
    } else {
        modifier.clickable(role = Role.Button, onClick = onSelect)
    }
    ArtisanSurface(modifier = rowModifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(displayName, color = ArtisanTheme.colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(id, color = ArtisanTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
            ArtisanStatus(
                label = if (active) activeLabel else selectableLabel,
                kind = if (active) ArtisanStatusKind.CONNECTED else ArtisanStatusKind.INFO,
            )
        }
    }
}

@Composable
fun ArtisanDebugValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = ArtisanTheme.colors
    val tokens = ArtisanTheme.tokens
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.width(tokens.spacing.section))
        Text(
            text = value,
            color = colors.textPrimary,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = tokens.typography.debugValueSize,
            ),
        )
    }
}
