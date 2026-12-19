package app.rch.importer

import android.annotation.SuppressLint
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.rch.AppLocale
import app.rch.MainActivity
import app.rch.R
import app.rch.RchApp
import app.rch.data.Account
import app.rch.data.AuthRepository
import app.rch.domain.Sport
import app.rch.ui.record.autoTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.ZoneId
import java.util.UUID

/** What an import ended with: its report, or why it stopped (then the report counts what was saved). */
data class ImportOutcome(val report: ImportReport, val error: String? = null) {
    fun toData(): Data {
        val skipped = report.skipped.entries.sortedByDescending { it.value }
        return Data.Builder()
            .putInt(IMPORTED, report.imported)
            .putInt(DUPLICATES, report.duplicates)
            .putInt(WITHOUT_MAP, report.withoutMap)
            .putStringArray(SKIPPED_NAMES, skipped.map { it.key.take(NAME_MAX) }.toTypedArray())
            .putIntArray(SKIPPED_COUNTS, skipped.map { it.value }.toIntArray())
            .putStringArray(FAILED, report.failed.take(FAILED_MAX).map { it.take(NAME_MAX) }.toTypedArray())
            .putInt(FAILED_COUNT, report.failed.size)
            .putString(ERROR, error)
            .build()
    }

    companion object {
        const val ERROR_NOT_ARCHIVE = "notArchive"
        const val ERROR_UNREADABLE = "unreadable"
        const val ERROR_SIGNED_OUT = "signedOut"

        private const val IMPORTED = "imported"
        private const val DUPLICATES = "duplicates"
        private const val WITHOUT_MAP = "withoutMap"
        private const val SKIPPED_NAMES = "skippedNames"
        private const val SKIPPED_COUNTS = "skippedCounts"
        private const val FAILED = "failed"
        private const val FAILED_COUNT = "failedCount"
        private const val ERROR = "error"

        /** Data holds at most 10 KB. */
        private const val FAILED_MAX = 20
        private const val NAME_MAX = 80

        fun from(data: Data): ImportOutcome {
            val names = data.getStringArray(SKIPPED_NAMES).orEmpty()
            val counts = data.getIntArray(SKIPPED_COUNTS) ?: IntArray(0)
            val failed = data.getStringArray(FAILED).orEmpty().toList()
            val failedCount = data.getInt(FAILED_COUNT, failed.size)
            return ImportOutcome(
                ImportReport(
                    imported = data.getInt(IMPORTED, 0),
                    duplicates = data.getInt(DUPLICATES, 0),
                    skipped = names.zip(counts.toList()).toMap(),
                    withoutMap = data.getInt(WITHOUT_MAP, 0),
                    // Names past the first ones only count.
                    failed = failed + List((failedCount - failed.size).coerceAtLeast(0)) { "" },
                ),
                data.getString(ERROR),
            )
        }
    }
}

/** "Imported 412 · duplicates 38 · skipped 9 (swimming 6, weight training 3)" (SPEC §10.1). */
object ImportText {
    fun report(res: Resources, report: ImportReport): String = buildList {
        add(res.getString(R.string.import_report_imported, report.imported))
        if (report.duplicates > 0) add(res.getString(R.string.import_report_duplicates, report.duplicates))
        if (report.skippedCount > 0) {
            val kinds = report.skipped.entries.sortedByDescending { it.value }.joinToString(", ") { "${skippedName(res, it.key)} ${it.value}" }
            add(res.getString(R.string.import_report_skipped, report.skippedCount, kinds))
        }
        if (report.withoutMap > 0) add(res.getString(R.string.import_report_without_map, report.withoutMap))
    }.joinToString(" · ")

    /** Files that could not be read, by name; null when all could. */
    fun failed(res: Resources, report: ImportReport): String? {
        if (report.failed.isEmpty()) return null
        val named = report.failed.filter { it.isNotEmpty() }
        val more = report.failed.size - named.size
        val list = named.joinToString(", ") + if (more > 0) " " + res.getString(R.string.import_report_more, more) else ""
        return res.getString(R.string.import_report_failed, list)
    }

    fun error(res: Resources, error: String): String = res.getString(
        when (error) {
            ImportOutcome.ERROR_NOT_ARCHIVE -> R.string.import_error_not_archive
            ImportOutcome.ERROR_SIGNED_OUT -> R.string.import_error_signed_out
            else -> R.string.import_error_unreadable
        },
    )

    /** Strava's sport names in the app language, for the common ones; the rest as Strava wrote them. */
    private fun skippedName(res: Resources, name: String): String =
        when (name.lowercase().filter { it.isLetter() }) {
            "swim" -> res.getString(R.string.import_type_swim)
            "walk" -> res.getString(R.string.import_type_walk)
            "weighttraining" -> res.getString(R.string.import_type_weights)
            "workout", "crossfit", "hiit" -> res.getString(R.string.import_type_workout)
            "yoga" -> res.getString(R.string.import_type_yoga)
            "alpineski", "backcountryski", "nordicski" -> res.getString(R.string.import_type_ski)
            else -> name
        }
}

