package app.rch.ui.medals

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.R
import app.rch.domain.ChallengeGoal
import app.rch.domain.Medal
import app.rch.domain.MedalType
import app.rch.domain.RecordKind
import app.rch.domain.Sport
import app.rch.ui.common.Dates
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.color
import app.rch.util.Format
import java.util.Locale

/** The medal's name: "5 km", "First ride", "500 km of running", "7 days in a row"… */
@Composable
fun medalTitle(type: MedalType, locale: Locale): String = when (type) {
    is MedalType.Record -> recordName(type.sport, type.kind, locale)
    is MedalType.FirstActivity -> stringResource(
        when (type.sport) {
            Sport.RUN -> R.string.medal_first_run
            Sport.RIDE -> R.string.medal_first_ride
            Sport.HIKE -> R.string.medal_first_hike
        },
    )
    is MedalType.FirstDistance -> when (type.sport) {
        Sport.RUN -> stringResource(
            when (type.meters) {
                5_000 -> R.string.medal_first_5k
                10_000 -> R.string.medal_first_10k
                21_097 -> R.string.medal_first_half
                else -> R.string.medal_first_marathon
            },
        )
        else -> stringResource(R.string.medal_first_ride_km, type.meters / 1000)
    }
    is MedalType.FirstAscent -> stringResource(R.string.medal_first_ascent, Format.count(type.meters, locale))
    is MedalType.DayStreak -> pluralStringResource(R.plurals.medal_streak_days, type.days, type.days)
    is MedalType.WeekStreak -> pluralStringResource(R.plurals.medal_streak_weeks, type.weeks, type.weeks)
    is MedalType.TotalDistance -> stringResource(
        when (type.sport) {
            Sport.RUN -> R.string.medal_total_run
            Sport.RIDE -> R.string.medal_total_ride
            Sport.HIKE -> R.string.medal_total_hike
        },
        Format.count(type.km, locale),
    )
    is MedalType.TotalAscent -> if (type.meters == 8_849) {
        stringResource(R.string.medal_everest)
    } else {
        stringResource(R.string.medal_total_ascent, Format.count(type.meters, locale))
    }
    is MedalType.Challenge -> stringResource(
        when (type.goal) {
            ChallengeGoal.RUN_50_KM -> R.string.medal_challenge_run50
            ChallengeGoal.RIDE_200_KM -> R.string.medal_challenge_ride200
            ChallengeGoal.HIKES_3 -> R.string.medal_challenge_hike3
            ChallengeGoal.ACTIVE_12_DAYS -> R.string.medal_challenge_days12
        },
    )
}

@Composable
fun recordName(sport: Sport, kind: RecordKind, locale: Locale): String = when (kind) {
    is RecordKind.Fastest -> when (kind.meters) {
        21_097 -> stringResource(R.string.record_half)
        42_195 -> stringResource(R.string.record_marathon)
        else -> stringResource(R.string.record_km, Format.count(kind.meters / 1000, locale))
    }
    RecordKind.Longest -> stringResource(
        when (sport) {
            Sport.RUN -> R.string.record_longest_run
            Sport.RIDE -> R.string.record_longest_ride
            Sport.HIKE -> R.string.record_longest_hike
        },
    )
    RecordKind.MostAscent -> stringResource(R.string.record_most_ascent)
    RecordKind.Highest -> stringResource(R.string.record_highest)
}

/** A record's value: a time for the fastest stretches, kilometers or meters for the others. */
@Composable
fun recordValue(kind: RecordKind, value: Double, locale: Locale): String = when (kind) {
    is RecordKind.Fastest -> Format.duration(value.toLong())
    RecordKind.Longest -> "${Format.kmShort(value, locale)} ${stringResource(R.string.unit_km)}"
    RecordKind.MostAscent, RecordKind.Highest -> "${Format.count(Math.round(value).toInt(), locale)} ${stringResource(R.string.unit_m_symbol)}"
}

/** Longest progress text that fits under a medal in the grid. */
private const val COMPACT_MAX = 14

/** The line under a medal: its record, the date it was earned, the progress, or "locked". */
@Composable
fun medalSub(medal: Medal, locale: Locale): String {
    val type = medal.type
    val record = medal.record?.best
    return when {
        type is MedalType.Record && record != null -> recordValue(type.kind, record.value, locale)
        type is MedalType.Record -> stringResource(R.string.medals_not_yet)
        medal.earned != null -> Dates.dayMedium(medal.earned.date, locale)
        medal.current > 0 -> progressText(medal, locale, compact = true).let { text ->
            // Too long for the grid ("50.093 / 100.000"): the share done instead.
            if (text.length > COMPACT_MAX) "${(medal.progress * 100).toInt()} %" else text
        }
        else -> stringResource(R.string.medals_locked)
    }
}

/**
 * "463,2 / 500 km", "10 / 14", "2 / 3". [compact] is for the medal grid, where the title already
 * names the unit: whole numbers and no unit, "2.006 / 2.500".
 */
@Composable
fun progressText(medal: Medal, locale: Locale, compact: Boolean = false): String {
    val kmUnit = stringResource(R.string.unit_km)
    fun whole(value: Double) = Format.count(kotlin.math.floor(value + 1e-9).toInt(), locale)
    fun km(current: Double, target: Double) =
        if (compact) "${whole(current / 1000)} / ${whole(target / 1000)}"
        else "${Format.kmShort(current, locale)} / ${whole(target / 1000)} $kmUnit"
    return when (val type = medal.type) {
        is MedalType.FirstDistance, is MedalType.TotalDistance -> km(medal.current, medal.target)
        is MedalType.FirstAscent, is MedalType.TotalAscent ->
            "${whole(medal.current)} / ${whole(medal.target)}" + if (compact) "" else " ${stringResource(R.string.unit_m_symbol)}"
        is MedalType.Challenge -> when (type.goal) {
            ChallengeGoal.RUN_50_KM, ChallengeGoal.RIDE_200_KM -> km(medal.current, medal.target)
            else -> "${medal.current.toInt()} / ${medal.target.toInt()}"
        }
        else -> "${medal.current.toInt()} / ${medal.target.toInt()}"
    }
}

