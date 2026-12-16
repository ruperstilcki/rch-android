package app.rch.tracking

import android.app.Application
import android.content.Intent
import android.location.Location
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import app.rch.data.attempt
import app.rch.data.local.ActivityDao
import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import app.rch.data.local.LocalDatabases
import app.rch.data.local.TrackPointEntity
import app.rch.domain.LatLon
import app.rch.domain.PauseInterval
import app.rch.domain.RecordingEngine
import app.rch.domain.RecordingStats
import app.rch.domain.Sample
import app.rch.domain.Sport
import app.rch.domain.TrackPoint
import app.rch.domain.distanceM
import app.rch.domain.estimateCalories
import app.rch.domain.rules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID

sealed interface RecordingState {
    data object Idle : RecordingState

    data class Active(
        val activityId: String,
        val sport: Sport,
        val startTime: Long,
        val stats: RecordingStats,
        /** The route so far, one list per piece between manual pauses, thinned for drawing. */
        val route: List<List<LatLon>>,
        val position: LatLon?,
        val gps: GpsSignal,
    ) : RecordingState

    /** Ended, waiting for save or discard on the summary screen. */
    data class Finished(
        val activityId: String,
        val sport: Sport,
        val startTime: Long,
        val stats: RecordingStats,
        val route: List<List<LatLon>>,
        val calories: Double?,
    ) : RecordingState
}

