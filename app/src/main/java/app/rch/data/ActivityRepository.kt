package app.rch.data

import android.app.Application
import android.location.Address
import android.location.Geocoder
import android.os.Build
import app.rch.AppLocale
import app.rch.data.local.ActivityDao
import app.rch.data.local.ActivityEntity
import app.rch.data.local.LocalDatabases
import app.rch.data.local.SyncValue
import app.rch.data.local.TrackPointEntity
import app.rch.domain.LatLon
import app.rch.domain.Polyline
import app.rch.domain.Sport
import app.rch.domain.TrackCodec
import app.rch.domain.TrackPoint
import app.rch.domain.routeOf
import app.rch.importer.Existing
import app.rch.importer.Imported
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.coroutines.resume

/**
 * The signed-in user's activities (SPEC §11). Room is what the screens read. Every change goes to
 * Room and at once to Firestore, which keeps it on the phone until it can be sent; the download at
 * start brings what other phones changed. Of two changes to one activity the later one wins.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActivityRepository(
    private val app: Application,
    private val auth: AuthRepository,
    private val databases: LocalDatabases,
    private val scope: CoroutineScope,
) {
    // Not cached: after a sign-out Firestore hands out a fresh instance.
    private val firestore: FirebaseFirestore get() = Firebase.firestore
    private val syncLock = Mutex()

    private val _syncing = MutableStateFlow(false)

    /** True while the download runs (pull to refresh). */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val currentUser: Flow<String?> = auth.account.map { (it as? Account.SignedIn)?.userId }.distinctUntilChanged()

    /** Saved activities, newest first, without deleted ones. */
    val activities: Flow<List<ActivityEntity>> =
        currentUser.flatMapLatest { uid -> if (uid == null) flowOf(emptyList()) else dao(uid).saved() }

    fun observe(id: String): Flow<ActivityEntity?> =
        currentUser.flatMapLatest { uid -> if (uid == null) flowOf(null) else dao(uid).observe(id) }

    private fun dao(uid: String): ActivityDao = databases.forUser(uid).activities()

    /** The DAO only while [uid] is still signed in, so a late callback never recreates a deleted database. */
    private fun daoIfSignedIn(uid: String): ActivityDao? = if (auth.userId == uid) dao(uid) else null

    private fun collection(uid: String, name: String): CollectionReference =
        firestore.collection(USERS).document(uid).collection(name)

    // ---- Changes ---------------------------------------------------------------------------------

    /** After Save on the summary: the route for small maps, then off to the server with the track. */
    suspend fun saveRecorded(row: ActivityEntity) {
        val uid = auth.userId ?: return
        val dao = dao(uid)
        val points = dao.points(row.id).map { it.toTrackPoint() }
        val saved = withContext(Dispatchers.Default) { row.copy(route = routeOf(points)) }
            .copy(dirty = true, trackDirty = points.isNotEmpty())
        dao.upsert(saved)
        push(uid, saved)
        if (points.isNotEmpty()) pushTrack(uid, saved.id, points)
        scope.launch { attempt { fillPlaces(uid) } }
    }

    suspend fun edit(id: String, title: String, note: String, sport: Sport) {
        val uid = auth.userId ?: return
        val dao = dao(uid)
        val row = dao.get(id) ?: return
        val changed = row.copy(
            title = title.trim().take(ActivityDocs.TITLE_MAX),
            note = note.trim().take(ActivityDocs.NOTE_MAX),
            sport = sport.key,
            updatedAt = System.currentTimeMillis(),
            dirty = true,
        )
        dao.upsert(changed)
        push(uid, changed)
    }

    /**
     * Marks the activity deleted, so other phones learn of it, and removes its track at once,
     * here and on the server (SPEC §11).
     */
    suspend fun delete(id: String) {
        val uid = auth.userId ?: return
        val dao = dao(uid)
        val row = dao.get(id) ?: return
        val now = System.currentTimeMillis()
        val deleted = row.copy(deletedAt = now, updatedAt = now, dirty = true, trackDirty = false)
        dao.upsert(deleted)
        dao.deletePoints(id)
        push(uid, deleted)
        val tracks = collection(uid, ActivityDocs.TRACKS)
        // A track has at most MAX_PARTS parts; deleting a part that is not there costs nothing.
        firestore.batch().apply { repeat(MAX_PARTS) { delete(tracks.document("${id}_$it")) } }.commit()
    }

    // ---- Import ----------------------------------------------------------------------------------

    /**
     * Before an import (SPEC §10.1): first what changed on the server, so the duplicate check also
     * sees activities from another phone; offline, what this phone has.
     */
    suspend fun existingForImport(uid: String): List<Existing> {
        val dao = daoIfSignedIn(uid) ?: return emptyList()
        syncLock.withLock { attempt { download(uid, dao) } }
        return daoIfSignedIn(uid)?.forDuplicates().orEmpty()
    }

    /** Keeps imported activities on the phone; [sendImported] sends them. False once [uid] signed out. */
    suspend fun saveImported(uid: String, items: List<Imported>): Boolean {
        val dao = daoIfSignedIn(uid) ?: return false
        val points = withContext(Dispatchers.Default) {
            items.flatMap { item -> item.points.mapIndexed { i, p -> TrackPointEntity.from(item.activity.id, i, p) } }
        }
        dao.insertImported(items.map { it.activity }, points)
        return true
    }

    /** After an import: everything to the server, then place names for the newest few. */
    suspend fun sendImported(uid: String) {
        val dao = daoIfSignedIn(uid) ?: return
        syncLock.withLock { attempt { sendUnsent(uid, dao) } }
        scope.launch { attempt { fillPlaces(uid) } }
    }

    // ---- Track -----------------------------------------------------------------------------------

    /**
     * The full track: from the phone, or downloaded once and kept (a new phone gets activities
     * without tracks first). Throws when it has to be downloaded and there is no internet.
     */
    suspend fun track(id: String): List<TrackPoint> {
        val uid = auth.userId ?: return emptyList()
        val dao = dao(uid)
        val local = dao.points(id)
        if (local.isNotEmpty()) return local.map { it.toTrackPoint() }
        // Without a route there was no track to send (indoor, or imported without a file).
        if (dao.get(id)?.route.isNullOrEmpty()) return emptyList()
        val tracks = collection(uid, ActivityDocs.TRACKS)
        val first = tracks.document("${id}_0").get().await()
        if (!first.exists()) return emptyList()
        val parts = (first.getLong("parts") ?: 1).toInt().coerceIn(1, MAX_PARTS)
        val blobs = listOf(first.getBlob("data")) + (1 until parts).map { tracks.document("${id}_$it").get().await().getBlob("data") }
        if (blobs.any { it == null }) return emptyList()
        val points = withContext(Dispatchers.Default) { TrackCodec.decode(TrackCodec.join(blobs.map { it!!.toBytes() })) }
        if (dao.get(id) != null && !dao.hasPoints(id)) {
            dao.insertPoints(points.mapIndexed { i, p -> TrackPointEntity.from(id, i, p) })
        }
        return points
    }

    // ---- Sending ---------------------------------------------------------------------------------

    /** A write on its way, and what to note in Room once the server has it. */
    private class Sending(val task: Task<*>, val confirm: suspend (ActivityDao) -> Unit)

    private fun push(uid: String, row: ActivityEntity): Sending {
        val data = ActivityDocs.fields(row) + (ActivityDocs.UPDATED to FieldValue.serverTimestamp())
        val task = collection(uid, ActivityDocs.ACTIVITIES).document(row.id).set(data)
        return Sending(task) { it.markSent(row.id, row.updatedAt) }.also(::confirmLater)
    }

    private suspend fun pushTrack(uid: String, id: String, points: List<TrackPoint>): Sending? {
        val parts = withContext(Dispatchers.Default) { TrackCodec.split(TrackCodec.encode(points)) }
        if (parts.size > MAX_PARTS) {
            // Over 18 MB: not a real recording. Keep it on the phone only.
            daoIfSignedIn(uid)?.markTrackSent(id)
            return null
        }
        val tracks = collection(uid, ActivityDocs.TRACKS)
        val writes = parts.mapIndexed { i, bytes ->
            tracks.document("${id}_$i").set(
                mapOf(
                    "activityId" to id,
                    "part" to i.toLong(),
                    "parts" to parts.size.toLong(),
                    "format" to TrackCodec.FORMAT.toLong(),
                    "data" to Blob.fromBytes(bytes),
                    ActivityDocs.UPDATED to FieldValue.serverTimestamp(),
                ),
            )
        }
        return Sending(Tasks.whenAll(writes)) { it.markTrackSent(id) }.also(::confirmLater)
    }

    /** Notes the write in Room whenever the server confirms it, maybe after the app restarts offline. */
    private fun confirmLater(sending: Sending) {
        val uid = auth.userId ?: return
        sending.task.addOnSuccessListener {
            scope.launch { attempt { daoIfSignedIn(uid)?.let { sending.confirm(it) } } }
        }
    }

    /**
     * Before sign-out (SPEC §11): sends what is waiting and gives it a few seconds. Returns how many
     * activities the server has not confirmed. A write the server refused also counts, which is why
     * this waits for each write and not for Firestore's queue, which empties either way.
     */
    suspend fun sendBeforeSignOut(): Int {
        val uid = auth.userId ?: return 0
        val dao = dao(uid)
        val sending = attempt { sendUnsent(uid, dao) }.getOrDefault(emptyList())
        withTimeoutOrNull(SIGN_OUT_WAIT_MS) {
            for (s in sending) attempt { s.task.await() }.onSuccess { attempt { s.confirm(dao) } }
        }
        return dao.unsentCount()
    }

    private suspend fun sendUnsent(uid: String, dao: ActivityDao): List<Sending> {
        val sending = mutableListOf<Sending>()
        for (row in dao.unsent()) {
            var current = row
            if (row.trackDirty) {
                val points = dao.points(row.id).map { it.toTrackPoint() }
                if (points.isEmpty()) {
                    dao.markTrackSent(row.id)
                } else {
                    if (row.route.isEmpty()) {
                        // Recorded before routes were kept: add one, the change time stays.
                        current = row.copy(route = withContext(Dispatchers.Default) { routeOf(points) }, dirty = true)
                        dao.upsert(current)
                    }
                    pushTrack(uid, row.id, points)?.let(sending::add)
                }
            }
            if (current.dirty) sending += push(uid, current)
        }
        return sending
    }

    // ---- Sync --------------------------------------------------------------------------------------

    /**
     * At start and after sign-in, and on pull to refresh: send what is waiting, download what
     * changed on the server since last time, then look up missing place names. Offline, the
     * download fails quietly and waits for the next time.
     */
    suspend fun sync() {
        val uid = auth.userId ?: return
        if (!syncLock.tryLock()) return
        _syncing.value = true
        try {
            val dao = dao(uid)
            attempt { sendUnsent(uid, dao) }
            attempt { download(uid, dao) }
            attempt { fillPlaces(uid) }
        } finally {
            _syncing.value = false
            syncLock.unlock()
        }
    }

    private suspend fun download(uid: String, dao: ActivityDao) {
        // The server time of the newest change seen, in nanoseconds, so no change is skipped or repeated.
        var since = dao.syncValue(LAST_DOWNLOAD) ?: 0L
        while (true) {
            val page = collection(uid, ActivityDocs.ACTIVITIES)
                .whereGreaterThan(ActivityDocs.UPDATED, Timestamp(since / NANOS, (since % NANOS).toInt()))
                .orderBy(ActivityDocs.UPDATED)
                .limit(PAGE)
                .get(Source.SERVER)
                .await()
            if (page.isEmpty) break
            for (doc in page.documents) {
                val stamp = doc.getTimestamp(ActivityDocs.UPDATED)
                if (stamp != null) since = maxOf(since, stamp.seconds * NANOS + stamp.nanoseconds)
                val remote = ActivityDocs.fromFields(doc.data ?: continue) ?: continue
                if (daoIfSignedIn(uid) == null) return
                val local = dao.get(remote.id)
                // A change made here and not sent yet wins if it is the later one.
                if (local != null && local.dirty && local.updatedAt > remote.updatedAt) continue
                dao.upsert(remote.copy(trackDirty = remote.deletedAt == null && local?.trackDirty == true))
                if (remote.deletedAt != null) dao.deletePoints(remote.id)
            }
            dao.setSyncValue(SyncValue(LAST_DOWNLOAD, since))
            if (page.size() < PAGE) break
        }
    }

    // ---- Place names -------------------------------------------------------------------------------

    /** The town where an activity started (SPEC §6), a few at a time; failures are tried next time. */
    private suspend fun fillPlaces(uid: String) {
        if (!Geocoder.isPresent()) return
        val dao = daoIfSignedIn(uid) ?: return
        for (row in dao.withoutPlace(PLACES_PER_SYNC)) {
            val start = Polyline.decode(row.route).firstOrNull() ?: continue
            val place = placeName(start) ?: return
            val current = daoIfSignedIn(uid)?.get(row.id) ?: return
            if (current.place != null || current.deletedAt != null) continue
            val changed = current.copy(place = place.take(ActivityDocs.PLACE_MAX), updatedAt = System.currentTimeMillis(), dirty = true)
            dao.upsert(changed)
            push(uid, changed)
        }
    }

    /** The place's name in the app language; empty if there is none, null if the lookup failed. */
    private suspend fun placeName(at: LatLon): String? {
        val locale = AppLocale.wrap(app).resources.configuration.locales[0]
        val geocoder = Geocoder(app, locale)
        val address: Address? = if (Build.VERSION.SDK_INT >= 33) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(at.lat, at.lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        cont.resume(addresses.firstOrNull() ?: NOTHING)
                    }

                    override fun onError(errorMessage: String?) {
                        cont.resume(null)
                    }
                })
            }
        } else {
            withContext(Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(at.lat, at.lon, 1)?.firstOrNull() ?: NOTHING
                } catch (_: IOException) {
                    null
                }
            }
        }
        if (address == null) return null
        if (address === NOTHING) return ""
        return address.locality ?: address.subAdminArea ?: address.adminArea ?: address.countryName ?: ""
    }

    private companion object {
        const val USERS = "users"
        const val LAST_DOWNLOAD = "lastDownload"
        const val NANOS = 1_000_000_000L
        const val PAGE = 300L
        const val PLACES_PER_SYNC = 10
        const val SIGN_OUT_WAIT_MS = 5_000L

        /** Same limit as firestore.rules: 20 parts of 900 KB. */
        const val MAX_PARTS = 20

        /** A lookup that worked and found nothing. */
        val NOTHING = Address(java.util.Locale.ROOT)
    }
}
