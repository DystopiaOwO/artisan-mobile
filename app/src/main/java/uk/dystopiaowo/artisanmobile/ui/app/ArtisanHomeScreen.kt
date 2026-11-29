package uk.dystopiaowo.artisanmobile.ui.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.R
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.monitor.MonitorConnectionUiState
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme

@Composable
fun HomeScreen(
    session: RoastSessionSnapshot,
    activeProfileName: String,
    deviceName: String?,
    recoveryNotice: String?,
    onRoast: () -> Unit,
    onDeviceMonitor: () -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    connectionState: MonitorConnectionUiState = MonitorConnectionUiState.DISCONNECTED,
    completionPending: Boolean = false,
    completionSaving: Boolean = false,
) {
    val colors = ArtisanTheme.colors
    val spacing = ArtisanTheme.tokens.spacing
    val running = session.status == RoastSessionStatus.RUNNING
    val returnToRoast = running || completionPending || completionSaving
    val roastAction = stringResource(if (returnToRoast) R.string.home_resume else R.string.home_start)
    val settingsLabel = stringResource(R.string.home_settings)
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val stacked = maxWidth < 360.dp || LocalDensity.current.fontScale > 1.2f
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(spacing.screen),
                verticalArrangement = Arrangement.spacedBy(spacing.screen),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("artisan", style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium,
                        ), color = colors.textPrimary)
                        Text(stringResource(R.string.home_studio), style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary)
                    }
                    IconButton(onClick = onSettings, modifier = Modifier.semantics {
                        contentDescription = settingsLabel
                    }) { HomeSymbol(HomeSymbolKind.SETTINGS, colors.textPrimary) }
                }

                recoveryNotice?.let { ArtisanStatus(it, ArtisanStatusKind.WARNING) }

                // One primary destination, with the entire editorial surface as its touch target.
                Surface(
                    onClick = onRoast,
                    modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
                    shape = RoundedCornerShape(ArtisanTheme.tokens.shapes.surfaceRadius),
                    color = colors.accent,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    val ink = MaterialTheme.colorScheme.onPrimary
                    Column(Modifier.padding(spacing.screen),
                        verticalArrangement = Arrangement.spacedBy(spacing.screen)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(if (returnToRoast) R.string.home_live else R.string.home_workspace),
                                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            HomeSymbol(HomeSymbolKind.ROAST, ink, Modifier.size(48.dp))
                        }
                        Text(
                            if (returnToRoast) session.beanName.orEmpty().ifBlank { stringResource(R.string.home_live) }
                            else stringResource(R.string.home_headline),
                            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Medium),
                        )
                        if (completionSaving) {
                            Text("正在保存烘焙紀錄", style = MaterialTheme.typography.bodyMedium)
                        } else if (completionPending) {
                            Text("烘焙紀錄等待重試保存", style = MaterialTheme.typography.bodyMedium)
                        } else if (running) {
                            Text(stringResource(R.string.home_recording), style = MaterialTheme.typography.bodyMedium)
                        } else if (session.status == RoastSessionStatus.STOPPED) {
                            Text(stringResource(R.string.home_previous_complete), style = MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider(color = ink.copy(alpha = .25f))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(roastAction, style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f))
                            HomeSymbol(HomeSymbolKind.ARROW, ink)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(spacing.section)) {
                    Text(stringResource(R.string.home_tools), style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary)
                    if (stacked) {
                        HomeDestination(HomeSymbolKind.DEVICE, stringResource(R.string.home_device),
                            deviceName ?: stringResource(R.string.home_no_device), onDeviceMonitor,
                            Modifier.fillMaxWidth())
                        HomeDestination(HomeSymbolKind.HISTORY, stringResource(R.string.home_history),
                            stringResource(R.string.home_history_detail), onHistory, Modifier.fillMaxWidth())
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.section)) {
                            HomeDestination(HomeSymbolKind.DEVICE, stringResource(R.string.home_device),
                                deviceName ?: stringResource(R.string.home_no_device), onDeviceMonitor,
                                Modifier.weight(1f))
                            HomeDestination(HomeSymbolKind.HISTORY, stringResource(R.string.home_history),
                                stringResource(R.string.home_history_detail), onHistory, Modifier.weight(1f))
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(spacing.compact)) {
                    HorizontalDivider(color = colors.border)
                    Row(Modifier.fillMaxWidth().padding(top = spacing.compact),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.compact)) {
                        val stateText = stringResource(when (connectionState) {
                            MonitorConnectionUiState.CONNECTED -> R.string.home_connected
                            MonitorConnectionUiState.CONNECTING -> R.string.home_connecting
                            MonitorConnectionUiState.ERROR -> R.string.home_connection_error
                            MonitorConnectionUiState.DISCONNECTED -> R.string.home_disconnected
                        })
                        ArtisanStatus(stateText, when (connectionState) {
                            MonitorConnectionUiState.CONNECTED -> ArtisanStatusKind.CONNECTED
                            MonitorConnectionUiState.CONNECTING -> ArtisanStatusKind.INFO
                            MonitorConnectionUiState.ERROR -> ArtisanStatusKind.ERROR
                            MonitorConnectionUiState.DISCONNECTED -> ArtisanStatusKind.DISCONNECTED
                        })
                    }
                    Text(stringResource(R.string.home_profile, activeProfileName),
                        color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun HomeDestination(
    symbol: HomeSymbolKind,
    title: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ArtisanTheme.colors
    val tokens = ArtisanTheme.tokens
    // Navigation tiles are not action buttons or device rows: each owns one destination.
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { role = Role.Button },
        shape = RoundedCornerShape(tokens.shapes.surfaceRadius),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(Modifier.padding(tokens.spacing.section),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.section)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                HomeSymbol(symbol, colors.accent)
                HomeSymbol(HomeSymbolKind.ARROW, colors.textSecondary)
            }
            Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.compact)) {
                Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(detail, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private enum class HomeSymbolKind { ROAST, DEVICE, HISTORY, SETTINGS, ARROW }

/** Small decorative line symbols; parent controls own their accessible labels. */
@Composable
private fun HomeSymbol(kind: HomeSymbolKind, tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        val stroke = Stroke(width = 1.5f * unit, cap = StrokeCap.Round)
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x: Float, y: Float, xx: Float, yy: Float) =
            drawLine(tint, point(x, y), point(xx, yy), stroke.width, StrokeCap.Round)
        when (kind) {
            HomeSymbolKind.ARROW -> {
                line(5f, 12f, 19f, 12f); line(14f, 7f, 19f, 12f); line(14f, 17f, 19f, 12f)
            }
            HomeSymbolKind.SETTINGS -> {
                for ((y, knob) in listOf(5f to 8f, 12f to 16f, 19f to 10f)) {
                    line(3f, y, knob - 2f, y); line(knob + 2f, y, 21f, y)
                    drawCircle(tint, 2f * unit, point(knob, y), style = stroke)
                }
            }
            HomeSymbolKind.DEVICE -> {
                drawRoundRect(tint, point(3f, 4f), Size(18f * unit, 13f * unit),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit), style = stroke)
                line(8f, 21f, 16f, 21f); line(12f, 17f, 12f, 21f)
                line(7f, 11f, 10f, 8f); line(10f, 8f, 14f, 13f); line(14f, 13f, 17f, 9f)
            }
            HomeSymbolKind.HISTORY -> {
                drawRoundRect(tint, point(5f, 3f), Size(14f * unit, 18f * unit),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit), style = stroke)
                line(9f, 8f, 15f, 8f); line(9f, 12f, 15f, 12f); line(9f, 16f, 13f, 16f)
            }
            HomeSymbolKind.ROAST -> {
                drawOval(tint, point(5f, 2f), Size(14f * unit, 20f * unit), style = stroke)
                val seam = Path().apply {
                    moveTo(14f * unit, 3f * unit)
                    cubicTo(5f * unit, 9f * unit, 19f * unit, 14f * unit, 10f * unit, 21f * unit)
                }
                drawPath(seam, tint, style = stroke)
            }
        }
    }
}
