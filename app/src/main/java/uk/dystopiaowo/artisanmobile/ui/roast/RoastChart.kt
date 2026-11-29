package uk.dystopiaowo.artisanmobile.ui.roast

import android.graphics.Paint
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import uk.dystopiaowo.artisanmobile.roast.RoastEvent
import uk.dystopiaowo.artisanmobile.roast.RoastSessionSnapshot
import uk.dystopiaowo.artisanmobile.roast.RoastSessionStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatus
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanStatusKind
import uk.dystopiaowo.artisanmobile.ui.components.ArtisanSurface
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanColors
import uk.dystopiaowo.artisanmobile.ui.theme.ArtisanTheme
import java.util.Locale
import kotlin.math.max

@Composable
fun RoastChart(
    snapshot: RoastSessionSnapshot,
    channels: List<RoastChartChannelDefinition>,
    modifier: Modifier = Modifier,
    title: String = "即時溫度曲線",
    events: List<RoastEvent> = emptyList(),
) {
    val model = remember(snapshot.samples, snapshot.elapsedMillis, channels) {
        RoastChartModelFactory.create(snapshot, channels)
    }
    val eventMarkers = remember(events, snapshot.samples, channels) {
        RoastChartModelFactory.eventMarkers(events, snapshot, channels)
    }
    val colors = ArtisanTheme.colors

    ArtisanSurface(modifier = modifier) {
        Text(
            text = title,
            color = colors.textPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))

        if (model.series.isEmpty()) {
            ArtisanStatus(
                label = "目前沒有可繪製的溫度 channel",
                kind = ArtisanStatusKind.INFO,
            )
        } else if (!model.hasValues) {
            ArtisanStatus(
                label = if (snapshot.status == RoastSessionStatus.STOPPED) {
                    "此筆烘焙沒有溫度資料"
                } else {
                    "等待溫度資料"
                },
                kind = ArtisanStatusKind.INFO,
            )
        } else {
            RoastChartLegend(model = model, colors = colors)
            Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
            RoastChartLatestValues(snapshot = snapshot, model = model)
            Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
            RoastChartPlot(model = model, markers = eventMarkers, colors = colors)
            Spacer(modifier = Modifier.height(ArtisanTheme.tokens.spacing.compact))
            Text(
                text = "溫度（°C）",
                color = colors.textSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("00:00", color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
                Text(
                    elapsedLabel(model.elapsedMillis),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                text = "經過時間",
                color = colors.textSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun RoastChartLatestValues(
    snapshot: RoastSessionSnapshot,
    model: RoastChartModel,
) {
    val colors = ArtisanTheme.colors
    Text(
        text = "目前值 · 經過 ${elapsedLabel(snapshot.elapsedMillis)}",
        color = colors.textSecondary,
        style = MaterialTheme.typography.labelMedium,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
    ) {
        model.series.forEach { series ->
            val value = snapshot.latestSample?.readings
                ?.firstOrNull { it.channelId == series.channelId }
                ?.value
            Text(
                text = "${series.label} ${value?.let { String.format(Locale.US, "%.1f", it) } ?: "—"}${series.unit?.let { " $it" }.orEmpty()}",
                color = colors.textPrimary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun RoastChartLegend(model: RoastChartModel, colors: ArtisanColors) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ArtisanTheme.tokens.spacing.section),
    ) {
        model.series.forEachIndexed { index, series ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(seriesColor(index, colors), CircleShape),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = series.label,
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun RoastChartPlot(
    model: RoastChartModel,
    markers: List<RoastChartEventMarker>,
    colors: ArtisanColors,
) {
    val values = model.series.flatMap { series -> series.points.mapNotNull { it.value } }
    val minValue = values.minOrNull() ?: 0.0
    val maxValue = values.maxOrNull() ?: 1.0
    val span = max(maxValue - minValue, 1.0)
    val padding = max(span * 0.08, 2.0)
    val yMin = minValue - padding
    val yMax = maxValue + padding
    val ySpan = max(yMax - yMin, 1.0)
    val maxMarkerMillis = markers.maxOfOrNull { it.elapsedMillis } ?: 0L
    val xMax = max(max(model.elapsedMillis, maxMarkerMillis), 1L).toDouble()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp)
            .padding(vertical = 8.dp),
    ) {
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.dp.toPx()
            isFakeBoldText = true
            color = colors.textPrimary.toArgb()
        }
        val placements = RoastChartModelFactory.layoutEventMarkers(
            markers = markers,
            xMaxMillis = xMax.toLong(),
            plotLeft = 0f,
            plotRight = size.width,
            horizontalGap = 6.dp.toPx(),
            measureWidth = { text -> labelPaint.measureText(text) + 12.dp.toPx() },
        )
        val laneCount = (placements.maxOfOrNull { it.lane } ?: -1) + 1
        val pillHeight = 18.dp.toPx()
        val laneStep = 21.dp.toPx()
        val plotTop = if (laneCount > 0) laneCount * laneStep + 6.dp.toPx() else 0f
        val plotHeight = (size.height - plotTop).coerceAtLeast(40f)

        val gridColor = colors.border.copy(alpha = 0.65f)
        repeat(5) { index ->
            val fraction = index / 4f
            val y = plotTop + plotHeight * fraction
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            val x = size.width * fraction
            drawLine(gridColor, Offset(x, plotTop), Offset(x, size.height), strokeWidth = 1f)
        }
        model.series.forEachIndexed { index, series ->
            var previous: Offset? = null
            series.points.forEach { point ->
                val value = point.value
                if (value == null) {
                    previous = null
                } else {
                    val current = Offset(
                        x = (point.elapsedMillis / xMax * size.width).toFloat(),
                        y = (plotTop + plotHeight - ((value - yMin) / ySpan * plotHeight)).toFloat(),
                    )
                    previous?.let { from ->
                        drawLine(
                            color = seriesColor(index, colors),
                            start = from,
                            end = current,
                            strokeWidth = 3f,
                            cap = StrokeCap.Round,
                        )
                    }
                    previous = current
                }
            }
        }
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        placements.forEach { placement ->
            val markerColor = if (placement.marker.isTurningYellow) colors.accent else colors.info
            val topY = placement.lane * laneStep
            drawLine(
                color = markerColor.copy(alpha = 0.7f),
                start = Offset(placement.markerX, topY + pillHeight),
                end = Offset(placement.markerX, size.height),
                strokeWidth = 2f,
                pathEffect = dashEffect,
            )
            val pillWidth = (placement.labelRight - placement.labelLeft).coerceAtLeast(1f)
            drawRoundRect(
                color = markerColor.copy(alpha = 0.16f),
                topLeft = Offset(placement.labelLeft, topY),
                size = Size(pillWidth, pillHeight),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            labelPaint.color = markerColor.toArgb()
            drawContext.canvas.nativeCanvas.drawText(
                placement.marker.label,
                placement.labelLeft + 6.dp.toPx(),
                topY + pillHeight - 5.dp.toPx(),
                labelPaint,
            )
        }
    }
}

private fun seriesColor(index: Int, colors: ArtisanColors): Color = when (index % 2) {
    0 -> colors.accent
    else -> colors.info
}

private fun elapsedLabel(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis.coerceAtLeast(0) / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
