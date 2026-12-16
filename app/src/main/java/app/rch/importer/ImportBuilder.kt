package app.rch.importer

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import app.rch.domain.RecordingEngine
import app.rch.domain.Sport
import app.rch.domain.TrackPoint
import app.rch.domain.distanceM
import app.rch.domain.estimateCalories
import app.rch.domain.routeOf
import app.rch.domain.rules
import app.rch.tracking.withStats
import java.util.TreeMap
import kotlin.math.abs

/** An activity ready to save, with its kept track points (none for a summary without a file). */
class Imported(val activity: ActivityEntity, val points: List<TrackPoint>)

/** Where an imported activity came from, and what it is called. */
data class ImportMeta(
    val id: String,
    val title: String,
    val note: String,
    val source: String,
    val sourceId: String?,
    val zoneId: String,
    /** From the file's maker (Strava's CSV); otherwise estimated from the weight. */
    val calories: Double? = null,
    val weightKg: Double? = null,
)

/**
 * Turns a file into an activity the same way a recording is counted (SPEC §5, §10): the points go
 * through [RecordingEngine], so distance, moving time, ascent and splits mean the same for both.
 */
object ImportBuilder {
    /** Files carry no accuracy; this is a good phone fix, so jitter while standing is still ignored. */
    private const val ACCURACY_M = 3f

    /** A gap this long, moving slower than walking pace, is the device's own auto-pause. */
    private const val GAP_MS = 10_000L

    fun fromTrack(file: TrackFile, sport: Sport, meta: ImportMeta, now: Long): Imported? {
        val segments = file.segments.map { seg -> seg.sortedBy { it.time } }.filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        val start = segments.first().first().time
        // The same smoothing as a recording: tested on noisy phone tracks and sparse watch tracks.
        val engine = RecordingEngine(sport, start, useBarometer = false)
        var prev: FilePoint? = null
        segments.forEachIndexed { i, segment ->
            segment.forEachIndexed { j, p ->
                val q = prev
                if (q != null && p.time > q.time) {
                    if (i > 0 && j == 0) {
                        // A new segment: the recording was paused by hand.
                        engine.pause(q.time)
                        engine.resume(p.time)
                    } else if (p.time - q.time >= GAP_MS) {
                        val speed = distanceM(q.lat, q.lon, p.lat, p.lon) / ((p.time - q.time) / 1000.0)
                        if (speed < sport.rules.moveAbove) engine.standStill(p.time)
                    }
                }
                engine.onSample(app.rch.domain.Sample(p.time, p.lat, p.lon, ACCURACY_M, p.speedMps, p.altM))
                if (q == null || p.time > q.time) prev = p
            }
        }
        val end = prev?.time ?: start
        engine.tick(end)
        val stats = engine.stats()
        val points = engine.points.toList()
        val calories = meta.calories?.takeIf { it > 0 } ?: estimateCalories(sport, meta.weightKg, stats.movingMs, stats.distanceM)
        val activity = base(sport, start, meta, now)
            .withStats(stats, now)
            .copy(endTime = end, calories = calories, route = routeOf(points), trackDirty = points.isNotEmpty())
        return Imported(activity.withinLimits(), points)
    }

    /** An activity without a file: only Strava's totals, no map (SPEC §10.1). */
    fun fromSummary(row: StravaRow, sport: Sport, meta: ImportMeta, now: Long): Imported? {
        val start = row.startTime ?: return null
        val elapsedMs = ((row.elapsedS ?: row.movingS ?: 0.0) * 1000).toLong()
        val movingMs = ((row.movingS ?: row.elapsedS ?: 0.0) * 1000).toLong()
        val distance = row.distanceM ?: 0.0
        val activity = base(sport, start, meta, now).copy(
            endTime = start + elapsedMs,
            elapsedMs = elapsedMs,
            activeMs = elapsedMs,
            movingMs = movingMs,
            distanceM = distance,
            ascentM = row.elevationGainM ?: 0.0,
            descentM = row.elevationLossM ?: 0.0,
            minAltM = row.elevationLowM,
            maxAltM = row.elevationHighM,
            avgSpeed = if (movingMs >= 1000 && distance > 0) distance / (movingMs / 1000.0) else null,
            maxSpeed = row.maxSpeed?.takeIf { it > 0 },
            calories = meta.calories?.takeIf { it > 0 } ?: estimateCalories(sport, meta.weightKg, movingMs, distance),
        )
        return Imported(activity.withinLimits(), emptyList())
    }

    private fun base(sport: Sport, start: Long, meta: ImportMeta, now: Long) = ActivityEntity(
        id = meta.id,
        sport = sport.key,
        status = ActivityStatus.SAVED,
        startTime = start,
        zoneId = meta.zoneId,
        title = meta.title.trim().take(TITLE_MAX),
        note = meta.note.trim().take(NOTE_MAX),
        source = meta.source,
        sourceId = meta.sourceId,
        updatedAt = now,
        dirty = true,
    )

    /**
     * The server's limits (firestore.rules): a file can hold what no recording would, like a
     * watch left running for weeks. Cut to fit, or the activity could never be sent.
     */
    private fun ActivityEntity.withinLimits() = copy(
        elapsedMs = elapsedMs.coerceIn(0, MAX_MS),
        activeMs = activeMs.coerceIn(0, MAX_MS),
        movingMs = movingMs.coerceIn(0, MAX_MS),
        distanceM = distanceM.coerceIn(0.0, MAX_DISTANCE_M),
        splits = splits.take(MAX_SPLITS),
    )

    private const val TITLE_MAX = 80
    private const val NOTE_MAX = 1_000
    private const val MAX_MS = 864_000_000L
    private const val MAX_DISTANCE_M = 2_000_000.0
    private const val MAX_SPLITS = 1_000
}

/** An activity already in the account, as far as finding duplicates needs. */
data class Existing(val sport: String, val startTime: Long, val distanceM: Double, val source: String, val sourceId: String?)

/**
 * Duplicates (SPEC §10.1): the same Strava ID again, or the same sport starting within 2 minutes
 * with a distance within 5 %. Activities added during an import count too, so one run uploaded
 * from both a watch and a phone comes in once.
 */
class Duplicates(existing: List<Existing>) {
    private val byStart = TreeMap<Long, MutableList<Existing>>()
    private val sourceIds = HashSet<String>()

    init {
        existing.forEach(::add)
    }

    fun add(e: Existing) {
        byStart.getOrPut(e.startTime) { mutableListOf() } += e
        e.sourceId?.let { sourceIds += "${e.source}:$it" }
    }

    fun isDuplicate(sport: Sport, startTime: Long, distanceM: Double, source: String, sourceId: String?): Boolean {
        if (sourceId != null && "$source:$sourceId" in sourceIds) return true
        return byStart.subMap(startTime - WINDOW_MS, true, startTime + WINDOW_MS, true).values.any { list ->
            list.any { it.sport == sport.key && abs(it.distanceM - distanceM) <= DISTANCE_SHARE * maxOf(it.distanceM, distanceM) }
        }
    }

    private companion object {
        const val WINDOW_MS = 2 * 60_000L
        const val DISTANCE_SHARE = 0.05
    }
}
