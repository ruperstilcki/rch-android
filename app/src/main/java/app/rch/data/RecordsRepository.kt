package app.rch.data

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.core.content.edit
import app.rch.data.local.EffortsEntity
import app.rch.data.local.LocalDatabases
import app.rch.domain.BestEfforts
import app.rch.domain.Medal
import app.rch.domain.MedalBoard
import app.rch.domain.Medals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * Records and medals (SPEC §8), computed on the phone. Each activity's fastest stretches are
 * measured once from its track and kept in Room; the board is computed again from the activities
 * whenever they change, so an import of old history brings old medals with their real dates.
 *
 * A new phone gets activities without tracks (SPEC §11): their tracks are downloaded here, on
 * Wi-Fi only, and kept like the ones opened in the details.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class RecordsRepository(
    private val app: Application,
    private val auth: AuthRepository,
    private val databases: LocalDatabases,
    private val activities: ActivityRepository,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    private val currentUser: Flow<String?> = auth.account.map { (it as? Account.SignedIn)?.userId }.distinctUntilChanged()

    private val _measuring = MutableStateFlow(0)

    /** How many activities still wait for their efforts (records may change when they are done). */
    val measuring: StateFlow<Int> = _measuring.asStateFlow()

    /** Efforts by activity id. */
    val efforts: Flow<Map<String, Map<Int, Long>>> = currentUser.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyMap()) else databases.forUser(uid).activities().efforts()
            .map { rows -> rows.associate { it.activityId to BestEfforts.decode(it.efforts) } }
    }

    /** The medal board for today, again whenever an activity or an effort changes. */
    val board: StateFlow<MedalBoard?> = combine(activities.activities, efforts) { list, efforts -> list to efforts }
        .debounce(150)
        .map { (list, efforts) ->
            val zone = ZoneId.systemDefault()
            Medals.board(Medals.prepare(list, efforts, zone), LocalDate.now(zone))
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    private var started = false

    /** Measures new activities whenever the list changes; once per process. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            activities.activities.map { list -> list.size to list.firstOrNull()?.updatedAt }
                .distinctUntilChanged()
                .debounce(1_500)
                .conflate()
                .collect { attempt { measure() } }
        }
    }

    /** Measures the efforts of activities that have none yet (or of an older [BestEfforts.VERSION]). */
    suspend fun measure(): Unit = lock.withLock {
        val uid = auth.userId ?: return
        val dao = databases.forUser(uid).activities()
        val todo = dao.withoutEfforts(BestEfforts.VERSION)
        _measuring.value = todo.size
        try {
            for ((i, item) in todo.withIndex()) {
                if (auth.userId != uid) return
                if (!item.hasRoute) {
                    // Without a route there is no track (entered by hand in Strava, or indoors).
                    dao.upsertEfforts(EffortsEntity(item.id, BestEfforts.VERSION, ""))
                } else {
                    var points = dao.points(item.id).map { it.toTrackPoint() }
                    if (points.isEmpty()) {
                        if (!onWifi()) continue
                        points = attempt { activities.track(item.id) }.getOrNull() ?: continue
                        if (points.isEmpty()) {
                            dao.upsertEfforts(EffortsEntity(item.id, BestEfforts.VERSION, ""))
                            continue
                        }
                    }
                    val efforts = withContext(Dispatchers.Default) { BestEfforts.compute(points, item.distanceM) }
                    dao.upsertEfforts(EffortsEntity(item.id, BestEfforts.VERSION, BestEfforts.encode(efforts)))
                }
                _measuring.value = todo.size - i - 1
            }
        } finally {
            _measuring.value = dao.withoutEfforts(BestEfforts.VERSION).size
        }
    }

    private fun onWifi(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }

    // ---- New medals (SPEC §8.2: a short animation after an activity that earns one) -------------

    private val seenPrefs = app.getSharedPreferences(SEEN_FILE, Context.MODE_PRIVATE)
    private val _celebrate = MutableStateFlow<List<Medal>>(emptyList())

    /** Medals to celebrate now; the app shows them and calls [celebrated]. */
    val celebrate: StateFlow<List<Medal>> = _celebrate.asStateFlow()

    fun celebrated() {
        _celebrate.value = emptyList()
    }

    init {
        scope.launch {
            combine(board, currentUser) { b, uid -> b to uid }.collect { (b, uid) ->
                if (b != null && uid != null) checkNew(uid, b)
            }
        }
    }

    /**
     * The first board of an account only marks everything as seen, and so does a big import:
     * only a few medals from activities of the last days are celebrated.
     */
    private fun checkNew(uid: String, board: MedalBoard) {
        val key = "seen_$uid"
        val earned = board.all.filter { it.isEarned }
        val keys = earned.mapNotNull { it.seenKey }.toSet()
        val seen = seenPrefs.getStringSet(key, null)
        if (seen == null) {
            seenPrefs.edit { putStringSet(key, keys) }
            return
        }
        val fresh = earned.filter { it.seenKey !in seen }
        if (fresh.isEmpty()) return
        seenPrefs.edit { putStringSet(key, seen + keys) }
        val recent = System.currentTimeMillis() - RECENT_MS
        val show = fresh.filter { (it.earned?.startTime ?: 0) >= recent }
        if (show.isNotEmpty() && show.size <= MAX_CELEBRATED) _celebrate.value = _celebrate.value + show
    }

    private companion object {
        const val SEEN_FILE = "medals"
        const val RECENT_MS = 3L * 24 * 60 * 60 * 1000
        const val MAX_CELEBRATED = 6
    }
}
