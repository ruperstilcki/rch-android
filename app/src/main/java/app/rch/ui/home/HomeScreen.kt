package app.rch.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.data.local.ActivityEntity
import app.rch.domain.MainMetric
import app.rch.domain.Medal
import app.rch.domain.MedalBoard
import app.rch.domain.Sport
import app.rch.domain.Statistics
import app.rch.domain.Statistics.localDate
import app.rch.domain.StatsPeriod
import app.rch.domain.StatsReport
import app.rch.domain.rules
import app.rch.domain.timerMs
import app.rch.ui.common.Avatar
import app.rch.ui.common.CardLabel
import app.rch.ui.common.Dates
import app.rch.ui.common.EmptyState
import app.rch.ui.common.ProgressLine
import app.rch.ui.common.RchCard
import app.rch.ui.common.RchLogo
import app.rch.ui.common.ScreenTitle
import app.rch.ui.common.appContainer
import app.rch.ui.common.durationText
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.history.MiniRoute
import app.rch.ui.medals.MedalBadge
import app.rch.ui.medals.medalColor
import app.rch.ui.medals.medalTitle
import app.rch.ui.medals.progressText
import app.rch.ui.medals.remainingText
import app.rch.ui.record.appLocale
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.color
import app.rch.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Home (design "Početna"): this week, the latest activity, the month's challenge and the next medal.
 */
@Composable
fun HomeScreen(onSettings: () -> Unit, onOpenActivity: (String) -> Unit, onMedals: () -> Unit, onImport: () -> Unit) {
    val container = appContainer()
    val profile by container.profile.profile.collectAsStateWithLifecycle()
    val all by container.activities.activities.collectAsStateWithLifecycle(initialValue = null)
    val board by container.records.board.collectAsStateWithLifecycle()
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val week by produceState<StatsReport?>(null, all) {
        val list = all ?: return@produceState
        value = withContext(Dispatchers.Default) { Statistics.report(list, StatsPeriod.WEEK, today, today, null, zone) }
    }
    HomeContent(
        name = profile?.displayName.orEmpty(),
        activities = all,
        week = week,
        board = board,
        today = today,
        onSettings = onSettings,
        onOpenActivity = onOpenActivity,
        onMedals = onMedals,
        onImport = onImport,
    )
}

