package app.rch.importer

import app.rch.data.local.ActivityEntity
import app.rch.domain.Sport
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.FilterInputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/** What an import did (SPEC §10.1): "Imported 412 · duplicates 38 · skipped 9 (Swim 6, Workout 3)". */
data class ImportReport(
    val imported: Int = 0,
    val duplicates: Int = 0,
    /** Skipped activities by their sport name: swimming, gym and the like. */
    val skipped: Map<String, Int> = emptyMap(),
    /** Came in as totals only, because the file was missing or could not be read. */
    val withoutMap: Int = 0,
    /** Single files that could not be read at all, by name. */
    val failed: List<String> = emptyList(),
) {
    val skippedCount: Int get() = skipped.values.sum()

    operator fun plus(other: ImportReport) = ImportReport(
        imported = imported + other.imported,
        duplicates = duplicates + other.duplicates,
        skipped = (skipped.keys + other.skipped.keys).associateWith { (skipped[it] ?: 0) + (other.skipped[it] ?: 0) },
        withoutMap = withoutMap + other.withoutMap,
        failed = failed + other.failed,
    )
}

/** How an import runs, apart from where the files come from: the account and its clock. */
class ImportContext(
    val duplicates: Duplicates,
    val zoneId: String,
    val weightKg: Double?,
    /** A title when the file has none, like "Morning run". */
    val autoTitle: (Sport, Long) -> String,
    val now: () -> Long = System::currentTimeMillis,
    val newId: () -> String = { UUID.randomUUID().toString() },
    val save: suspend (Imported) -> Unit,
)

/**
 * Strava's archive (SPEC §10.1), read as a stream twice and never unpacked to disk: first
 * `activities.csv` for names, sports and totals, then the activity files it names.
 */
class StravaArchive(private val open: () -> InputStream) {

    class NotAnArchiveException : Exception("No activities.csv in this ZIP")

    suspend fun import(ctx: ImportContext, progress: suspend (done: Int, total: Int) -> Unit): ImportReport {
        val rows = readIndex()
        val skipped = HashMap<String, Int>()
        var duplicates = 0
        val wanted = mutableListOf<Pair<StravaRow, Sport>>()
        for (row in rows) {
            val sport = SportNames.strava(row.type)
            when {
                sport == null -> skipped[row.type.ifBlank { "?" }] = (skipped[row.type.ifBlank { "?" }] ?: 0) + 1
                row.startTime == null -> skipped[row.type] = (skipped[row.type] ?: 0) + 1
                ctx.duplicates.isDuplicate(sport, row.startTime, row.distanceM ?: 0.0, ActivityEntity.SOURCE_STRAVA, row.id.ifBlank { null }) ->
                    duplicates++
                else -> wanted += row to sport
            }
        }

        val total = wanted.size
        var done = 0
        var imported = 0
        var withoutMap = 0
        progress(0, total)

        suspend fun keep(item: Imported) {
            val a = item.activity
            // Checked again with the file's own start and distance, which may differ a little.
            if (ctx.duplicates.isDuplicate(Sport.fromKey(a.sport)!!, a.startTime, a.distanceM, "", null)) {
                duplicates++
            } else {
                ctx.save(item)
                ctx.duplicates.add(Existing(a.sport, a.startTime, a.distanceM, a.source, a.sourceId))
                imported++
                if (item.points.isEmpty()) withoutMap++
            }
            done++
            progress(done, total)
        }

        suspend fun summary(row: StravaRow, sport: Sport) {
            val item = ImportBuilder.fromSummary(row, sport, meta(ctx, row, sport), ctx.now())
            if (item == null) {
                done++
                progress(done, total)
            } else {
                keep(item)
            }
        }

        // Activities without a file come in from the CSV alone.
        val byFile = HashMap<String, Pair<StravaRow, Sport>>()
        for ((row, sport) in wanted) {
            if (row.filename.isBlank()) summary(row, sport) else byFile[baseName(row.filename)] = row to sport
        }

        if (byFile.isNotEmpty()) {
            ZipInputStream(open().buffered(ZIP_BUFFER)).use { zip ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val (row, sport) = byFile.remove(baseName(entry.name)) ?: continue
                    val file = runCatching { TrackFiles.read(NonClosing(zip)) }.getOrNull()
                    val item = file?.let {
                        // FIT files know the local time; GPX and TCX do not, so the phone's zone stands.
                        val zone = it.utcOffsetS?.let { s -> java.time.ZoneOffset.ofTotalSeconds(s).id } ?: ctx.zoneId
                        ImportBuilder.fromTrack(it, sport, meta(ctx, row, sport).copy(zoneId = zone), ctx.now())
                    }
                    if (item != null) keep(item) else summary(row, sport)
                }
            }
        }
        // Named in the CSV but not in the ZIP.
        for ((row, sport) in byFile.values) summary(row, sport)

