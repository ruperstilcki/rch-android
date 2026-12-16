package app.rch.ui.record

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.R
import app.rch.domain.MainMetric
import app.rch.domain.Sport
import app.rch.domain.RecordingStats
import app.rch.domain.Split
import app.rch.domain.rules
import app.rch.tracking.RecordingState
import app.rch.ui.common.RchCard
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.color
import app.rch.util.Format
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** After finishing (SPEC §5.1): the numbers, the route and the splits; name it and save, or discard. */
@Composable
fun SummaryScreen(
    state: RecordingState.Finished,
    onSave: (title: String, note: String) -> Unit,
    onDiscard: () -> Unit,
) {
    val sport = state.sport
    val stats = state.stats
    val locale = appLocale
    val accent = sport.color
    val defaultTitle = autoTitle(sport, state.startTime)
    var title by rememberSaveable { mutableStateOf(defaultTitle) }
    var note by rememberSaveable { mutableStateOf("") }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val short = stats.distanceM < SHORT_DISTANCE_M || stats.activeMs < SHORT_TIME_MS

    BackHandler { confirmDiscard = true }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(sport.icon, contentDescription = null, tint = accent)
                Column {
                    Text(stringResource(sport.label), style = MaterialTheme.typography.titleMedium)
                    Text(
                        startText(state.startTime, locale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (short) ShortCard(onDiscard = { confirmDiscard = true })

            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(TITLE_MAX) },
                label = { Text(stringResource(R.string.summary_title_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(NOTE_MAX) },
                label = { Text(stringResource(R.string.summary_note_hint)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.route.any { it.isNotEmpty() }) {
                RouteMap(
                    route = state.route,
                    position = null,
                    color = accent,
                    follow = false,
                    modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(18.dp)),
                )
            }

            StatsCard(sport, stats, state.calories, locale)

            if (stats.splits.isNotEmpty()) SplitsCard(sport, stats.splits, accent, locale)
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = { confirmDiscard = true }, modifier = Modifier.weight(1f).height(52.dp)) {
                Text(stringResource(R.string.summary_discard))
            }
            Button(
                onClick = { onSave(title.ifBlank { defaultTitle }, note) },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.background),
                modifier = Modifier.weight(2f).height(52.dp),
            ) { Text(stringResource(R.string.action_save), fontWeight = FontWeight.SemiBold) }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.discard_title)) },
            text = { Text(stringResource(R.string.discard_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onDiscard()
                }) { Text(stringResource(R.string.summary_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun ShortCard(onDiscard: () -> Unit) {
    RchCard {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.summary_short), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.summary_discard)) }
        }
    }
}

private data class Item(val value: String, @param:StringRes val label: Int, val unit: String? = null)