/**
 * The import job (SPEC §10): a Strava archive or a folder of files. It runs on when the app is
 * left, shows its progress in a notification, and saves in batches, so a cancelled import keeps
 * what it had saved.
 */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container get() = (applicationContext as RchApp).container
    private val notifications = ImportNotifications(context)

    override suspend fun doWork(): Result {
        val uid = inputData.getString(KEY_USER)
        val strava = inputData.getString(KEY_URI)?.let(Uri::parse)
        val folder = inputData.getString(KEY_FOLDER)?.let(::File)
        val outcome = try {
            if (uid == null || container.auth.userId != uid) {
                ImportOutcome(ImportReport(), ImportOutcome.ERROR_SIGNED_OUT)
            } else {
                run(uid, strava, folder)
            }
        } finally {
            withContext(NonCancellable) {
                strava?.let { uri ->
                    runCatching { applicationContext.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                }
                folder?.deleteRecursively()
                notifications.clearProgress()
            }
        }
        // Another account signed in meanwhile: the report is not theirs.
        if (container.auth.userId.let { it == null || it == uid }) notifications.finished(outcome)
        return Result.success(outcome.toData())
    }

    private suspend fun run(uid: String, strava: Uri?, folder: File?): ImportOutcome {
        try {
            setForeground(notifications.foreground(id, 0, 0))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Android refuses a foreground job started from the background; it runs on without one.
        }
        setProgress(progress(0, 0))
        val repo = container.activities
        val res = AppLocale.wrap(applicationContext).resources
        val batch = mutableListOf<Imported>()
        var batchPoints = 0
        var saved = 0

        suspend fun flush() {
            if (batch.isEmpty()) return
            if (!repo.saveImported(uid, batch.toList())) throw SignedOutException()
            saved += batch.size
            batch.clear()
            batchPoints = 0
        }

        val ctx = ImportContext(
            duplicates = Duplicates(repo.existingForImport(uid)),
            zoneId = ZoneId.systemDefault().id,
            weightKg = container.profile.profile.value?.weightKg,
            autoTitle = { sport, start -> autoTitle(res, sport, start) },
            save = { item ->
                batch += item
                batchPoints += item.points.size
                if (batch.size >= BATCH || batchPoints >= BATCH_POINTS) flush()
            },
        )
        var shown = 0L
        val progress: suspend (Int, Int) -> Unit = { done, total ->
            val now = SystemClock.elapsedRealtime()
            if (done == 0 || done == total || now - shown >= PROGRESS_MS) {
                shown = now
                setProgress(progress(done, total))
                notifications.update(id, done, total)
            }
        }

        val outcome = try {
            val report = if (strava != null) {
                val resolver = applicationContext.contentResolver
                StravaArchive { resolver.openInputStream(strava) ?: throw FileNotFoundException(strava.toString()) }.import(ctx, progress)
            } else {
                val files = folder?.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
                val fallback = inputData.getString(KEY_SPORT)?.let(Sport::fromKey) ?: Sport.RUN
                FileImport.import(files.map { f -> f.name to { f.inputStream() } }, fallback, ctx, progress)
            }
            flush()
            ImportOutcome(report)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching { flush() }
                repo.sendImported(uid)
            }
            throw e
        } catch (_: SignedOutException) {
            return ImportOutcome(ImportReport(imported = saved), ImportOutcome.ERROR_SIGNED_OUT)
        } catch (_: StravaArchive.NotAnArchiveException) {
            ImportOutcome(ImportReport(), ImportOutcome.ERROR_NOT_ARCHIVE)
        } catch (_: IOException) {
            runCatching { flush() }
            ImportOutcome(ImportReport(imported = saved), ImportOutcome.ERROR_UNREADABLE)
        } catch (_: SecurityException) {
            ImportOutcome(ImportReport(imported = saved), ImportOutcome.ERROR_UNREADABLE)
        }
        repo.sendImported(uid)
        return outcome
    }

    private class SignedOutException : Exception()

    companion object {
        const val DONE = "done"
        const val TOTAL = "total"

        internal const val KEY_USER = "user"
        internal const val KEY_URI = "uri"
        internal const val KEY_FOLDER = "folder"
        internal const val KEY_SPORT = "sport"

        /** Saved together, so the list on screen does not redraw for every activity. */
        private const val BATCH = 25
        private const val BATCH_POINTS = 100_000
        private const val PROGRESS_MS = 500L

        private fun progress(done: Int, total: Int) = workDataOf(DONE to done, TOTAL to total)
    }
}

