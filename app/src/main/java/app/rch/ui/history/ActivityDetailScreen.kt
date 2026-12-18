package app.rch.ui.history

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.data.attempt
import app.rch.data.local.ActivityEntity
import app.rch.domain.ActivityCharts
import app.rch.domain.ChartAxes
import app.rch.domain.LatLon
import app.rch.domain.MainMetric
import app.rch.domain.Polyline
import app.rch.domain.Series
import app.rch.domain.Sport
import app.rch.domain.TrackPoint
import app.rch.domain.rules
import app.rch.tracking.toStats
import app.rch.ui.common.RchCard
import app.rch.ui.common.appContainer
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.record.RouteMap
import app.rch.ui.record.SplitsCard
import app.rch.ui.record.StatsCard
import app.rch.ui.record.appLocale
import app.rch.ui.record.startText
import app.rch.ui.theme.color
import app.rch.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/** What the track gives the screen: the route to draw and the charts. */
private class TrackView(
    val route: List<List<LatLon>>,
    /** Meters from the start at each point of [points]. */
    val distances: DoubleArray,
    val points: List<TrackPoint>,
    val elevation: Series?,
    val speed: Series?,
)

private sealed interface TrackState {
    data object Loading : TrackState
    data class Ready(val view: TrackView) : TrackState
    data object Offline : TrackState
}

