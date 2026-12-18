package app.rch.ui.stats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.data.local.ActivityEntity
import app.rch.domain.MainMetric
import app.rch.domain.Sport
import app.rch.domain.Statistics
import app.rch.domain.Statistics.localDate
import app.rch.domain.StatsPeriod
import app.rch.domain.StatsReport
import app.rch.domain.rules
import app.rch.ui.common.CardLabel
import app.rch.ui.common.Dates
import app.rch.ui.common.EmptyState
import app.rch.ui.common.RchCard
import app.rch.ui.common.ScreenTitle
import app.rch.ui.common.appContainer
import app.rch.ui.common.durationText
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.record.appLocale
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.color
import app.rch.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/** What a shared statistics image shows: the period holding [anchor], for [sport] or all. */
data class StatsSelection(val period: StatsPeriod, val anchor: LocalDate, val sport: Sport?)

private val DateSaver = Saver<LocalDate, Long>(save = { it.toEpochDay() }, restore = { LocalDate.ofEpochDay(it) })

/**
 * Statistics (SPEC §7): a week, month, year or everything, for one sport or all; totals, the change
 * against the period before, distance per day or month, the sports' shares and the active days.
 */
@Composable
fun StatsScreen(onShare: (StatsSelection) -> Unit, onImport: () -> Unit) {
    val all by appContainer().activities.activities.collectAsStateWithLifecycle(initialValue = null)
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    var period by rememberSaveable { mutableStateOf(StatsPeriod.MONTH) }
    var sport by rememberSaveable { mutableStateOf<Sport?>(null) }
    var anchor by rememberSaveable(stateSaver = DateSaver) { mutableStateOf(today) }

    val report by produceState<StatsReport?>(null, all, period, sport, anchor) {
        val list = all ?: return@produceState
        value = withContext(Dispatchers.Default) { Statistics.report(list, period, anchor, today, sport, zone) }
    }

    StatsContent(
        activities = all,
        report = report,
        today = today,
        onPeriod = { period = it; anchor = today },
        onSport = { sport = it },
        onShift = { anchor = Statistics.shift(period, anchor, it) },
        onShare = { report?.let { r -> onShare(StatsSelection(r.period, anchor, r.sport)) } },
        onImport = onImport,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsContent(
    activities: List<ActivityEntity>?,
    report: StatsReport?,
    today: LocalDate,
    onPeriod: (StatsPeriod) -> Unit,
    onSport: (Sport?) -> Unit,
    onShift: (Int) -> Unit,
    onShare: () -> Unit,
    onImport: () -> Unit,
) {
    val locale = appLocale
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle(stringResource(R.string.tab_stats), Modifier.weight(1f))
            if (report != null && report.totals.count > 0) {
                IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.stats_share)) }
            }
        }
        when {
            activities == null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            activities.isEmpty() -> EmptyState(
                Icons.Outlined.BarChart,
                stringResource(R.string.stats_empty_title),
                stringResource(R.string.stats_empty_text),
            ) { FilledTonalButton(onClick = onImport) { Text(stringResource(R.string.import_open)) } }
            report == null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> {
                PeriodPicker(report.period, onPeriod)
                SportPicker(report.sport, onSport)
                Report(report, today, locale, onShift)
            }
        }
    }
}

@Composable
private fun PeriodPicker(period: StatsPeriod, onPeriod: (StatsPeriod) -> Unit) {
    val labels = listOf(R.string.stats_period_week, R.string.stats_period_month, R.string.stats_period_year, R.string.stats_period_all)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        StatsPeriod.entries.forEachIndexed { i, p ->
            SegmentedButton(
                selected = period == p,
                onClick = { onPeriod(p) },
                shape = SegmentedButtonDefaults.itemShape(i, StatsPeriod.entries.size),
                icon = {},
                label = { Text(stringResource(labels[i]), maxLines = 1) },
            )
        }
    }
}

