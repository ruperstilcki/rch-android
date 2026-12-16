package app.rch.data.local

import android.content.Context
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
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import app.rch.domain.PauseInterval
import app.rch.domain.Sample
import app.rch.domain.Split
import app.rch.domain.TrackPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

/** Status of a row in [ActivityEntity]. */
object ActivityStatus {
    /** Being recorded, or recorded and not yet saved on the summary screen. */
    const val RECORDING = "recording"
    const val SAVED = "saved"
}

/**
 * One activity (SPEC §11). The same fields go to Firestore in Phase 3; [dirty] marks a change that
 * is not sent yet.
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
) {
    companion object {
        const val SOURCE_RECORDED = "recorded"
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
}

class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter fun splitsToJson(value: List<Split>): String = json.encodeToString(value)
    @TypeConverter fun splitsFromJson(value: String): List<Split> = json.decodeFromString(value)
    @TypeConverter fun pausesToJson(value: List<PauseInterval>): String = json.encodeToString(value)
    @TypeConverter fun pausesFromJson(value: String): List<PauseInterval> = json.decodeFromString(value)
}

@Database(entities = [ActivityEntity::class, TrackPointEntity::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class RchDatabase : RoomDatabase() {
    abstract fun activities(): ActivityDao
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
