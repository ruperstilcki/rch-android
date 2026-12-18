package app.rch.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import app.rch.domain.PauseInterval
import app.rch.domain.Sample
import app.rch.domain.Split
import app.rch.domain.TrackPoint
import app.rch.importer.Existing
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

/** Status of a row in [ActivityEntity]. */
object ActivityStatus {
    /** Being recorded, or recorded and not yet saved on the summary screen. */
    const val RECORDING = "recording"
    const val SAVED = "saved"
}

/**
 * One activity (SPEC §11), the same fields as in Firestore ([app.rch.data.ActivityDocs]).
 * [updatedAt] is the phone's time of the last change, which decides between two changes; [dirty]
 * and [trackDirty] mark what is not on the server yet. [place] is null until looked up and empty
 * when nothing was found.
 */
@Entity(tableName = "activities")
data class ActivityEntity(
    @PrimaryKey val id: String,
    val sport: String,
    val status: String,
    val startTime: Long,
    val zoneId: String,
    val endTime: Long? = null,
    val elapsedMs: Long = 0,
    val activeMs: Long = 0,
    val movingMs: Long = 0,
    val distanceM: Double = 0.0,
    val ascentM: Double = 0.0,
    val descentM: Double = 0.0,
    val minAltM: Double? = null,
    val maxAltM: Double? = null,
    val avgSpeed: Double? = null,
    val maxSpeed: Double? = null,
    val steps: Int? = null,
    val avgCadence: Double? = null,
    val calories: Double? = null,
    val title: String = "",
    val note: String = "",
    val place: String? = null,
    val source: String = SOURCE_RECORDED,
    val sourceId: String? = null,
    val splits: List<Split> = emptyList(),
    /** Manual pauses, kept while recording so the activity can be rebuilt after the app was killed. */
    val pauses: List<PauseInterval> = emptyList(),
    val useBarometer: Boolean = false,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val dirty: Boolean = true,
    /** The route thinned for small maps, as an encoded polyline ([app.rch.domain.Polyline]). */
    @ColumnInfo(defaultValue = "") val route: String = "",
    @ColumnInfo(defaultValue = "0") val trackDirty: Boolean = false,
) {
    companion object {
        const val SOURCE_RECORDED = "recorded"
        const val SOURCE_STRAVA = "strava"
        const val SOURCE_FILE = "file"
    }
}