@Composable
private fun SportPicker(sport: Sport?, onSport: (Sport?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = sport == null, onClick = { onSport(null) }, label = { Text(stringResource(R.string.stats_all_sports)) })
        Sport.entries.forEach { s ->
            FilterChip(
                selected = sport == s,
                onClick = { onSport(if (sport == s) null else s) },
                label = { Text(stringResource(s.label)) },
                leadingIcon = { Icon(s.icon, contentDescription = null, Modifier.size(18.dp), tint = s.color) },
            )
        }
    }
}

/** "December 2026", "Dec 7–13", "2026" or "All time". */
@Composable
fun periodTitle(report: StatsReport, locale: Locale): String = when (report.period) {
    StatsPeriod.WEEK -> Dates.range(report.from, report.until.minusDays(1), locale, withYear = report.from.year != LocalDate.now().year)
    StatsPeriod.MONTH -> Dates.month(report.from, locale)
    StatsPeriod.YEAR -> report.from.year.toString()
    StatsPeriod.ALL -> stringResource(R.string.stats_all_time)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Report(report: StatsReport, today: LocalDate, locale: Locale, onShift: (Int) -> Unit) {
    val totals = report.totals
    val km = stringResource(R.string.unit_km)

    // Period with arrows to earlier and later ones.
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (report.period != StatsPeriod.ALL) {
            IconButton(onClick = { onShift(-1) }, enabled = report.hasEarlier) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.stats_previous))
            }
        }
        Text(
            periodTitle(report, locale),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(horizontal = if (report.period == StatsPeriod.ALL) 0.dp else 4.dp),
        )
        if (report.period != StatsPeriod.ALL) {
            IconButton(onClick = { onShift(1) }, enabled = !report.isCurrent) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.stats_next))
            }
        }
    }

    // The distance, and how it compares.
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Format.kmShort(totals.distanceM, locale), fontFamily = NumberFont, fontWeight = FontWeight.SemiBold, fontSize = 56.sp)
            Text(
                " $km",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        report.comparison?.let { c ->
            val change = c.distanceChange(totals)
            if (change != null) {
                val vs = stringResource(
                    when (report.period) {
                        StatsPeriod.WEEK -> if (c.partial) R.string.stats_vs_same_week else R.string.stats_vs_week
                        StatsPeriod.MONTH -> if (c.partial) R.string.stats_vs_same_month else R.string.stats_vs_month
                        else -> if (c.partial) R.string.stats_vs_same_year else R.string.stats_vs_year
                    },
                )
                val up = change >= 0
                Text(
                    (if (up) "▲ " else "▼ ") + "${abs(change)} % " + vs,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (up) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (totals.count == 0) {
        RchCard {
            Text(
                stringResource(R.string.stats_period_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // Totals as tiles, two in a row.
    val tiles = buildList {
        add(totals.count.toString() to pluralStringResource(R.plurals.stats_activities, totals.count))
        add(durationText(totals.timeMs) to stringResource(R.string.stats_total_time))
        add("${Format.count(Math.round(totals.ascentM).toInt(), locale)} ${stringResource(R.string.unit_m_symbol)}" to stringResource(R.string.stats_ascent))
        totals.longest?.let { a ->
            val sport = Sport.fromKey(a.sport) ?: Sport.RUN
            val day = Dates.dayShort(a.localDate(ZoneId.systemDefault()), locale)
            add("${Format.kmShort(a.distanceM, locale)} $km" to stringResource(R.string.stats_longest, stringResource(sport.label).lowercase(locale), day))
        }
        val sport = report.sport
        if (sport != null && totals.avgSpeed != null) {
            if (sport.rules.metric == MainMetric.SPEED) {
                add("${Format.speed(totals.avgSpeed, locale)} ${stringResource(R.string.unit_kmh)}" to stringResource(R.string.stats_avg_speed))
            } else {
                add("${Format.pace(totals.avgSpeed)} ${stringResource(R.string.unit_per_km)}" to stringResource(R.string.stats_avg_pace))
            }
        }
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        maxItemsInEachRow = 2,
    ) {
        tiles.forEach { (value, label) -> Tile(value, label, Modifier.weight(1f)) }
        if (tiles.size % 2 == 1) Box(Modifier.weight(1f))
    }

    // Distance per day, month or year.
    var selected by remember(report.from, report.period, report.sport) { mutableStateOf<Int?>(null) }
    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    stringResource(
                        when (report.period) {
                            StatsPeriod.WEEK, StatsPeriod.MONTH -> R.string.stats_by_day
                            StatsPeriod.YEAR -> R.string.stats_by_month
                            StatsPeriod.ALL -> R.string.stats_by_year
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                selected?.let { i ->
                    val b = report.buckets[i]
                    val name = when (report.period) {
                        StatsPeriod.WEEK, StatsPeriod.MONTH -> Dates.dayShort(b.start, locale)
                        StatsPeriod.YEAR -> Dates.month(b.start, locale)
                        StatsPeriod.ALL -> b.start.year.toString()
                    }
                    Text("$name · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${Format.kmShort(b.distanceM, locale)} $km", fontFamily = NumberFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
            val labels = report.buckets.mapIndexed { i, b ->
                when (report.period) {
                    StatsPeriod.WEEK -> Dates.weekdayLetter(b.start, locale)
                    StatsPeriod.MONTH -> b.start.dayOfMonth.takeIf { it % 7 == 1 }?.toString()
                    StatsPeriod.YEAR -> Dates.monthLetter(b.start, locale)
                    StatsPeriod.ALL -> if (report.buckets.size <= 8 || i % 2 == report.buckets.lastIndex % 2) "’" + (b.start.year % 100).toString().padStart(2, '0') else null
                }
            }
            DistanceBars(
                buckets = report.buckets,
                labels = labels,
                future = { b ->
                    when (report.period) {
                        StatsPeriod.WEEK, StatsPeriod.MONTH -> b.start > today
                        StatsPeriod.YEAR -> b.start.withDayOfMonth(1) > today
                        StatsPeriod.ALL -> b.start.year > today.year
                    }
                },
                selected = selected,
                onSelect = { selected = it },
                description = stringResource(R.string.stats_chart_description),
                locale = locale,
            )
        }
    }

    // Shares of the sports, when all are shown.
    if (report.sport == null && report.shares.size > 1) {
        RchCard {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.stats_sports), style = MaterialTheme.typography.titleMedium)
                report.shares.forEach { s ->
                    ShareRow(
                        sport = s.sport,
                        name = stringResource(s.sport.label),
                        km = "${Format.kmShort(s.distanceM, locale)} $km",
                        percent = Math.round(s.fraction * 100).toInt(),
                        fraction = s.fraction,
                    )
                }
            }
        }
    }

    // Active days.
    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.stats_active_days), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val active = report.activeDays.size
                Text(
                    if (report.period == StatsPeriod.ALL) {
                        pluralStringResource(R.plurals.stats_active_total, active, active)
                    } else {
                        pluralStringResource(R.plurals.stats_active_of, report.daysSoFar, active, report.daysSoFar)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (report.period) {
                StatsPeriod.WEEK -> WeekCells(report.from, report.activeDays, today, locale)
                StatsPeriod.MONTH -> MonthCalendar(report.from, report.activeDays, today, locale)
                StatsPeriod.YEAR -> YearGrid(report.from.year, report.activeDays, today, locale, stringResource(R.string.stats_year_description))
                StatsPeriod.ALL -> report.activeDays.keys.minOrNull()?.let { first ->
                    val weeks = (java.time.temporal.ChronoUnit.DAYS.between(first, today) + 1).coerceAtLeast(7) / 7.0
                    val perWeek = java.text.NumberFormat.getNumberInstance(locale).apply {
                        minimumFractionDigits = 1
                        maximumFractionDigits = 1
                    }.format(report.activeDays.size / weeks)
                    Text(
                        stringResource(R.string.stats_active_per_week, perWeek, Dates.dayMedium(first, locale)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) {
    RchCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, fontFamily = NumberFont, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

