package app.rch.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.domain.Axis
import app.rch.domain.Series
import app.rch.domain.niceTicks
import app.rch.ui.common.RchCard
import app.rch.ui.theme.NumberFont
import java.text.NumberFormat
import java.util.Locale

/**
 * A chart along the route (SPEC §6): one 2 dp line in the sport's color over hairline gridlines,
 * x in kilometers. Touch or drag to read a value; the reading shows in the card's header, where
 * the finger does not cover it, and [selectedKm] is shared with the other chart and the map.
 */
@Composable
fun ChartCard(
    title: String,
    summary: String,
    series: Series,
    axis: Axis,
    totalKm: Double,
    color: Color,
    area: Boolean,
    tickLabel: (Double) -> String,
    readout: (Double) -> String,
    atKm: (Double) -> String,
    selectedKm: Double?,
    onSelect: (Double?) -> Unit,
    description: String,
    locale: Locale,
) {
    val selected = selectedKm?.let { series.indexAt(it) }
    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (selected != null) {
                    Text(
                        readout(series.y[selected]),
                        fontFamily = NumberFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                    Text(
                        " " + atKm(series.x[selected]),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 1.dp),
                    )
                } else {
                    Text(summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LineChart(series, axis, totalKm, color, area, tickLabel, selected, onSelect, description, locale)
        }
    }
}

@Composable
private fun LineChart(
    series: Series,
    axis: Axis,
    totalKm: Double,
    color: Color,
    area: Boolean,
    tickLabel: (Double) -> String,
    selected: Int?,
    onSelect: (Double?) -> Unit,
    description: String,
    locale: Locale,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontFamily = NumberFont,
    )
    val grid = MaterialTheme.colorScheme.outlineVariant
    val cursor = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val yLabels = remember(axis, labelStyle) { axis.ticks.map { measurer.measure(tickLabel(it), labelStyle) } }
    val xTicks = remember(totalKm) { niceTicks(0.0, totalKm, 4) }
    val xLabels = remember(xTicks, labelStyle, locale) {
        // As many decimals as the step needs, the same for every label.
        val step = if (xTicks.size > 1) xTicks[1] - xTicks[0] else 1.0
        val format = NumberFormat.getNumberInstance(locale).apply {
            val digits = when {
                step >= 1 -> 0
                step >= 0.1 -> 1
                else -> 2
            }
            minimumFractionDigits = digits
            maximumFractionDigits = digits
        }
        xTicks.map { measurer.measure(format.format(it), labelStyle) }
    }
    val density = LocalDensity.current
    val gutter = with(density) { (yLabels.maxOf { it.size.width } + 8.dp.roundToPx()).toFloat() }
    val span = totalKm.coerceAtLeast(0.001)
    val isSelected by rememberUpdatedState(selected != null)
    val select by rememberUpdatedState(onSelect)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .semantics { contentDescription = description }
            .pointerInput(gutter, span) {
                fun kmAt(x: Float) = ((x - gutter) / (size.width - gutter)).coerceIn(0f, 1f) * span
                detectTapGestures { select(if (isSelected) null else kmAt(it.x)) }
            }
            .pointerInput(gutter, span) {
                fun kmAt(x: Float) = ((x - gutter) / (size.width - gutter)).coerceIn(0f, 1f) * span
                detectHorizontalDragGestures(onDragStart = { select(kmAt(it.x)) }) { change, _ ->
                    change.consume()
                    select(kmAt(change.position.x))
                }
            },
    ) {
        val labelHeight = yLabels.first().size.height.toFloat()
        val top = labelHeight / 2
        val bottom = size.height - xLabels.first().size.height - 6.dp.toPx()
        val left = gutter
        val right = size.width
        fun xOf(km: Double) = (left + km / span * (right - left)).toFloat()
        fun yOf(value: Double): Float {
            val t = ((value.coerceIn(axis.min, axis.max) - axis.min) / (axis.max - axis.min)).toFloat()
            return if (axis.inverted) top + t * (bottom - top) else bottom - t * (bottom - top)
        }

        // Hairline gridlines with their values at the left.
        axis.ticks.forEachIndexed { i, value ->
            val y = yOf(value)
            drawLine(grid, Offset(left, y), Offset(right, y), strokeWidth = 1.dp.toPx())
            val label = yLabels[i]
            drawText(label, topLeft = Offset(left - 8.dp.toPx() - label.size.width, y - label.size.height / 2))
        }
        xTicks.forEachIndexed { i, km ->
            val label = xLabels[i]
            val x = (xOf(km) - label.size.width / 2).coerceIn(left, size.width - label.size.width)
            drawText(label, topLeft = Offset(x, bottom + 6.dp.toPx()))
        }

        val line = Path()
        for (i in 0 until series.size) {
            val x = xOf(series.x[i])
            val y = yOf(series.y[i])
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        if (area) {
            val fill = Path().apply {
                addPath(line)
                lineTo(xOf(series.x.last()), bottom)
                lineTo(xOf(series.x.first()), bottom)
                close()
            }
            drawPath(fill, color.copy(alpha = 0.10f))
        }
        drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        if (selected != null) {
            val x = xOf(series.x[selected])
            val y = yOf(series.y[selected])
            drawLine(cursor, Offset(x, top), Offset(x, bottom), strokeWidth = 1.dp.toPx())
            drawCircle(surface, radius = 6.dp.toPx(), center = Offset(x, y))
            drawCircle(color, radius = 4.dp.toPx(), center = Offset(x, y))
        }
    }
}
