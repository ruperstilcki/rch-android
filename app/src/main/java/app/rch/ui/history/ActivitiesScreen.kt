package app.rch.ui.history

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.data.local.ActivityEntity
import app.rch.domain.ActivityFilter
import app.rch.domain.DistanceRange
import app.rch.domain.MainMetric
import app.rch.domain.MonthGroup
import app.rch.domain.Period
import app.rch.domain.Sport
import app.rch.domain.groupByMonth
import app.rch.domain.rules
import app.rch.domain.timerMs
import app.rch.ui.common.ScreenTitle
import app.rch.ui.common.appContainer
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.record.appLocale
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.color
import app.rch.util.Format
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Your activities (SPEC §6): by month with the month's totals, a small route for each, search and
 * filters. Pull down to fetch changes from other phones.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ActivitiesScreen(onOpen: (String) -> Unit, onImport: () -> Unit) {
    val repo = appContainer().activities
    val all by repo.activities.collectAsStateWithLifecycle(initialValue = null)
    val syncing by repo.syncing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var sport by rememberSaveable { mutableStateOf<Sport?>(null) }
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    var distance by rememberSaveable { mutableStateOf(DistanceRange.ANY) }
    val filter = ActivityFilter(query, sport, period, distance)
    val zone = remember { ZoneId.systemDefault() }
    val groups = remember(all, filter) {
        all?.let { groupByMonth(filter.apply(it, LocalDate.now(zone), zone), zone) }
    }
    val locale = appLocale

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp, top = 16.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle(stringResource(R.string.tab_activities), Modifier.weight(1f))
            IconButton(onClick = onImport) {
                Icon(Icons.Outlined.FileDownload, contentDescription = stringResource(R.string.import_open))
            }
        }
        if (!all.isNullOrEmpty()) {
            SearchField(query, onChange = { query = it }, Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
            Filters(
                sport = sport, onSport = { sport = it },
                period = period, onPeriod = { period = it },
                distance = distance, onDistance = { distance = it },
            )
        }
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = { scope.launch { repo.sync() } },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when {
                all == null || groups == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                all.isNullOrEmpty() -> Message(Icons.AutoMirrored.Outlined.List, R.string.activities_empty_title, R.string.activities_empty_text) {
                    FilledTonalButton(onClick = onImport) { Text(stringResource(R.string.import_open)) }
                }
                groups.isEmpty() -> Message(Icons.Outlined.SearchOff, R.string.activities_no_match, null)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    groups.forEach { group ->
                        stickyHeader(key = group.month.toString()) { MonthHeader(group, locale) }
                        items(group.activities, key = { it.id }) { a ->
                            ActivityRow(a, locale, zone, onClick = { onOpen(a.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.activities_search)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.activities_search_clear))
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(50),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun Filters(
    sport: Sport?, onSport: (Sport?) -> Unit,
    period: Period, onPeriod: (Period) -> Unit,
    distance: DistanceRange, onDistance: (DistanceRange) -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Sport.entries.forEach { s ->
            FilterChip(
                selected = sport == s,
                onClick = { onSport(if (sport == s) null else s) },
                label = { Text(stringResource(s.label)) },
                leadingIcon = { Icon(s.icon, contentDescription = null, Modifier.size(18.dp), tint = s.color) },
            )
        }
        MenuChip(
            label = stringResource(period.label),
            selected = period != Period.ALL,
            options = Period.entries,
            optionLabel = { stringResource(it.label) },
            onPick = onPeriod,
        )
        MenuChip(
            label = stringResource(distance.label),
            selected = distance != DistanceRange.ANY,
            options = DistanceRange.entries,
            optionLabel = { stringResource(it.label) },
            onPick = onDistance,
        )
    }
}

@Composable
private fun <T> MenuChip(label: String, selected: Boolean, options: List<T>, optionLabel: @Composable (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(optionLabel(option)) }, onClick = {
                    open = false
                    onPick(option)
                })
            }
        }
    }
}

@Composable
private fun MonthHeader(group: MonthGroup, locale: Locale) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                monthName(group.month, locale),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                pluralStringResource(R.plurals.activities_count, group.activities.size, group.activities.size) +
                    " · " + Format.kmShort(group.distanceM, locale) + " " + stringResource(R.string.unit_km) +
                    " · " + Format.duration(group.timeMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActivityRow(a: ActivityEntity, locale: Locale, zone: ZoneId, onClick: () -> Unit) {
    val sport = Sport.fromKey(a.sport) ?: Sport.RUN
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)),
        ) {
            if (a.route.isNotEmpty()) {
                MiniRoute(a.route, sport.color, Modifier.fillMaxSize())
            } else {
                Box(contentAlignment = Alignment.Center) { Icon(sport.icon, contentDescription = null, tint = sport.color) }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                a.title.ifBlank { stringResource(sport.label) },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(sport.icon, contentDescription = null, tint = sport.color, modifier = Modifier.size(14.dp))
                Text(
                    listOfNotNull(shortDate(a.startTime, zone, locale), a.place?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Number(Format.km(a.distanceM, locale), stringResource(R.string.unit_km))
                Number(Format.duration(a.timerMs()), null)
                if (sport.rules.metric == MainMetric.SPEED) {
                    Number(Format.speed(a.avgSpeed, locale), stringResource(R.string.unit_kmh))
                } else {
                    Number(Format.pace(a.avgSpeed), stringResource(R.string.unit_per_km))
                }
            }
        }
    }
}

@Composable
private fun Number(value: String, unit: String?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, fontFamily = NumberFont, fontWeight = FontWeight.Medium, fontSize = 18.sp)
        if (unit != null) {
            Spacer(Modifier.width(3.dp))
            Text(
                unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun Message(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    @StringRes title: Int,
    @StringRes text: Int?,
    action: (@Composable () -> Unit)? = null,
) {
    // Scrollable, so pulling down to refresh works on an empty list too.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Spacer(Modifier.height(48.dp))
            Icon(icon, contentDescription = null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (text != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (action != null) {
                Spacer(Modifier.height(20.dp))
                action()
            }
        }
    }
}

private val Period.label: Int
    get() = when (this) {
        Period.ALL -> R.string.period_all
        Period.THIS_WEEK -> R.string.period_week
        Period.THIS_MONTH -> R.string.period_month
        Period.THIS_YEAR -> R.string.period_year
        Period.LAST_YEAR -> R.string.period_last_year
    }

private val DistanceRange.label: Int
    get() = when (this) {
        DistanceRange.ANY -> R.string.distance_any
        DistanceRange.UNDER_5 -> R.string.distance_under_5
        DistanceRange.FROM_5_TO_10 -> R.string.distance_5_10
        DistanceRange.FROM_10_TO_20 -> R.string.distance_10_20
        DistanceRange.OVER_20 -> R.string.distance_over_20
    }

/** "December 2026", "децембар 2026" with a capital first letter. */
fun monthName(month: YearMonth, locale: Locale): String =
    DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(month).replaceFirstChar { it.titlecase(locale) }

private fun shortDate(time: Long, zone: ZoneId, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(Instant.ofEpochMilli(time).atZone(zone))