/** What is left: "37 km", "4 days", "1 activity". */
@Composable
fun remainingText(medal: Medal, locale: Locale): String {
    val left = (medal.target - medal.current).coerceAtLeast(0.0)
    return when (val type = medal.type) {
        is MedalType.FirstDistance, is MedalType.TotalDistance -> "${Format.kmShort(left, locale)} ${stringResource(R.string.unit_km)}"
        is MedalType.FirstAscent, is MedalType.TotalAscent -> "${Format.count(Math.round(left).toInt(), locale)} ${stringResource(R.string.unit_m_symbol)}"
        is MedalType.DayStreak -> pluralStringResource(R.plurals.medal_days_unit, left.toInt(), left.toInt())
        is MedalType.WeekStreak -> pluralStringResource(R.plurals.medal_weeks_unit, left.toInt(), left.toInt())
        is MedalType.Challenge -> when (type.goal) {
            ChallengeGoal.RUN_50_KM, ChallengeGoal.RIDE_200_KM -> "${Format.kmShort(left, locale)} ${stringResource(R.string.unit_km)}"
            ChallengeGoal.HIKES_3 -> pluralStringResource(R.plurals.medal_count_unit, left.toInt(), left.toInt())
            ChallengeGoal.ACTIVE_12_DAYS -> pluralStringResource(R.plurals.medal_days_unit, left.toInt(), left.toInt())
        }
        else -> ""
    }
}

/** The short text inside a medal, or null for an icon ([medalIcon]). */
fun medalBadge(type: MedalType): String? = when (type) {
    is MedalType.Record -> (type.kind as? RecordKind.Fastest)?.let { distanceBadge(it.meters) }
    is MedalType.FirstActivity -> "1."
    is MedalType.FirstDistance -> if (type.sport == Sport.RUN) distanceBadge(type.meters) else (type.meters / 1000).toString()
    is MedalType.FirstAscent -> type.meters.toString()
    is MedalType.DayStreak -> type.days.toString()
    is MedalType.WeekStreak -> type.weeks.toString()
    is MedalType.TotalDistance -> shortNumber(type.km)
    is MedalType.TotalAscent -> shortNumber(type.meters)
    is MedalType.Challenge -> when (type.goal) {
        ChallengeGoal.RUN_50_KM -> "50"
        ChallengeGoal.RIDE_200_KM -> "200"
        ChallengeGoal.HIKES_3 -> "3×"
        ChallengeGoal.ACTIVE_12_DAYS -> "12"
    }
}

fun medalIcon(type: MedalType): ImageVector? = when ((type as? MedalType.Record)?.kind) {
    RecordKind.Longest -> Icons.Outlined.Straighten
    RecordKind.MostAscent -> Icons.Outlined.Landscape
    RecordKind.Highest -> Icons.Outlined.Flag
    else -> null
}

private fun distanceBadge(meters: Int): String = when (meters) {
    21_097 -> "21K"
    42_195 -> "42K"
    else -> "${meters / 1000}K"
}

private fun shortNumber(n: Int): String = if (n >= 10_000) "${n / 1000}K" else n.toString()

/** The sport's color, or the text color for medals of every sport. */
@Composable
fun medalColor(type: MedalType): Color = type.sport?.color ?: MaterialTheme.colorScheme.onSurface

/**
 * A medal (as in the design): earned ones are filled with a tint of their color and ringed in it;
 * ones on the way show their progress as an arc; locked ones are dashed and grey.
 */
@Composable
fun MedalBadge(medal: Medal, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val color = medalColor(medal.type)
    val earned = medal.isEarned
    val inProgress = !earned && medal.progress > 0
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val outline = MaterialTheme.colorScheme.outline
    val locked = MaterialTheme.colorScheme.onSurfaceVariant
    val textColor = when {
        earned -> color
        inProgress -> MaterialTheme.colorScheme.onSurface
        else -> locked
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 3.dp.toPx()
            val r = this.size.minDimension / 2 - stroke
            drawCircle(if (earned) color.copy(alpha = 0.16f).compositeOver(surface) else surface, radius = r)
            when {
                earned -> drawCircle(color, radius = r, style = Stroke(stroke))
                inProgress -> {
                    drawCircle(outline, radius = r, style = Stroke(stroke))
                    drawArc(
                        color,
                        startAngle = -90f,
                        sweepAngle = (medal.progress * 360).toFloat(),
                        useCenter = false,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = Size(r * 2, r * 2),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                else -> drawCircle(
                    outline,
                    radius = r,
                    style = Stroke(stroke * 0.7f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))),
                )
            }
        }
        val badge = medalBadge(medal.type)
        if (badge != null) {
            Text(
                badge,
                fontFamily = NumberFont,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * if (badge.length >= 4) 0.24f else 0.3f).sp,
                color = textColor,
                maxLines = 1,
            )
        } else {
            medalIcon(medal.type)?.let { Icon(it, contentDescription = null, tint = textColor, modifier = Modifier.size(size * 0.4f)) }
        }
    }
}
