package app.rch.ui.record

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.R
import app.rch.domain.MainMetric
import app.rch.domain.RecordingStats
import app.rch.domain.Sport
import app.rch.domain.rules
import app.rch.tracking.RecordingState
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.theme.color
import app.rch.util.Format
import java.util.Locale

/**
 * While recording (SPEC §5.1): big numbers, the map, pause, and finish by holding. Back sends the
 * app to the background; the lock ignores touches until it is held.
 */
@Composable
fun RecordingScreen(
    state: RecordingState.Active,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
) {
    val activity = LocalActivity.current
    BackHandler { activity?.moveTaskToBack(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    val sport = state.sport
    val stats = state.stats
    val accent = sport.color
    val locale = appLocale

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(sport.icon, contentDescription = null, tint = accent)
                Text(stringResource(sport.label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                GpsChip(state.gps)
                IconButton(onClick = { locked = true }) {
                    Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.record_lock))
                }
            }

            PauseBanner(stats, accent)

            Metric(
                Format.km(stats.distanceM, locale),
                R.string.metric_km,
                Modifier.fillMaxWidth().padding(top = 4.dp),
                size = 88.sp,
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Metric(Format.duration(stats.timerMs(sport)), R.string.metric_time, Modifier.weight(1f))
                MainMetrics(sport, stats, locale)
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp)) {
                SecondaryMetrics(sport, stats, locale)
            }

            RouteMap(
                route = state.route,
                position = state.position,
                color = accent,
                follow = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )

            Controls(stats.manualPaused, accent, onPause, onResume, onFinish)
        }

        if (locked) LockOverlay(onUnlock = { locked = false })
    }
}

@Composable
private fun PauseBanner(stats: RecordingStats, accent: Color) {
    val text = when {
        stats.manualPaused -> R.string.record_paused
        stats.autoPaused -> R.string.record_auto_paused
        else -> null
    }
    Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.Center) {
        if (text != null) {
            Surface(shape = RoundedCornerShape(50), color = accent.copy(alpha = 0.18f), contentColor = accent) {
                Text(
                    stringResource(text).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.MainMetrics(sport: Sport, stats: RecordingStats, locale: Locale) {
    if (sport.rules.metric == MainMetric.SPEED) {
        Metric(Format.speed(stats.currentSpeed, locale), R.string.metric_speed, Modifier.weight(1f), unit = stringResource(R.string.unit_kmh))
        Metric(Format.speed(stats.avgSpeed, locale), R.string.metric_avg_speed, Modifier.weight(1f), unit = stringResource(R.string.unit_kmh))
    } else {
        Metric(Format.pace(stats.currentSpeed), R.string.metric_pace, Modifier.weight(1f), unit = stringResource(R.string.unit_per_km))
        Metric(Format.pace(stats.avgSpeed), R.string.metric_avg_pace, Modifier.weight(1f), unit = stringResource(R.string.unit_per_km))
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SecondaryMetrics(sport: Sport, stats: RecordingStats, locale: Locale) {
    val m = stringResource(R.string.unit_m_symbol)
    val small = 22.sp
    Metric(Format.meters(stats.ascentM), R.string.metric_ascent, Modifier.weight(1f), unit = m, size = small)
    when (sport) {
        Sport.RUN -> {
            Metric(stats.cadence?.let { Format.count(it.toInt(), locale) } ?: Format.DASH, R.string.metric_cadence, Modifier.weight(1f), unit = stringResource(R.string.unit_spm), size = small)
            Metric(stats.steps?.let { Format.count(it, locale) } ?: Format.DASH, R.string.metric_steps, Modifier.weight(1f), size = small)
        }
        Sport.RIDE -> {
            Metric(Format.speed(stats.maxSpeed, locale), R.string.metric_max_speed, Modifier.weight(1f), unit = stringResource(R.string.unit_kmh), size = small)
            Metric(Format.meters(stats.altitudeM), R.string.metric_altitude, Modifier.weight(1f), unit = m, size = small)
        }
        Sport.HIKE -> {
            Metric(Format.meters(stats.descentM), R.string.metric_descent, Modifier.weight(1f), unit = m, size = small)
            Metric(Format.meters(stats.altitudeM), R.string.metric_altitude, Modifier.weight(1f), unit = m, size = small)
        }
    }
}

@Composable
private fun Controls(paused: Boolean, accent: Color, onPause: () -> Unit, onResume: () -> Unit, onFinish: () -> Unit) {
    val onAccent = MaterialTheme.colorScheme.background
    Row(
        Modifier.fillMaxWidth().height(128.dp),
        horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (paused) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HoldButton(
                    label = stringResource(R.string.record_finish),
                    color = MaterialTheme.colorScheme.onSurface,
                    contentColor = onAccent,
                    onConfirm = onFinish,
                    size = 84.dp,
                ) { Icon(Icons.Filled.Stop, contentDescription = null, Modifier.size(36.dp)) }
                Text(
                    stringResource(R.string.record_finish),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RoundButton(stringResource(R.string.record_resume), Icons.Filled.PlayArrow, accent, onAccent, onResume)
        } else {
            RoundButton(stringResource(R.string.record_pause), Icons.Filled.Pause, accent, onAccent, onPause)
        }
    }
}

@Composable
private fun RoundButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, shape = CircleShape, color = color, contentColor = contentColor, modifier = Modifier.size(84.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, Modifier.size(40.dp)) }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Takes every touch, except holding the unlock button. */
@Composable
private fun LockOverlay(onUnlock: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            },
    ) {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HoldButton(
                label = stringResource(R.string.record_unlock),
                color = Color.White,
                contentColor = Color.Black,
                onConfirm = onUnlock,
                size = 84.dp,
            ) { Icon(Icons.Outlined.LockOpen, contentDescription = null, Modifier.size(34.dp)) }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.record_unlock), color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}
