package app.rch.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.domain.Bucket
import app.rch.domain.Sport
import app.rch.domain.niceTicks
import app.rch.ui.common.Dates
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.color
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Distance per day, month or year (SPEC §7): one bar per bucket, stacked by sport in the sport
 * colors, over hairline gridlines in kilometers. Tap a bar to read it; tap it again to let go.
 */
@Composable
fun DistanceBars(
    buckets: List<Bucket>,
    labels: List<String?>,
    /** Buckets after today are drawn fainter. */
    future: (Bucket) -> Boolean,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    description: String,
    locale: Locale,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontFamily = NumberFont,
    )
    val grid = MaterialTheme.colorScheme.outlineVariant
    val empty = MaterialTheme.colorScheme.outline
    val faint = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.onSurface
    val colors = Sport.entries.associateWith { it.color }
    val maxKm = (buckets.maxOfOrNull { it.distanceM } ?: 0.0) / 1000
    val ticks = remember(maxKm) { niceTicks(0.0, maxOf(maxKm, 1.0), 3).let { t -> if (t.last() < maxKm) t + (t.last() + (t[1] - t[0])) else t } }
    val integer = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val yLabels = remember(ticks, labelStyle) { ticks.map { measurer.measure(integer.format(it), labelStyle) } }
    val xLabels = remember(labels, labelStyle) { labels.map { it?.let { l -> measurer.measure(l, labelStyle) } } }
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selected)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(160.dp)
            .semantics { contentDescription = description }
            .pointerInput(buckets.size) {
                detectTapGestures { pos ->
                    val gutter = (yLabels.maxOfOrNull { it.size.width } ?: 0) + 8.dp.toPx()
                    val slot = (size.width - gutter) / buckets.size
                    val i = ((pos.x - gutter) / slot).toInt()
                    select(if (i !in buckets.indices || i == current) null else i)
                }
            },
    ) {
        val gutter = (yLabels.maxOfOrNull { it.size.width } ?: 0) + 8.dp.toPx()
        val labelHeight = xLabels.firstNotNullOfOrNull { it }?.size?.height ?: yLabels.first().size.height
        val top = yLabels.first().size.height / 2f
        val bottom = size.height - labelHeight - 6.dp.toPx()
        val maxTick = ticks.last()
        fun yOf(km: Double) = (bottom - (km / maxTick) * (bottom - top)).toFloat()

        ticks.forEachIndexed { i, km ->
            val y = yOf(km)
            drawLine(grid, Offset(gutter, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            val label = yLabels[i]
            drawText(label, topLeft = Offset(gutter - 8.dp.toPx() - label.size.width, y - label.size.height / 2))
        }

        val slot = (size.width - gutter) / buckets.size
        val barWidth = (slot * 0.62f).coerceAtMost(28.dp.toPx())
        val radius = CornerRadius(minOf(barWidth / 3, 3.dp.toPx()))
        buckets.forEachIndexed { i, bucket ->
            val x = gutter + slot * i + (slot - barWidth) / 2
            val dim = selected != null && selected != i
            if (bucket.distanceM <= 0) {
                val stub = 3.dp.toPx()
                drawRoundRect(if (future(bucket)) faint else empty, Offset(x, bottom - stub), Size(barWidth, stub), radius)
            } else {
                var y = bottom
                val parts = Sport.entries.filter { (bucket.distanceBySport[it] ?: 0.0) > 0 }
                parts.forEachIndexed { k, sport ->
                    val h = ((bucket.distanceBySport.getValue(sport) / 1000) / maxTick * (bottom - top)).toFloat().coerceAtLeast(2.dp.toPx())
                    val color = colors.getValue(sport).let { if (dim) it.copy(alpha = 0.35f) else it }
                    if (k == parts.lastIndex) {
                        drawRoundRect(color, Offset(x, y - h), Size(barWidth, h), radius)
                        // Square off the bottom corners of the top part where it sits on another.
                        if (k > 0) drawRect(color, Offset(x, y - minOf(h, radius.y)), Size(barWidth, minOf(h, radius.y)))
                    } else {
                        drawRect(color, Offset(x, y - h), Size(barWidth, h))
                    }
                    y -= h
                }
            }
            if (i == selected) {
                drawLine(highlight, Offset(x, bottom + 2.dp.toPx()), Offset(x + barWidth, bottom + 2.dp.toPx()), strokeWidth = 2.dp.toPx())
            }
            xLabels[i]?.let { label ->
                val lx = (x + barWidth / 2 - label.size.width / 2).coerceIn(gutter - 2.dp.toPx(), size.width - label.size.width)
                drawText(label, topLeft = Offset(lx, bottom + 6.dp.toPx()))
            }
        }
    }
}

/** Shares of the sports: a bar in the sport color, with kilometers and percent. */
@Composable
fun ShareRow(sport: Sport, name: String, km: String, percent: Int, fraction: Double) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(km, fontFamily = NumberFont, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(
                "  $percent %",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(52.dp),
                textAlign = TextAlign.End,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(3.dp)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.toFloat().coerceIn(0.01f, 1f))
                    .height(6.dp)
                    .background(sport.color, RoundedCornerShape(3.dp)),
            )
        }
    }
}