        return ImportReport(imported = imported, duplicates = duplicates, skipped = skipped, withoutMap = withoutMap)
    }

    /** Finds `activities.csv`, wherever the ZIP keeps it. */
    fun readIndex(): List<StravaRow> {
        ZipInputStream(open().buffered(ZIP_BUFFER)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && baseName(entry.name).equals("activities.csv", ignoreCase = true)) {
                    return StravaCsv.parse(zip.bufferedReader(Charsets.UTF_8))
                }
            }
        }
        throw NotAnArchiveException()
    }

    private fun meta(ctx: ImportContext, row: StravaRow, sport: Sport) = ImportMeta(
        id = ctx.newId(),
        title = row.name.ifBlank { ctx.autoTitle(sport, row.startTime ?: ctx.now()) },
        note = row.description,
        source = ActivityEntity.SOURCE_STRAVA,
        sourceId = row.id.ifBlank { null },
        zoneId = ctx.zoneId,
        calories = row.calories,
        weightKg = ctx.weightKg,
        distanceM = row.distanceM,
        movingMs = row.movingS?.let { Math.round(it * 1000) },
    )

    private fun baseName(path: String) = path.substringAfterLast('/').substringAfterLast('\\')

    private companion object {
        const val ZIP_BUFFER = 256 * 1024
    }

    /** Lets a parser read one ZIP entry without closing the whole archive. */
    private class NonClosing(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }
}

/** Single GPX, TCX or FIT files (SPEC §10.2); the sport comes from the file, else [fallback]. */
object FileImport {
    suspend fun import(
        files: List<Pair<String, () -> InputStream>>,
        fallback: Sport,
        ctx: ImportContext,
        progress: suspend (done: Int, total: Int) -> Unit,
    ): ImportReport {
        var report = ImportReport()
        progress(0, files.size)
        files.forEachIndexed { i, (name, open) ->
            currentCoroutineContext().ensureActive()
            report += importOne(name, open, fallback, ctx)
            progress(i + 1, files.size)
        }
        return report
    }

    private suspend fun importOne(name: String, open: () -> InputStream, fallback: Sport, ctx: ImportContext): ImportReport {
        val file = runCatching { open().use { TrackFiles.read(it) } }.getOrNull()
            ?: return ImportReport(failed = listOf(name))
        val sport = file.sport ?: fallback
        val start = file.startTime ?: return ImportReport(failed = listOf(name))
        val zoneId = file.utcOffsetS?.let { java.time.ZoneOffset.ofTotalSeconds(it).id } ?: ctx.zoneId
        val meta = ImportMeta(
            id = ctx.newId(),
            title = file.name ?: ctx.autoTitle(sport, start),
            note = file.description.orEmpty(),
            source = ActivityEntity.SOURCE_FILE,
            sourceId = null,
            zoneId = zoneId,
            weightKg = ctx.weightKg,
        )
        val item = ImportBuilder.fromTrack(file, sport, meta, ctx.now()) ?: return ImportReport(failed = listOf(name))
        val a = item.activity
        if (ctx.duplicates.isDuplicate(sport, a.startTime, a.distanceM, a.source, null)) return ImportReport(duplicates = 1)
        ctx.save(item)
        ctx.duplicates.add(Existing(a.sport, a.startTime, a.distanceM, a.source, a.sourceId))
        return ImportReport(imported = 1)
    }
}