/** One activity (SPEC §6): map, numbers, charts and splits; edit or delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityDetailScreen(id: String, onBack: () -> Unit, onShare: (String) -> Unit) {
    val container = appContainer()
    val repo = container.activities
    // null while loading; Found(null) when there is no such activity (any more).
    val found by remember(id) { repo.observe(id).map { Found(it?.takeIf { a -> a.deletedAt == null }) } }
        .collectAsStateWithLifecycle(initialValue = null)
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val row = found?.row

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (row != null) {
                        IconButton(onClick = { onShare(row.id) }) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.detail_share))
                        }
                        IconButton(onClick = { editing = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.detail_edit))
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                found == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                row == null -> Text(
                    stringResource(R.string.detail_not_found),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
                else -> Detail(row)
            }
        }
    }

    if (editing && row != null) {
        EditDialog(
            row = row,
            onSave = { title, note, sport ->
                editing = false
                container.applicationScope.launch { attempt { repo.edit(row.id, title, note, sport) } }
            },
            onDismiss = { editing = false },
        )
    }
    if (confirmDelete && row != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.detail_delete_title)) },
            text = { Text(stringResource(R.string.detail_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    container.applicationScope.launch { attempt { repo.delete(row.id) } }
                    onBack()
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private class Found(val row: ActivityEntity?)

@Composable
private fun Detail(row: ActivityEntity) {
    val repo = appContainer().activities
    val locale = appLocale
    val sport = Sport.fromKey(row.sport) ?: Sport.RUN
    val accent = sport.color
    var retry by remember { mutableIntStateOf(0) }
    var track by remember(row.id) { mutableStateOf<TrackState>(TrackState.Loading) }
    LaunchedEffect(row.id, row.distanceM, retry) {
        if (track !is TrackState.Ready) track = TrackState.Loading
        track = attempt { repo.track(row.id) }.fold(
            onSuccess = { points -> TrackState.Ready(withContext(Dispatchers.Default) { trackView(points, row.distanceM) }) },
            onFailure = { TrackState.Offline },
        )
    }
    var selectedKm by remember(row.id) { mutableStateOf<Double?>(null) }
    val view = (track as? TrackState.Ready)?.view
    val route = remember(view, row.route) {
        view?.route?.takeIf { r -> r.any { it.size >= 2 } } ?: listOf(Polyline.decode(row.route))
    }
    // A route, or at least a track on the phone (recorded before routes were kept).
    val hasRoute = route.any { it.size >= 2 }
    val marker = remember(view, selectedKm) { view?.let { v -> selectedKm?.let { positionAt(v, it * 1000) } } }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(sport.icon, contentDescription = stringResource(sport.label), tint = accent, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(row.title.ifBlank { stringResource(sport.label) }, style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(startText(row.startTime, locale), row.place?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (row.note.isNotBlank()) Text(row.note, style = MaterialTheme.typography.bodyMedium)

        if (hasRoute) {
            RouteMap(
                route = route,
                position = marker,
                color = accent,
                follow = false,
                modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(18.dp)),
            )
        }

        StatsCard(sport, row.toStats(), row.calories, locale)

        if (row.route.isNotEmpty() || view?.points?.isNotEmpty() == true) {
            when (val t = track) {
                TrackState.Loading -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                TrackState.Offline -> RchCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.detail_track_offline),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.detail_track_retry)) }
                    }
                }
                is TrackState.Ready -> Charts(t.view, sport, row.distanceM, row.avgSpeed, locale, selectedKm) { selectedKm = it }
            }
        }

        if (row.splits.isNotEmpty()) SplitsCard(sport, row.splits, accent, locale)
    }
}

@Composable
private fun Charts(
    view: TrackView,
    sport: Sport,
    distanceM: Double,
    avgSpeed: Double?,
    locale: Locale,
    selectedKm: Double?,
    onSelect: (Double?) -> Unit,
) {
    val totalKm = maxOf(distanceM / 1000, view.speed?.x?.lastOrNull() ?: 0.0, view.elevation?.x?.lastOrNull() ?: 0.0)
    val atKmFormat = stringResource(R.string.chart_at_km)
    val kmFormat = remember(locale, totalKm) {
        NumberFormat.getNumberInstance(locale).apply {
            val digits = if (totalKm < 10) 2 else 1
            minimumFractionDigits = digits
            maximumFractionDigits = digits
        }
    }
    val at: (Double) -> String = { km -> String.format(locale, atKmFormat, kmFormat.format(km)) }
    val m = stringResource(R.string.unit_m_symbol)
    val integer = remember(locale) { NumberFormat.getIntegerInstance(locale) }

    view.elevation?.let { series ->
        val axis = remember(series) { ChartAxes.elevation(series.y) }
        val low = Format.meters(series.y.min())
        val high = Format.meters(series.y.max())
        ChartCard(
            title = stringResource(R.string.chart_elevation),
            summary = stringResource(R.string.chart_range, low, high) + " " + m,
            series = series,
            axis = axis,
            totalKm = totalKm,
            color = sport.color,
            area = true,
            tickLabel = { integer.format(it) },
            readout = { "${Format.meters(it)} $m" },
            atKm = at,
            selectedKm = selectedKm,
            onSelect = onSelect,
            description = stringResource(R.string.chart_elevation_description, low, high),
            locale = locale,
        )
    }

    view.speed?.let { speed ->
        if (sport.rules.metric == MainMetric.SPEED) {
            val kmh = remember(speed) { Series(speed.x, DoubleArray(speed.size) { speed.y[it] * 3.6 }) }
            val axis = remember(kmh) { ChartAxes.speed(kmh.y) }
            val unit = stringResource(R.string.unit_kmh)
            ChartCard(
                title = stringResource(R.string.metric_speed),
                summary = stringResource(R.string.chart_avg, "${Format.speed(avgSpeed, locale)} $unit"),
                series = kmh,
                axis = axis,
                totalKm = totalKm,
                color = sport.color,
                area = false,
                tickLabel = { integer.format(it) },
                    readout = { "${Format.speed(it / 3.6, locale)} $unit" },
                atKm = at,
                selectedKm = selectedKm,
                onSelect = onSelect,
                description = stringResource(R.string.chart_speed_description),
            locale = locale,
            )
        } else {
            val pace = remember(speed) { ChartAxes.paceOf(speed) }
            val axis = remember(pace) { ChartAxes.pace(pace.y) }
            val unit = stringResource(R.string.unit_per_km)
            ChartCard(
                title = stringResource(R.string.metric_pace),
                summary = stringResource(R.string.chart_avg, "${Format.pace(avgSpeed)} $unit"),
                series = pace,
                axis = axis,
                totalKm = totalKm,
                color = sport.color,
                area = false,
                tickLabel = { Format.pace(1000 / it) },
                    readout = { "${Format.pace(1000 / it)} $unit" },
                atKm = at,
                selectedKm = selectedKm,
                onSelect = onSelect,
                description = stringResource(R.string.chart_pace_description),
            locale = locale,
            )
        }
    }
}

private fun trackView(points: List<TrackPoint>, distanceM: Double): TrackView {
    val route = points.groupBy { it.segment }.values.map { segment -> segment.map { LatLon(it.sample.lat, it.sample.lon) } }
    return TrackView(
        route = route,
        distances = ActivityCharts.distances(points, distanceM),
        points = points,
        elevation = ActivityCharts.elevation(points, distanceM),
        speed = ActivityCharts.speed(points, distanceM),
    )
}

/** Where on the route the reader is pointing in the charts. */
private fun positionAt(view: TrackView, meters: Double): LatLon? {
    val d = view.distances
    if (d.isEmpty()) return null
    var lo = 0
    var hi = d.size - 1
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (d[mid] < meters) lo = mid + 1 else hi = mid
    }
    val p = view.points[lo].sample
    return LatLon(p.lat, p.lon)
}

/** Name, note and sport (SPEC §6). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditDialog(row: ActivityEntity, onSave: (String, String, Sport) -> Unit, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(row.title) }
    var note by rememberSaveable { mutableStateOf(row.note) }
    var sport by rememberSaveable { mutableStateOf(Sport.fromKey(row.sport) ?: Sport.RUN) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.detail_sport), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sport.entries.forEach { s ->
                        FilterChip(
                            selected = sport == s,
                            onClick = { sport = s },
                            label = { Text(stringResource(s.label)) },
                            leadingIcon = { Icon(s.icon, contentDescription = null, Modifier.size(18.dp), tint = s.color) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, note, sport) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val TITLE_MAX = 80
private const val NOTE_MAX = 1_000
