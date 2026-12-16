package app.rch.ui.record

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.domain.Sport
import app.rch.domain.rules
import app.rch.tracking.GpsSignal
import app.rch.tracking.Permissions
import app.rch.tracking.RecordingState
import app.rch.ui.common.RchCard
import app.rch.ui.common.ScreenTitle
import app.rch.ui.common.appContainer
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.theme.color
import android.provider.Settings as SystemSettings

/**
 * Start, recording and summary (SPEC §5.1), by the recorder's state. The recording lives in the
 * recorder, so leaving this screen or turning the phone does not touch it.
 */
@Composable
fun RecordScreen(onClose: () -> Unit) {
    val container = appContainer()
    val recorder = container.recorder
    val live by recorder.state.collectAsStateWithLifecycle()
    // After save or discard the summary stays on screen while it closes.
    var leaving by remember { mutableStateOf<RecordingState.Finished?>(null) }
    var batteryGuide by rememberSaveable { mutableStateOf(false) }

    when (val state = leaving ?: live) {
        RecordingState.Idle -> StartScreen(onClose = onClose, onStart = recorder::start)
        is RecordingState.Active -> RecordingScreen(
            state = state,
            onPause = recorder::pause,
            onResume = recorder::resume,
            onFinish = recorder::finish,
        )
        is RecordingState.Finished -> SummaryScreen(
            state = state,
            onSave = { title, note ->
                leaving = state
                recorder.save(title, note)
                // Once, after the first activity: how to keep the phone from stopping the recording.
                if (container.settings.batteryGuideShown) onClose() else batteryGuide = true
            },
            onDiscard = {
                leaving = state
                recorder.discard()
                onClose()
            },
        )
    }

    if (batteryGuide) {
        BatteryGuideDialog(onDismiss = {
            container.settings.batteryGuideShown = true
            batteryGuide = false
            onClose()
        })
    }
}

private enum class PermissionDialog { NONE, EXPLAIN, DENIED }

/** Pick a sport, see the GPS status, start; asks for permissions with an explanation first. */
@Composable
private fun StartScreen(onClose: () -> Unit, onStart: (Sport) -> Unit) {
    val context = LocalContext.current
    val recorder = appContainer().recorder
    var sport by rememberSaveable { mutableStateOf(Sport.RUN) }
    var hasLocation by remember { mutableStateOf(Permissions.hasPreciseLocation(context)) }
    var locationOn by remember { mutableStateOf(isLocationOn(context)) }
    var dialog by rememberSaveable { mutableStateOf(PermissionDialog.NONE) }

    // Back from the system settings: check again.
    LifecycleResumeEffect(Unit) {
        hasLocation = Permissions.hasPreciseLocation(context)
        locationOn = isLocationOn(context)
        onPauseOrDispose { }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocation = Permissions.hasPreciseLocation(context)
        when {
            !hasLocation -> dialog = PermissionDialog.DENIED
            locationOn -> onStart(sport)
        }
    }

    // Steps were not asked for if the first recording was a ride: ask once more before a run or hike.
    val askSteps = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onStart(sport) }
    fun begin() {
        if (sport.rules.countSteps && !Permissions.hasActivityRecognition(context)) {
            askSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            onStart(sport)
        }
    }

    val gps by remember(hasLocation, locationOn) {
        if (hasLocation && locationOn) recorder.locations.signal(GPS_CHECK_MS) else kotlinx.coroutines.flow.flowOf(GpsSignal.SEARCHING)
    }.collectAsStateWithLifecycle(GpsSignal.SEARCHING)

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle(stringResource(R.string.record_choose_sport), Modifier.weight(1f))
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close))
            }
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Sport.entries.forEach { s -> SportOption(s, selected = s == sport, onClick = { sport = s }) }
        }
        Spacer(Modifier.weight(1f))
        if (hasLocation && !locationOn) {
            LocationOffCard(onTurnOn = { context.startActivity(Intent(SystemSettings.ACTION_LOCATION_SOURCE_SETTINGS)) })
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (hasLocation && locationOn) GpsChip(gps)
            Surface(
                onClick = {
                    when {
                        !hasLocation -> dialog = PermissionDialog.EXPLAIN
                        !locationOn -> context.startActivity(Intent(SystemSettings.ACTION_LOCATION_SOURCE_SETTINGS))
                        else -> begin()
                    }
                },
                shape = CircleShape,
                color = sport.color,
                contentColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.size(104.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, Modifier.size(40.dp))
                    Text(stringResource(R.string.action_start), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    when (dialog) {
        PermissionDialog.NONE -> Unit
        PermissionDialog.EXPLAIN -> PermissionExplanation(
            sport = sport,
            onContinue = {
                dialog = PermissionDialog.NONE
                ask.launch(Permissions.forRecording(sport.rules.countSteps))
            },
            onDismiss = { dialog = PermissionDialog.NONE },
        )
        PermissionDialog.DENIED -> AlertDialog(
            onDismissRequest = { dialog = PermissionDialog.NONE },
            title = { Text(stringResource(R.string.permission_denied_title)) },
            text = { Text(stringResource(R.string.permission_denied_text)) },
            confirmButton = {
                TextButton(onClick = {
                    dialog = PermissionDialog.NONE
                    openAppSettings(context)
                }) { Text(stringResource(R.string.action_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { dialog = PermissionDialog.NONE }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** Why the app asks, before the system dialogs (SPEC §5.1). */
@Composable
private fun PermissionExplanation(sport: Sport, onContinue: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.permission_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.permission_intro))
                Text("• " + stringResource(R.string.permission_location))
                Text("• " + stringResource(R.string.permission_notifications))
                if (sport.rules.countSteps) Text("• " + stringResource(R.string.permission_activity))
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun LocationOffCard(onTurnOn: () -> Unit) {
    RchCard {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Outlined.LocationOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.location_off_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.location_off_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onTurnOn) { Text(stringResource(R.string.action_turn_on)) }
        }
    }
}

@Composable
private fun SportOption(sport: Sport, selected: Boolean, onClick: () -> Unit) {
    val accent = sport.color
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = CircleShape, color = accent.copy(alpha = 0.16f), modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(sport.icon, contentDescription = null, tint = accent) }
            }
            Text(stringResource(sport.label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (selected) {
                Surface(shape = CircleShape, color = accent, modifier = Modifier.size(12.dp)) {}
            }
        }
    }
}

private fun isLocationOn(context: Context): Boolean =
    context.getSystemService(LocationManager::class.java)?.let { LocationManagerCompat.isLocationEnabled(it) } ?: false

fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )
}

private const val GPS_CHECK_MS = 1_000L