@Composable
fun HomeContent(
    name: String,
    activities: List<ActivityEntity>?,
    week: StatsReport?,
    board: MedalBoard?,
    today: LocalDate,
    onSettings: () -> Unit,
    onOpenActivity: (String) -> Unit,
    onMedals: () -> Unit,
    onImport: () -> Unit,
) {
    val locale = appLocale
    val profileLabel = stringResource(R.string.home_profile)
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RchLogo(Modifier.weight(1f))
            Avatar(
                name,
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onSettings)
                    .semantics { contentDescription = profileLabel },
            )
        }

        if (activities != null && activities.isEmpty()) {
            EmptyState(
                Icons.AutoMirrored.Filled.DirectionsRun,
                stringResource(R.string.home_empty_title),
                stringResource(R.string.home_empty_text),
            ) { FilledTonalButton(onClick = onImport) { Text(stringResource(R.string.import_open)) } }
            return@Column
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ScreenTitle(stringResource(R.string.home_week_title))
            week?.let {
                Text(
                    Dates.range(it.from, it.until.minusDays(1), locale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        week?.let { WeekCard(it, today, locale) }
        activities?.firstOrNull()?.let { LatestCard(it, today, locale) { onOpenActivity(it.id) } }
        board?.featuredChallenge?.let { ChallengeCard(it, today, locale, onMedals) }
        board?.next?.let { NextMedalCard(it, locale, onMedals) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekCard(week: StatsReport, today: LocalDate, locale: Locale) {
    val totals = week.totals
    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Format.kmShort(totals.distanceM, locale), fontFamily = NumberFont, fontWeight = FontWeight.SemiBold, fontSize = 48.sp)
                Text(
                    " " + stringResource(R.string.unit_km),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            Text(
                listOf(
                    pluralStringResource(R.plurals.activities_count, totals.count, totals.count),
                    durationText(totals.timeMs),
                    stringResource(R.string.home_ascent, Format.count(Math.round(totals.ascentM).toInt(), locale)),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WeekBars(week, today, locale)
            if (week.shares.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    week.shares.forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(8.dp).background(s.sport.color, CircleShape))
                            Text(stringResource(s.sport.label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${Format.kmShort(s.distanceM, locale)} ${stringResource(R.string.unit_km)}",
                                fontFamily = NumberFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Seven bars, Monday to Sunday, stacked by sport; today's letter is bold. */
@Composable
private fun WeekBars(week: StatsReport, today: LocalDate, locale: Locale) {
    val max = week.buckets.maxOf { it.distanceM }.coerceAtLeast(1.0)
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    val description = stringResource(R.string.home_week_chart)
    val area = 76.dp
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        week.buckets.forEach { b ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.fillMaxWidth().height(area), verticalArrangement = Arrangement.Bottom) {
                    if (b.distanceM <= 0) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(empty, RoundedCornerShape(2.dp)))
                    } else {
                        // Top to bottom, the last sport drawn at the top.
                        val parts = Sport.entries.filter { (b.distanceBySport[it] ?: 0.0) > 0 }.reversed()
                        parts.forEachIndexed { i, s ->
                            val h = (area * (b.distanceBySport.getValue(s) / max).toFloat()).coerceAtLeast(4.dp)
                            val shape = when {
                                parts.size == 1 -> RoundedCornerShape(4.dp)
                                i == 0 -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                                i == parts.lastIndex -> RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)
                                else -> RoundedCornerShape(0.dp)
                            }
                            Box(Modifier.fillMaxWidth().height(h).background(s.color, shape))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    Dates.weekdayLetter(b.start, locale),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (b.start == today) FontWeight.Bold else FontWeight.Normal,
                    color = if (b.start == today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LatestCard(a: ActivityEntity, today: LocalDate, locale: Locale, onClick: () -> Unit) {
    val sport = Sport.fromKey(a.sport) ?: Sport.RUN
    val zone = ZoneId.systemDefault()
    val day = a.localDate(zone)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        .format(Instant.ofEpochMilli(a.startTime).atZone(zone))
    val whenText = when (day) {
        today -> stringResource(R.string.home_today, time)
        today.minusDays(1) -> stringResource(R.string.home_yesterday, time)
        else -> Dates.dayMedium(day, locale)
    }
    RchCard(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CardLabel(stringResource(R.string.home_last_activity))
                Text(
                    a.title.ifBlank { stringResource(sport.label) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(whenText, a.place?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Big(Format.km(a.distanceM, locale), stringResource(R.string.unit_km))
                    if (sport.rules.metric == MainMetric.SPEED) {
                        Big(Format.speed(a.avgSpeed, locale), stringResource(R.string.unit_kmh))
                    } else {
                        Big(Format.pace(a.avgSpeed), stringResource(R.string.unit_per_km))
                    }
                    Big(Format.duration(a.timerMs()), null)
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(84.dp),
            ) {
                if (a.route.isNotEmpty()) {
                    MiniRoute(a.route, sport.color, Modifier.fillMaxSize())
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(sport.icon, contentDescription = null, tint = sport.color)
                    }
                }
            }
        }
    }
}

@Composable
private fun Big(value: String, unit: String?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, fontFamily = NumberFont, fontWeight = FontWeight.Medium, fontSize = 20.sp)
        if (unit != null) {
            Text(
                " $unit",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun ChallengeCard(medal: Medal, today: LocalDate, locale: Locale, onClick: () -> Unit) {
    val daysLeft = today.lengthOfMonth() - today.dayOfMonth
    val sub = if (medal.isEarned) {
        stringResource(R.string.home_challenge_done)
    } else {
        progressText(medal, locale) + " · " + pluralStringResource(R.plurals.home_days_left, daysLeft, daysLeft)
    }
    GoalCard(stringResource(R.string.home_challenge), medal, sub, locale, onClick)
}

@Composable
private fun NextMedalCard(medal: Medal, locale: Locale, onClick: () -> Unit) {
    val sub = progressText(medal, locale) + " · " + stringResource(R.string.home_to_go, remainingText(medal, locale))
    GoalCard(stringResource(R.string.home_next_medal), medal, sub, locale, onClick)
}

@Composable
private fun GoalCard(label: String, medal: Medal, sub: String, locale: Locale, onClick: () -> Unit) {
    RchCard(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            MedalBadge(medal, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardLabel(label)
                Text(medalTitle(medal.type, locale), style = MaterialTheme.typography.titleMedium)
                ProgressLine(medal.progress.toFloat(), medalColor(medal.type))
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
