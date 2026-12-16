package app.rch.ui.record

import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rch.R
import app.rch.data.local.ActivityEntity
import app.rch.domain.Sport
import app.rch.ui.common.label
import app.rch.util.Format

/**
 * How to keep the phone from stopping a recording (SPEC §5.1): what to change for this phone's
 * maker, and a button to the app's system settings, where the battery options are.
 */
@Composable
fun BatteryGuideDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val alreadyUnrestricted = context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true
    val steps = when (phoneMaker()) {
        Maker.XIAOMI -> R.string.battery_xiaomi
        Maker.SAMSUNG -> R.string.battery_samsung
        Maker.HUAWEI -> R.string.battery_huawei
        Maker.OTHER -> R.string.battery_other
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.BatteryAlert, contentDescription = null) },
        title = { Text(stringResource(R.string.battery_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.battery_intro))
                Text(stringResource(steps))
                if (alreadyUnrestricted && phoneMaker() != Maker.XIAOMI) {
                    Text(stringResource(R.string.battery_already), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                openAppSettings(context)
                onDismiss()
            }) { Text(stringResource(R.string.action_open_settings)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

private enum class Maker { XIAOMI, SAMSUNG, HUAWEI, OTHER }

private fun phoneMaker(): Maker {
    val maker = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
    return when {
        listOf("xiaomi", "redmi", "poco").any { it in maker } -> Maker.XIAOMI
        "samsung" in maker -> Maker.SAMSUNG
        listOf("huawei", "honor").any { it in maker } -> Maker.HUAWEI
        else -> Maker.OTHER
    }
}

/** A recording that did not end normally, found when the app opens (SPEC §5.1). */
@Composable
fun RecoveryDialog(
    activity: ActivityEntity,
    onContinue: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    val locale = appLocale
    val sport = Sport.fromKey(activity.sport) ?: Sport.RUN
    AlertDialog(
        onDismissRequest = { },
        icon = { Icon(Icons.Outlined.History, contentDescription = null) },
        title = { Text(stringResource(R.string.recovery_title)) },
        text = {
            Text(
                stringResource(
                    R.string.recovery_text,
                    stringResource(sport.label),
                    startText(activity.startTime, locale),
                    Format.km(activity.distanceM, locale),
                ),
            )
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                if (activity.endTime == null) TextButton(onClick = onContinue) { Text(stringResource(R.string.recovery_continue)) }
                TextButton(onClick = onSave) { Text(stringResource(R.string.recovery_save)) }
                TextButton(onClick = onDiscard) { Text(stringResource(R.string.summary_discard), color = MaterialTheme.colorScheme.error) }
            }
        },
    )
}