/** One kept GPS fix of an activity, in order ([seq]). */
@Entity(
    tableName = "track_points",
    primaryKeys = ["activityId", "seq"],
    foreignKeys = [ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
)
data class TrackPointEntity(
    val activityId: String,
    val seq: Int,
    val time: Long,
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val speed: Float?,
    @ColumnInfo(name = "gpsAlt") val gpsAltM: Double?,
    @ColumnInfo(name = "baroAlt") val baroAltM: Double?,
    val steps: Int?,
    val segment: Int,
) {
    fun toTrackPoint() = TrackPoint(Sample(time, lat, lon, accuracy, speed, gpsAltM, baroAltM, steps), segment)

    companion object {
        fun from(activityId: String, seq: Int, point: TrackPoint) = with(point.sample) {
            TrackPointEntity(activityId, seq, time, lat, lon, accuracyM, speedMps, gpsAltM, baroAltM, steps, point.segment)
        }
    }
}

/**
 * The fastest stretches of one activity (SPEC §8.1), measured once from its track and kept on the
 * phone only: records and medals come from these, so they never need every track at once.
 * [efforts] is [app.rch.domain.BestEfforts.encode]d; empty when there is no track to measure.
 */
@Entity(
    tableName = "efforts",
    foreignKeys = [ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
)
data class EffortsEntity(@PrimaryKey val activityId: String, val version: Int, val efforts: String)

/** An activity whose efforts are still to be measured. */
data class EffortsTodo(val id: String, val distanceM: Double, val hasRoute: Boolean)

/** Small values of the sync, such as the server time of the last download. */
@Entity(tableName = "sync_state")
data class SyncValue(@PrimaryKey val key: String, val value: Long)

@Dao
interface ActivityDao {
    @Upsert
    suspend fun upsert(activity: ActivityEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<TrackPointEntity>)

    @Query("SELECT * FROM activities WHERE id = :id")
    suspend fun get(id: String): ActivityEntity?

    /** The activity left from a recording that did not end normally, if any. */
    @Query("SELECT * FROM activities WHERE status = '${ActivityStatus.RECORDING}' ORDER BY startTime DESC LIMIT 1")
    suspend fun unfinished(): ActivityEntity?

    @Query("SELECT * FROM track_points WHERE activityId = :id ORDER BY seq")
    suspend fun points(id: String): List<TrackPointEntity>

    @Query("DELETE FROM activities WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM activities WHERE status = '${ActivityStatus.SAVED}' AND deletedAt IS NULL ORDER BY startTime DESC")
    fun saved(): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activities WHERE id = :id")
    fun observe(id: String): Flow<ActivityEntity?>

    @Query("SELECT * FROM activities WHERE status = '${ActivityStatus.SAVED}' AND (dirty = 1 OR trackDirty = 1)")
    suspend fun unsent(): List<ActivityEntity>

    @Query("SELECT COUNT(*) FROM activities WHERE status = '${ActivityStatus.SAVED}' AND (dirty = 1 OR trackDirty = 1)")
    suspend fun unsentCount(): Int

    /** Sent, unless it changed again in the meantime. */
    @Query("UPDATE activities SET dirty = 0 WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun markSent(id: String, updatedAt: Long)

    @Query("UPDATE activities SET trackDirty = 0 WHERE id = :id")
    suspend fun markTrackSent(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM track_points WHERE activityId = :id)")
    suspend fun hasPoints(id: String): Boolean

    @Query("DELETE FROM track_points WHERE activityId = :id")
    suspend fun deletePoints(id: String)

    @Query(
        "SELECT * FROM activities WHERE status = '${ActivityStatus.SAVED}' AND deletedAt IS NULL " +
            "AND place IS NULL AND route != '' ORDER BY startTime DESC LIMIT :limit",
    )
    suspend fun withoutPlace(limit: Int): List<ActivityEntity>

    @Query("SELECT value FROM sync_state WHERE `key` = :key")
    suspend fun syncValue(key: String): Long?

    @Upsert
    suspend fun setSyncValue(value: SyncValue)

    /** What the duplicate check of an import compares (SPEC §10.1). */
    @Query("SELECT sport, startTime, distanceM, source, sourceId FROM activities WHERE status = '${ActivityStatus.SAVED}' AND deletedAt IS NULL")
    suspend fun forDuplicates(): List<Existing>

    @Upsert
    suspend fun upsertAll(activities: List<ActivityEntity>)

    @Query("SELECT * FROM efforts")
    fun efforts(): Flow<List<EffortsEntity>>

    @Upsert
    suspend fun upsertEfforts(efforts: EffortsEntity)

    /** Saved activities without efforts of the current [version], newest first. */
    @Query(
        "SELECT a.id AS id, a.distanceM AS distanceM, (a.route != '') AS hasRoute FROM activities a " +
            "LEFT JOIN efforts e ON e.activityId = a.id " +
            "WHERE a.status = '${ActivityStatus.SAVED}' AND a.deletedAt IS NULL AND (e.activityId IS NULL OR e.version < :version) " +
            "ORDER BY a.startTime DESC",
    )
    suspend fun withoutEfforts(version: Int): List<EffortsTodo>

    /** A batch of imported activities with their tracks, all or nothing. */
    @Transaction
    suspend fun insertImported(activities: List<ActivityEntity>, points: List<TrackPointEntity>) {
        upsertAll(activities)
        insertPoints(points)
    }
}

class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter fun splitsToJson(value: List<Split>): String = json.encodeToString(value)
    @TypeConverter fun splitsFromJson(value: String): List<Split> = json.decodeFromString(value)
    @TypeConverter fun pausesToJson(value: List<PauseInterval>): String = json.encodeToString(value)
    @TypeConverter fun pausesFromJson(value: String): List<PauseInterval> = json.decodeFromString(value)
}

@Database(
    entities = [ActivityEntity::class, TrackPointEntity::class, SyncValue::class, EffortsEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = RchDatabase.AddSync::class),
        // Phase 6: the efforts of every activity, measured again from the tracks.
        AutoMigration(from = 2, to = 3),
    ],
)
@TypeConverters(Converters::class)
abstract class RchDatabase : RoomDatabase() {
    abstract fun activities(): ActivityDao

    /** Phase 3: activities saved before there was a sync still have to send their tracks. */
    class AddSync : AutoMigrationSpec {
        override fun onPostMigrate(connection: SQLiteConnection) {
            connection.execSQL(
                "UPDATE activities SET trackDirty = 1 WHERE status = '${ActivityStatus.SAVED}' " +
                    "AND id IN (SELECT DISTINCT activityId FROM track_points)",
            )
        }
    }
}

/**
 * One database file per signed-in user (`rch-<uid>.db`), so two accounts on one phone never mix.
 */
class LocalDatabases(private val context: Context) {
    private val open = mutableMapOf<String, RchDatabase>()

    @Synchronized
    fun forUser(uid: String): RchDatabase = open.getOrPut(uid) {
        Room.databaseBuilder(context, RchDatabase::class.java, fileName(uid)).build()
    }

    /** Closes and deletes the user's database (account deletion). */
    @Synchronized
    fun delete(uid: String) {
        open.remove(uid)?.close()
        context.deleteDatabase(fileName(uid))
    }

    private fun fileName(uid: String) = "rch-$uid.db"
}