/** A month as a calendar (Monday first): active days in the color of their main sport. */
@Composable
fun MonthCalendar(firstDay: LocalDate, activeDays: Map<LocalDate, Sport>, today: LocalDate, locale: Locale) {
    val start = firstDay.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it < firstDay.plusMonths(1) || it.dayOfWeek != DayOfWeek.MONDAY }.toList()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            days.take(7).forEach { d ->
                Text(
                    Dates.weekdayLetter(d, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        days.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEach { d ->
                    Box(Modifier.weight(1f)) {
                        if (d.month == firstDay.month) DayCell(d, activeDays[d], today)
                    }
                }
            }
        }
    }
}

/** The seven days of a week as cells. */
@Composable
fun WeekCells(monday: LocalDate, activeDays: Map<LocalDate, Sport>, today: LocalDate, locale: Locale) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (0 until 7).forEach { i ->
            val d = monday.plusDays(i.toLong())
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(Dates.weekdayLetter(d, locale), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                DayCell(d, activeDays[d], today)
            }
        }
    }
}

@Composable
private fun DayCell(day: LocalDate, sport: Sport?, today: LocalDate) {
    val shape = RoundedCornerShape(8.dp)
    val future = day > today
    val background = when {
        sport != null -> sport.color
        future -> Color.Transparent
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = when {
        sport != null -> Color(0xFF0B0D10)
        future -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    var modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(background, shape)
    modifier = when {
        day == today -> modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape)
        future -> modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
        else -> modifier
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            day.dayOfMonth.toString(),
            fontFamily = NumberFont,
            fontWeight = if (sport != null) FontWeight.Bold else FontWeight.Normal,
            fontSize = 13.sp,
            color = textColor,
        )
    }
}

/** A year as a grid of weeks (columns) and weekdays (rows), like a heat map of active days. */
@Composable
fun YearGrid(year: Int, activeDays: Map<LocalDate, Sport>, today: LocalDate, locale: Locale, description: String) {
    val first = LocalDate.of(year, 1, 1)
    val start = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val end = LocalDate.of(year, 12, 31)
    val weeks = ((end.toEpochDay() - start.toEpochDay()) / 7 + 1).toInt()
    val colors = Sport.entries.associateWith { it.color }
    val idle = MaterialTheme.colorScheme.surfaceContainerHigh
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val monthLabels = remember(year, locale, labelStyle) {
        (1..12).map { m -> measurer.measure(Dates.monthLetter(LocalDate.of(year, m, 1), locale), labelStyle) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 2.dp
        val cell = (maxWidth - gap * (weeks - 1)) / weeks
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(cell * 7 + gap * 6 + 18.dp)
                .semantics { contentDescription = description },
        ) {
            val c = cell.toPx()
            val g = gap.toPx()
            var d = start
            while (d <= end) {
                val col = ((d.toEpochDay() - start.toEpochDay()) / 7).toInt()
                val row = d.dayOfWeek.value - 1
                if (d.year == year && d <= today) {
                    val color = activeDays[d]?.let { colors.getValue(it) } ?: idle
                    drawRoundRect(color, Offset(col * (c + g), row * (c + g)), Size(c, c), CornerRadius(c / 4))
                }
                d = d.plusDays(1)
            }
            (1..12).forEach { m ->
                val day = LocalDate.of(year, m, 1)
                val col = ((day.toEpochDay() - start.toEpochDay()) / 7).toInt()
                drawText(monthLabels[m - 1], topLeft = Offset(col * (c + g), 7 * (c + g) + 2.dp.toPx()))
            }
        }
    }
}
