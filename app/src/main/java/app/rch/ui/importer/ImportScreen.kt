package app.rch.ui.importer

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import app.rch.R
import app.rch.domain.Sport
import app.rch.importer.ImportInbox
import app.rch.importer.ImportOutcome
import app.rch.importer.ImportText
import app.rch.importer.ImportWorker
import app.rch.tracking.Permissions
import app.rch.ui.common.RchCard
import app.rch.ui.common.appContainer
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.record.appLocale
import app.rch.ui.theme.color
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Import (SPEC §10): a Strava archive, or GPX, TCX and FIT files from the picker or from other
 * apps. The job runs in the background; this screen shows its progress and then its report.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(onBack: () -> Unit) {
    val container = appContainer()
    val jobs = container.imports
    val inbox = container.importInbox
    val job by jobs.latest.collectAsStateWithLifecycle(initialValue = null)
    val entries by inbox.entries.collectAsStateWithLifecycle()
    val copying by inbox.copying.collectAsStateWithLifecycle()
    val running = job?.state?.isFinished == false
    val scope = rememberCoroutineScope()

    // The progress shows in a notification (SPEC §10.1); without it the import runs all the same.
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun notificationsFirst() {
        if (Build.VERSION.SDK_INT >= 33 && !Permissions.hasNotifications(context)) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            jobs.startStrava(uri)
            notificationsFirst()
        }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        inbox.add(uris)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.import_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            job?.let { JobCard(it, onCancel = jobs::cancel, onClose = jobs::dismiss) }
            if (entries.isNotEmpty() || copying) {
                InboxCard(
                    entries = entries,
                    copying = copying,
                    blocked = running,
                    onImport = { fallback ->
                        scope.launch { inbox.take()?.let { jobs.startFiles(it, fallback) } }
                        notificationsFirst()
                    },
                    onClear = inbox::clear,
                )
            }
            SourceCard(
                icon = Icons.Outlined.FolderZip,
                title = stringResource(R.string.import_strava_title),
                text = stringResource(R.string.import_strava_text),
                button = stringResource(R.string.import_strava_pick),
                enabled = !running,
                onClick = { pickZip.launch(arrayOf("application/zip", "application/x-zip", "application/x-zip-compressed")) },
            )
            SourceCard(
                icon = Icons.Outlined.Description,
                title = stringResource(R.string.import_files_title),
                text = stringResource(R.string.import_files_text),
                button = stringResource(R.string.import_files_pick),
                enabled = true,
                // Apps label GPX, TCX and FIT in many ways; the file itself says what it is.
                onClick = { pickFiles.launch(arrayOf("*/*")) },
            )
            Spacer(Modifier.size(8.dp))
        }
    }
}

@Composable
private fun JobCard(job: WorkInfo, onCancel: () -> Unit, onClose: () -> Unit) {
    val res = LocalResources.current
    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (job.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.RUNNING -> {
                    val done = job.progress.getInt(ImportWorker.DONE, 0)
                    val total = job.progress.getInt(ImportWorker.TOTAL, 0)
                    Text(stringResource(R.string.import_running_title), style = MaterialTheme.typography.titleMedium)
                    if (total > 0) {
                        LinearProgressIndicator(progress = { done / total.toFloat() }, Modifier.fillMaxWidth())
                        Text(stringResource(R.string.import_progress, done, total), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            stringResource(if (job.state == WorkInfo.State.RUNNING) R.string.import_reading else R.string.import_waiting),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        stringResource(R.string.import_running_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.action_cancel)) }
                }
                WorkInfo.State.SUCCEEDED -> {
                    val outcome = remember(job.outputData) { ImportOutcome.from(job.outputData) }
                    val title = if (outcome.error == null) R.string.import_done_title else R.string.import_failed_title
                    Header(stringResource(title), onClose)
                    outcome.error?.let { Text(ImportText.error(res, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                    if (outcome.error == null || outcome.report.imported > 0) {
                        Text(ImportText.report(res, outcome.report), style = MaterialTheme.typography.bodyLarge)
                    }
                    if (outcome.report.withoutMap > 0) {
                        Text(
                            stringResource(R.string.import_report_without_map_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ImportText.failed(res, outcome.report)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                WorkInfo.State.CANCELLED -> {
                    Header(stringResource(R.string.import_failed_title), onClose)
                    Text(stringResource(R.string.import_cancelled), style = MaterialTheme.typography.bodyMedium)
                }
                WorkInfo.State.FAILED -> {
                    Header(stringResource(R.string.import_failed_title), onClose)
                    Text(stringResource(R.string.import_error_unreadable), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close)) }
    }
}

/** Files waiting: each with its date and sport, a sport for those without one, and Import. */
@Composable
private fun InboxCard(
    entries: List<ImportInbox.Entry>,
    copying: Boolean,
    blocked: Boolean,
    onImport: (fallback: Sport) -> Unit,
    onClear: () -> Unit,
) {
    val locale = appLocale
    val dates = remember(locale) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale) }
    val zone = remember { ZoneId.systemDefault() }
    val readable = entries.count { it.readable }
    val needSport = entries.any { it.readable && it.sport == null }
    var fallback by rememberSaveable { mutableStateOf<Sport?>(null) }

    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.import_inbox_title), style = MaterialTheme.typography.titleMedium)
            entries.forEach { e ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val sport = e.sport
                    when {
                        !e.readable -> Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        sport != null -> Icon(sport.icon, contentDescription = stringResource(sport.label), tint = sport.color)
                        else -> Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        val detail = when {
                            !e.readable -> stringResource(R.string.import_inbox_unreadable)
                            else -> listOfNotNull(
                                e.startTime?.let { dates.format(Instant.ofEpochMilli(it).atZone(zone)) },
                                if (sport == null) stringResource(R.string.import_inbox_no_sport) else null,
                            ).joinToString(" · ")
                        }
                        if (detail.isNotEmpty()) {
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (e.readable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
            if (copying) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.import_inbox_copying), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (needSport) {
                Text(stringResource(R.string.import_inbox_ask_sport), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sport.entries.forEach { s ->
                        FilterChip(
                            selected = fallback == s,
                            onClick = { fallback = s },
                            label = { Text(stringResource(s.label)) },
                            leadingIcon = { Icon(s.icon, contentDescription = null, Modifier.size(18.dp), tint = s.color) },
                        )
                    }
                }
            }
            if (blocked && readable > 0) {
                Text(
                    stringResource(R.string.import_inbox_wait),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClear, enabled = !copying) { Text(stringResource(R.string.import_inbox_clear)) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onImport(fallback ?: Sport.RUN) },
                    enabled = readable > 0 && !copying && !blocked && (!needSport || fallback != null),
                ) { Text(stringResource(R.string.import_inbox_start, readable)) }
            }
        }
    }
}

@Composable
private fun SourceCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    text: String,
    button: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    RchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                FilledTonalButton(onClick = onClick, enabled = enabled) { Text(button) }
            }
        }
    }
}