/**
 * Starts the import job and follows the latest one, whose report stays until it is closed. The
 * report belongs to the account that started the import: another account never sees it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportJobs(private val app: Application, private val auth: AuthRepository) {
    private val work get() = WorkManager.getInstance(app)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val latestJob = MutableStateFlow(readLatest())

    val latest: Flow<WorkInfo?> = combine(latestJob, auth.account) { job, account ->
        job?.takeIf { account is Account.SignedIn && it.owner == account.userId }?.id
    }.distinctUntilChanged().flatMapLatest { id -> if (id == null) flowOf(null) else work.getWorkInfoByIdFlow(id) }

    /** The archive is read where it lies, so the job keeps the right to read it until it ends. */
    fun startStrava(uri: Uri) {
        runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        start(ImportWorker.KEY_URI to uri.toString())
    }

    fun startFiles(folder: File, fallback: Sport) {
        start(ImportWorker.KEY_FOLDER to folder.absolutePath, ImportWorker.KEY_SPORT to fallback.key)
    }

    fun cancel() {
        latestJob.value?.let { work.cancelWorkById(it.id) }
    }

    /** Closes the report of a finished import. */
    fun dismiss() {
        latestJob.value = null
        prefs.edit { remove(KEY_LATEST).remove(KEY_OWNER) }
    }

    /**
     * On sign-out and account deletion: the report and its notification belong to the account
     * that leaves. An import still running stops by itself, as it can no longer save.
     */
    fun forget() {
        dismiss()
        ImportNotifications(app).clearResult()
    }

    private fun start(vararg input: Pair<String, String>) {
        val uid = auth.userId ?: return
        val request = OneTimeWorkRequestBuilder<ImportWorker>()
            .setInputData(workDataOf(ImportWorker.KEY_USER to uid, *input))
            .build()
        // One import at a time: a second one waits for the first, which is never cancelled for it.
        work.enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        latestJob.value = LatestJob(request.id, uid)
        prefs.edit { putString(KEY_LATEST, request.id.toString()).putString(KEY_OWNER, uid) }
    }

    /** A report saved before reports had an owner has none, so it no longer shows. */
    private fun readLatest(): LatestJob? {
        val id = prefs.getString(KEY_LATEST, null)?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: return null
        return LatestJob(id, prefs.getString(KEY_OWNER, null))
    }

    private data class LatestJob(val id: UUID, val owner: String?)

    private companion object {
        const val PREFS = "import"
        const val KEY_LATEST = "latest"
        const val KEY_OWNER = "owner"
        const val UNIQUE = "import"
    }
}

/** The import's notifications: progress with Cancel while it runs, then the report. */
class ImportNotifications(context: Context) {
    private val app = context.applicationContext

    fun foreground(workId: UUID, done: Int, total: Int): ForegroundInfo {
        val notification = progress(workId, done, total)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(ID_PROGRESS, notification)
        }
    }

    @SuppressLint("MissingPermission") // checked: areNotificationsEnabled is false without it
    fun update(workId: UUID, done: Int, total: Int) {
        val manager = NotificationManagerCompat.from(app)
        if (manager.areNotificationsEnabled()) manager.notify(ID_PROGRESS, progress(workId, done, total))
    }

    /** Without a foreground job the progress was an ordinary notification, which nothing else removes. */
    fun clearProgress() = NotificationManagerCompat.from(app).cancel(ID_PROGRESS)

    fun clearResult() = NotificationManagerCompat.from(app).cancel(ID_RESULT)

    @SuppressLint("MissingPermission")
    fun finished(outcome: ImportOutcome) {
        val manager = NotificationManagerCompat.from(app)
        if (!manager.areNotificationsEnabled()) return
        val ctx = AppLocale.wrap(app)
        ensureChannel(ctx)
        val res = ctx.resources
        val text = listOfNotNull(
            outcome.error?.let { ImportText.error(res, it) },
            ImportText.report(res, outcome.report).takeIf { outcome.error == null || outcome.report.imported > 0 },
            ImportText.failed(res, outcome.report),
        ).joinToString("\n")
        val title = if (outcome.error == null) R.string.import_done_title else R.string.import_failed_title
        manager.notify(
            ID_RESULT,
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_rch)
                .setContentTitle(ctx.getString(title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build(),
        )
    }

    private fun progress(workId: UUID, done: Int, total: Int): Notification {
        val ctx = AppLocale.wrap(app)
        ensureChannel(ctx)
        val text = if (total > 0) ctx.getString(R.string.import_progress, done, total) else ctx.getString(R.string.import_reading)
        return NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rch)
            .setContentTitle(ctx.getString(R.string.import_running_title))
            .setContentText(text)
            .setProgress(total, done, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .addAction(0, ctx.getString(R.string.action_cancel), WorkManager.getInstance(app).createCancelPendingIntent(workId))
            .build()
    }

    private fun openApp() = PendingIntent.getActivity(
        app, REQUEST_OPEN,
        Intent(app, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_IMPORT).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun ensureChannel(ctx: Context) {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(ctx.getString(R.string.import_channel))
            .setShowBadge(false)
            .build()
        NotificationManagerCompat.from(app).createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL = "import"
        const val ID_PROGRESS = 2
        const val ID_RESULT = 3
        const val REQUEST_OPEN = 10
    }
}