/** The activity's numbers, three to a row; also on the detail screen. */
@Composable
fun StatsCard(sport: Sport, stats: RecordingStats, calories: Double?, locale: Locale) {
    val km = stringResource(R.string.unit_km)
    val m = stringResource(R.string.unit_m_symbol)
    val kmh = stringResource(R.string.unit_kmh)
    val items = buildList {
        add(Item(Format.km(stats.distanceM, locale), R.string.metric_distance, km))
        add(Item(Format.duration(stats.timerMs(sport)), if (sport.rules.autoPause) R.string.metric_moving_time else R.string.metric_time))
        if (sport.rules.metric == MainMetric.SPEED) {
            add(Item(Format.speed(stats.avgSpeed, locale), R.string.metric_avg_speed, kmh))
        } else {
            add(Item(Format.pace(stats.avgSpeed), R.string.metric_avg_pace, stringResource(R.string.unit_per_km)))
        }
        add(Item(Format.duration(stats.elapsedMs), R.string.metric_elapsed))
        add(Item(Format.meters(stats.ascentM), R.string.metric_ascent, m))
        add(Item(Format.meters(stats.descentM), R.string.metric_descent, m))
        if (sport == Sport.RIDE) add(Item(Format.speed(stats.maxSpeed, locale), R.string.metric_max_speed, kmh))
        stats.maxAltM?.let { add(Item(Format.meters(it), R.string.metric_highest, m)) }
        stats.steps?.let { add(Item(Format.count(it, locale), R.string.metric_steps)) }
        if (sport.rules.showCadence) {
            stats.avgCadence?.let { add(Item(Format.count(it.toInt(), locale), R.string.metric_avg_cadence, stringResource(R.string.unit_spm))) }
        }
        calories?.let { add(Item(Format.count(it.toInt(), locale), R.string.metric_calories, stringResource(R.string.unit_kcal))) }
    }
    RchCard {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { Metric(it.value, it.label, Modifier.weight(1f), unit = it.unit, size = 24.sp) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Time per kilometer (or 5 km on the bike), with a bar for each; also on the detail screen. */
@Composable
fun SplitsCard(sport: Sport, splits: List<Split>, accent: Color, locale: Locale) {
    val speedMetric = sport.rules.metric == MainMetric.SPEED
    val fastest = splits.maxOf { speedOf(it) }.takeIf { it > 0 } ?: 1.0
    RchCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.summary_splits), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth()) {
                Header(stringResource(R.string.unit_km), Modifier.width(52.dp))
                Header(stringResource(if (speedMetric) R.string.metric_speed else R.string.metric_pace), Modifier.weight(1f))
                Header(stringResource(R.string.metric_ascent), Modifier.width(64.dp))
            }
            var covered = 0.0
            splits.forEach { split ->
                covered += split.distanceM
                val speed = speedOf(split)
                Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (split.distanceM >= sport.rules.splitMeters - 1) Format.count(Math.round(covered / 1000).toInt(), locale) else Format.kmShort(covered, locale),
                        fontFamily = NumberFont,
                        modifier = Modifier.width(52.dp),
                    )
                    Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp, horizontal = 4.dp)) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((speed / fastest).toFloat().coerceIn(0.08f, 1f))
                                .clip(RoundedCornerShape(6.dp))
                                .background(accent.copy(alpha = 0.28f)),
                        )
                        Text(
                            if (speedMetric) "${Format.speed(speed, locale)} ${stringResource(R.string.unit_kmh)}" else Format.pace(speed),
                            fontFamily = NumberFont,
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp),
                        )
                    }
                    Text(Format.meters(split.ascentM), fontFamily = NumberFont, modifier = Modifier.width(64.dp))
                }
            }
        }
    }
}

@Composable
private fun Header(text: String, modifier: Modifier) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

private fun speedOf(split: Split) = if (split.movingMs > 0) split.distanceM / (split.movingMs / 1000.0) else 0.0

/** "Morning run", "Večernja vožnja"…: by the start hour, with Serbian gender agreement in the strings. */
@Composable
fun autoTitle(sport: Sport, startTime: Long): String = autoTitle(LocalResources.current, sport, startTime)

/** [autoTitle] outside a screen, as for imports. */
fun autoTitle(resources: android.content.res.Resources, sport: Sport, startTime: Long): String {
    val titles = resources.getStringArray(
        when (sport) {
            Sport.RUN -> R.array.auto_title_run
            Sport.RIDE -> R.array.auto_title_ride
            Sport.HIKE -> R.array.auto_title_hike
        },
    )
    val hour = Instant.ofEpochMilli(startTime).atZone(ZoneId.systemDefault()).hour
    val part = when (hour) {
        in 5..11 -> 0
        in 12..16 -> 1
        in 17..20 -> 2
        else -> 3
    }
    return titles[part]
}

fun startText(startTime: Long, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(startTime).atZone(ZoneId.systemDefault()))

private const val SHORT_DISTANCE_M = 100.0
private const val SHORT_TIME_MS = 60_000L
private const val TITLE_MAX = 80
private const val NOTE_MAX = 1_000