/**
 * Runs a recording (SPEC §5.1): GPS and sensors feed the [RecordingEngine] on the main thread, kept
 * points go to Room every 10 s, and [TrackingService] keeps the app alive with its notification.
 * One per process ([app.rch.AppContainer]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Recorder(
    private val app: Application,
    private val scope: CoroutineScope,
    private val databases: LocalDatabases,
    private val userId: () -> String?,
    private val weightKg: () -> Double?,
    /** Saved on the summary: the repository adds the route and sends it to the server. */
    private val onSaved: suspend (ActivityEntity) -> Unit,
) {
    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    val locations = LocationSource(app)
    private val sensors = SensorSource(app)
    private val notifications = RecordingNotifications(app)

    /** Database writes, one at a time and in order. */
    private val db = Dispatchers.IO.limitedParallelism(1)
    private val main = Dispatchers.Main.immediate

    private var session: Session? = null
    private var finished: Finished? = null

    private class Finished(val dao: ActivityDao, val row: ActivityEntity)

    private inner class Session(
        val dao: ActivityDao,
        var row: ActivityEntity,
        val engine: RecordingEngine,
        /** Steps already counted before this session (a recording continued after the app was killed). */
        val stepOffset: Int,
        var seq: Int,
    ) {
        val sport: Sport = Sport.fromKey(row.sport) ?: Sport.RUN
        private val clockBase = System.currentTimeMillis()
        private val elapsedBase = SystemClock.elapsedRealtime()
        val pending = mutableListOf<TrackPointEntity>()
        val pauses = row.pauses.toMutableList()
        val route = RouteBuilder()
        var stepBaseline: Int? = null
        var lastFixElapsed = 0L
        var lastFixAccuracy = Float.MAX_VALUE
        var position: LatLon? = null
        val jobs = mutableListOf<Job>()

        /** The recording's clock: wall time at the session start, moved on by the monotonic clock. */
        fun now() = clockBase + (SystemClock.elapsedRealtime() - elapsedBase)

        fun timeOf(location: Location) = clockBase + (LocationCompat.getElapsedRealtimeMillis(location) - elapsedBase)
    }

    // ---- Starting and ending --------------------------------------------------------------------

    fun start(sport: Sport) {
        if (session != null || finished != null) return
        val uid = userId() ?: return
        val dao = databases.forUser(uid).activities()
        val now = System.currentTimeMillis()
        val row = ActivityEntity(
            id = UUID.randomUUID().toString(),
            sport = sport.key,
            status = ActivityStatus.RECORDING,
            startTime = now,
            zoneId = ZoneId.systemDefault().id,
            useBarometer = sensors.hasBarometer,
            updatedAt = now,
        )
        val s = Session(dao, row, RecordingEngine(sport, now, sensors.hasBarometer), stepOffset = 0, seq = 0)
        scope.launch(db) { dao.upsert(row) }
        begin(s)
    }

    fun pause() = onMain {
        val s = session ?: return@onMain
        val t = s.now()
        if (s.engine.manualPaused) return@onMain
        s.engine.pause(t)
        s.pauses += PauseInterval(t, null)
        publish(s, routeChanged = false)
        flush(s)
        notifications.update(s.sport, s.engine.stats())
    }

    fun resume() = onMain {
        val s = session ?: return@onMain
        val t = s.now()
        if (!s.engine.manualPaused) return@onMain
        s.engine.resume(t)
        closePause(s, t)
        publish(s, routeChanged = false)
        flush(s)
        notifications.update(s.sport, s.engine.stats())
    }

    /** Ends the recording and shows the summary; the activity is kept as "recording" until saved. */
    fun finish() = onMain {
        val s = session ?: return@onMain
        val t = s.now()
        s.engine.tick(t)
        closePause(s, t)
        end(s)
        val stats = s.engine.stats()
        val calories = estimateCalories(s.sport, weightKg(), stats.movingMs, stats.distanceM)
        s.row = s.row.withStats(stats, t).copy(endTime = t, calories = calories, pauses = s.pauses.toList())
        flush(s)
        finished = Finished(s.dao, s.row)
        _state.value = RecordingState.Finished(s.row.id, s.sport, s.row.startTime, stats, s.route.snapshot(), calories)
    }

    fun save(title: String, note: String) = onMain {
        val f = finished ?: return@onMain
        finished = null
        val now = System.currentTimeMillis()
        val row = f.row.copy(status = ActivityStatus.SAVED, title = title.trim(), note = note.trim(), pauses = emptyList(), updatedAt = now, dirty = true)
        scope.launch(db) {
            f.dao.upsert(row)
            attempt { onSaved(row) }
        }
        _state.value = RecordingState.Idle
    }

    fun discard() = onMain {
        val f = finished ?: return@onMain
        finished = null
        scope.launch(db) { f.dao.delete(f.row.id) }
        _state.value = RecordingState.Idle
    }

    // ---- After the app was killed (SPEC §5.1) ---------------------------------------------------

    /** A recording that did not end normally, if any and if nothing is being recorded now. */
    suspend fun unfinished(): ActivityEntity? {
        if (_state.value != RecordingState.Idle) return null
        val uid = userId() ?: return null
        return withContext(db) { databases.forUser(uid).activities().unfinished() }
    }

    /** Continues an unfinished recording; the time the app was gone counts as a pause. */
    suspend fun continueUnfinished(row: ActivityEntity) {
        val (dao, engine, points) = rebuild(row) ?: return
        withContext(main) {
            if (session != null || finished != null) return@withContext
            val stepsSoFar = engine.stats().steps ?: 0
            val s = Session(dao, row, engine, stepOffset = stepsSoFar, seq = points.size)
            val now = s.now()
            if (!engine.manualPaused) {
                engine.pause(row.updatedAt)
                s.pauses += PauseInterval(row.updatedAt, null)
                engine.resume(now)
                closePause(s, now)
            }
            s.route.update(engine.points)
            begin(s)
        }
    }

    /** Ends an unfinished recording where it was last stored and shows its summary. */
    suspend fun finishUnfinished(row: ActivityEntity) {
        val (dao, engine, _) = rebuild(row) ?: return
        withContext(main) {
            if (session != null || finished != null) return@withContext
            val end = row.updatedAt
            val pauses = row.pauses.map { if (it.end == null) it.copy(end = end) else it }
            val stats = engine.stats()
            val sport = Sport.fromKey(row.sport) ?: Sport.RUN
            val calories = estimateCalories(sport, weightKg(), stats.movingMs, stats.distanceM)
            val done = row.withStats(stats, end).copy(endTime = end, calories = calories, pauses = pauses)
            scope.launch(db) { dao.upsert(done) }
            finished = Finished(dao, done)
            val route = RouteBuilder().apply { update(engine.points) }.snapshot()
            _state.value = RecordingState.Finished(row.id, sport, row.startTime, stats, route, calories)
        }
    }

    suspend fun discardUnfinished(row: ActivityEntity) {
        val uid = userId() ?: return
        withContext(db) { databases.forUser(uid).activities().delete(row.id) }
    }

    private suspend fun rebuild(row: ActivityEntity): Triple<ActivityDao, RecordingEngine, List<TrackPoint>>? {
        val uid = userId() ?: return null
        val dao = databases.forUser(uid).activities()
        val points = withContext(db) { dao.points(row.id).map { it.toTrackPoint() } }
        val sport = Sport.fromKey(row.sport) ?: return null
        val until = maxOf(row.updatedAt, points.lastOrNull()?.sample?.time ?: row.startTime)
        val engine = RecordingEngine.replay(sport, row.startTime, row.useBarometer, points, row.pauses, until)
        return Triple(dao, engine, points)
    }

    // ---- Running ----------------------------------------------------------------------------------

    private fun begin(s: Session) {
        session = s
        publish(s, routeChanged = true)
        ContextCompat.startForegroundService(app, Intent(app, TrackingService::class.java))
        sensors.start(countSteps = s.sport.rules.countSteps)
        if (s.position == null) {
            locations.lastKnown { last ->
                if (session === s && s.position == null) {
                    s.position = LatLon(last.latitude, last.longitude)
                    publish(s, routeChanged = false)
                }
            }
        }
        s.jobs += scope.launch(Dispatchers.Default) {
            // In order: altitude conversion may block, the engine runs on the main thread.
            locations.updates(s.sport.rules.gpsIntervalMs).collect { location ->
                val altitude = locations.seaLevelAltitude(location)
                withContext(main) { onLocation(s, location, altitude) }
            }
        }
        s.jobs += scope.launch(main) {
            var second = 0
            while (isActive) {
                delay(1_000)
                second++
                s.engine.tick(s.now())
                publish(s, routeChanged = second % 3 == 0 && s.route.update(s.engine.points))
                if (second % 5 == 0) notifications.update(s.sport, s.engine.stats())
                if (second % FLUSH_SECONDS == 0) flush(s)
            }
        }
    }

    private fun onLocation(s: Session, location: Location, altitude: Double?) {
        if (session !== s) return
        if (!location.isFresh()) return
        s.lastFixElapsed = SystemClock.elapsedRealtime()
        s.lastFixAccuracy = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE
        s.position = LatLon(location.latitude, location.longitude)
        val steps = sensors.stepsSinceBoot?.let { total ->
            val baseline = s.stepBaseline ?: total.also { s.stepBaseline = it }
            s.stepOffset + (total - baseline)
        }
        val sample = Sample(
            time = s.timeOf(location),
            lat = location.latitude,
            lon = location.longitude,
            accuracyM = s.lastFixAccuracy,
            speedMps = if (location.hasSpeed()) location.speed else null,
            gpsAltM = altitude,
            baroAltM = sensors.barometricAltitude.takeIf { s.row.useBarometer },
            steps = steps,
        )
        if (s.engine.onSample(sample)) {
            s.pending += TrackPointEntity.from(s.row.id, s.seq++, s.engine.points.last())
        }
    }

    private fun end(s: Session) {
        s.jobs.forEach { it.cancel() }
        sensors.stop()
        session = null
        app.stopService(Intent(app, TrackingService::class.java))
    }

    private fun closePause(s: Session, time: Long) {
        val last = s.pauses.lastOrNull() ?: return
        if (last.end == null) s.pauses[s.pauses.lastIndex] = last.copy(end = time)
    }

    private fun publish(s: Session, routeChanged: Boolean) {
        val previous = _state.value as? RecordingState.Active
        val route = if (routeChanged || previous == null) s.route.also { it.update(s.engine.points) }.snapshot() else previous.route
        _state.value = RecordingState.Active(
            activityId = s.row.id,
            sport = s.sport,
            startTime = s.row.startTime,
            stats = s.engine.stats(),
            route = route,
            position = s.position,
            gps = gpsSignal(s.lastFixElapsed, s.lastFixAccuracy, s.sport.rules.gpsIntervalMs),
        )
    }

    /** Writes the new points and the running totals, so a killed app loses at most a few seconds. */
    private fun flush(s: Session) {
        val points = s.pending.toList()
        s.pending.clear()
        val now = s.now()
        s.row = s.row.withStats(s.engine.stats(), now).copy(pauses = s.pauses.toList())
        val row = s.row
        scope.launch(db) {
            if (points.isNotEmpty()) s.dao.insertPoints(points)
            s.dao.upsert(row)
        }
    }

    private fun onMain(block: () -> Unit) {
        scope.launch(main) { block() }
    }

    /** The route for drawing: one list per piece, points at least 5 m apart. */
    private class RouteBuilder {
        private val segments = mutableListOf<MutableList<LatLon>>()
        private var processed = 0
        private var lastSegment = -1

        fun update(points: List<TrackPoint>): Boolean {
            var changed = false
            while (processed < points.size) {
                val p = points[processed++]
                val here = LatLon(p.sample.lat, p.sample.lon)
                if (p.segment != lastSegment) {
                    segments += mutableListOf(here)
                    lastSegment = p.segment
                    changed = true
                } else if (distanceM(segments.last().last(), here) >= MIN_DRAW_STEP_M) {
                    segments.last() += here
                    changed = true
                }
            }
            return changed
        }

        fun snapshot(): List<List<LatLon>> = segments.map { it.toList() }
    }

    private companion object {
        const val FLUSH_SECONDS = 10
        const val MIN_DRAW_STEP_M = 5.0
    }
}

/** The stored totals of a recording. */
fun ActivityEntity.withStats(stats: RecordingStats, now: Long) = copy(
    elapsedMs = stats.elapsedMs,
    activeMs = stats.activeMs,
    movingMs = stats.movingMs,
    distanceM = stats.distanceM,
    ascentM = stats.ascentM,
    descentM = stats.descentM,
    minAltM = stats.minAltM,
    maxAltM = stats.maxAltM,
    avgSpeed = stats.avgSpeed,
    maxSpeed = stats.maxSpeed,
    steps = stats.steps,
    avgCadence = stats.avgCadence,
    splits = stats.splits,
    updatedAt = now,
)

/** The stored totals back as stats, for the cards of the detail screen. */
fun ActivityEntity.toStats() = RecordingStats(
    distanceM = distanceM,
    elapsedMs = elapsedMs,
    activeMs = activeMs,
    movingMs = movingMs,
    avgSpeed = avgSpeed,
    maxSpeed = maxSpeed,
    ascentM = ascentM,
    descentM = descentM,
    minAltM = minAltM,
    maxAltM = maxAltM,
    steps = steps,
    avgCadence = avgCadence,
    splits = splits,
)
