package app.rch.ui.share

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.rch.R
import app.rch.data.local.ActivityEntity
import app.rch.domain.LatLon
import app.rch.domain.Medal
import app.rch.domain.MedalType
import app.rch.domain.RecordKind
import app.rch.domain.RoutePrivacy
import app.rch.domain.Sport
import app.rch.domain.StatsPeriod
import app.rch.domain.StatsReport
import app.rch.domain.Statistics.localDate
import app.rch.domain.timerMs
import app.rch.share.ShareCard
import app.rch.share.ShareRenderer
import app.rch.share.ShareStat
import app.rch.share.ShareVisual
import app.rch.ui.common.Dates
import app.rch.ui.common.durationText
import app.rch.ui.common.label
import app.rch.ui.medals.medalBadge
import app.rch.ui.medals.medalIcon
import app.rch.ui.medals.medalTitle
import app.rch.ui.medals.recordName
import app.rch.ui.medals.recordValue
import app.rch.ui.record.autoTitle
import app.rch.ui.stats.periodTitle
import app.rch.util.Format
import java.time.ZoneId
import java.util.Locale

/** Sport colors on the image, which is always dark. */
internal val Sport.shareColor: Int
    get() = when (this) {
        Sport.RUN -> ShareRenderer.RUN
        Sport.RIDE -> ShareRenderer.RIDE
        Sport.HIKE -> ShareRenderer.HIKE
    }

/** An activity: title, date, distance, and pace or speed, time and climb; [route] already cut by the privacy zone. */
@Composable
internal fun activityCard(row: ActivityEntity, route: RoutePrivacy.Visible, locale: Locale): ShareCard {
    val sport = Sport.fromKey(row.sport) ?: Sport.RUN
    val m = stringResource(R.string.unit_m_symbol)
    val time = ShareStat(Format.duration(row.timerMs()), stringResource(R.string.share_time))
    val ascent = ShareStat("${Format.count(Math.round(row.ascentM).toInt(), locale)} $m", stringResource(R.string.share_ascent))
    val stats = when (sport) {
        Sport.RUN -> listOf(ShareStat(Format.pace(row.avgSpeed), stringResource(R.string.share_pace)), time, ascent)
        Sport.RIDE -> listOf(ShareStat(Format.speed(row.avgSpeed, locale), stringResource(R.string.share_speed)), time, ascent)
        Sport.HIKE -> listOfNotNull(
            time,
            ascent,
            row.maxAltM?.let { ShareStat("${Format.count(Math.round(it).toInt(), locale)} $m", stringResource(R.string.share_highest)) },
        )
    }
    return ShareCard(
        date = Dates.dayMedium(row.localDate(ZoneId.systemDefault()), locale),
        eyebrow = row.title.ifBlank { autoTitle(sport, row.startTime) },
        big = Format.km(row.distanceM, locale),
        unit = stringResource(R.string.unit_km),
        stats = stats,
        accent = sport.shareColor,
        visual = ShareVisual.Route(route.route, route.trimmed),
    )
}

/** A week, month, year or all time: distance, count, time, climb and the bars by sport. */
@Composable
internal fun statsCard(report: StatsReport, locale: Locale): ShareCard {
    val totals = report.totals
    val sports = report.sport?.let { listOf(it) } ?: Sport.entries
    val title = periodTitle(report, locale) + (report.sport?.let { " · " + stringResource(it.label) } ?: "")
    val labels = report.buckets.mapIndexed { i, b ->
        when (report.period) {
            StatsPeriod.WEEK -> Dates.weekdayLetter(b.start, locale)
            StatsPeriod.MONTH -> b.start.dayOfMonth.takeIf { it % 7 == 1 }?.toString().orEmpty()
            StatsPeriod.YEAR -> Dates.monthLetter(b.start, locale)
            StatsPeriod.ALL -> if (report.buckets.size <= 8 || i % 2 == report.buckets.lastIndex % 2) {
                "’" + (b.start.year % 100).toString().padStart(2, '0')
            } else {
                ""
            }
        }
    }
    return ShareCard(
        date = "",
        eyebrow = title,
        big = Format.kmShort(totals.distanceM, locale),
        unit = stringResource(R.string.unit_km),
        stats = listOf(
            ShareStat(Format.count(totals.count, locale), pluralStringResource(R.plurals.share_activities, totals.count)),
            ShareStat(durationText(totals.timeMs), stringResource(R.string.share_time)),
            ShareStat("${Format.count(Math.round(totals.ascentM).toInt(), locale)} ${stringResource(R.string.unit_m_symbol)}", stringResource(R.string.share_ascent)),
        ),
        accent = report.sport?.shareColor ?: ShareRenderer.NEUTRAL,
        visual = ShareVisual.Bars(
            buckets = report.buckets.map { b -> DoubleArray(sports.size) { s -> b.distanceBySport[sports[s]] ?: 0.0 } },
            colors = IntArray(sports.size) { sports[it].shareColor },
            labels = labels,
        ),
    )
}

/** An earned medal: a record shows its value, any other medal its name. */
@Composable
internal fun medalCard(medal: Medal, locale: Locale): ShareCard {
    val type = medal.type
    val color = type.sport?.shareColor ?: ShareRenderer.NEUTRAL
    val record = type as? MedalType.Record
    val best = medal.record?.best
    val date = (best?.date ?: medal.earned?.date)?.let { Dates.dayMedium(it, locale) }.orEmpty()
    val badge = ShareVisual.Badge(medalBadge(type), medalIcon(type)?.let(::iconPath), color)
    return if (record != null && best != null) {
        ShareCard(
            date = date,
            eyebrow = stringResource(R.string.share_record) + " · " + stringResource(record.sport.label),
            big = recordValue(record.kind, best.value, locale),
            unit = "",
            stats = emptyList(),
            accent = color,
            visual = badge,
            subtitle = recordName(record.sport, record.kind, locale) + recordPace(record.kind, best.value),
        )
    } else {
        ShareCard(
            date = date,
            eyebrow = stringResource(R.string.share_medal),
            big = medalTitle(type, locale),
            unit = "",
            stats = emptyList(),
            accent = color,
            visual = badge,
        )
    }
}

/** " · 4:59 /km" after a running distance record. */
@Composable
private fun recordPace(kind: RecordKind, value: Double): String {
    if (kind !is RecordKind.Fastest || kind.meters > 50_000 || value <= 0) return ""
    val speed = kind.meters / (value / 1000)
    return " · " + Format.pace(speed) + " " + stringResource(R.string.unit_per_km)
}

/** A Material icon as a path in its 24 × 24 box, for drawing it without Compose. */
private fun iconPath(icon: ImageVector): android.graphics.Path {
    val out = android.graphics.Path()
    fun add(group: VectorGroup) {
        group.forEach { node ->
            when (node) {
                is VectorPath -> out.addPath(node.pathData.toPath().asAndroidPath())
                is VectorGroup -> add(node)
            }
        }
    }
    add(icon.root)
    return out
}

/** The route of an activity with the privacy zone applied (SPEC §9). */
internal fun visibleRoute(route: List<List<LatLon>>, privacyM: Int) = RoutePrivacy.hideEnds(route, privacyM)
