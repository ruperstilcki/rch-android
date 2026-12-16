package app.rch.data

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import app.rch.domain.Split

/**
 * An activity as a Firestore document, `users/{uid}/activities/{id}` (SPEC §11). The checks in
 * `firebase/firestore.rules` follow these fields. On the phone [ActivityEntity.updatedAt] is the
 * time of the change; on the server it is `editedAt`, and `updatedAt` is the server's own time,
 * which the download goes by.
 */
object ActivityDocs {
    const val ACTIVITIES = "activities"
    const val TRACKS = "tracks"
    const val UPDATED = "updatedAt"

    const val TITLE_MAX = 80
    const val NOTE_MAX = 1_000
    const val PLACE_MAX = 120

    /** Every field but the server time, which the caller adds. */
    fun fields(a: ActivityEntity): Map<String, Any?> = mapOf(
        "id" to a.id,
        "sport" to a.sport,
        "startTime" to a.startTime,
        "zoneId" to a.zoneId.take(64),
        "endTime" to a.endTime,
        "elapsedMs" to a.elapsedMs,
        "activeMs" to a.activeMs,
        "movingMs" to a.movingMs,
        "distanceM" to a.distanceM,
        "ascentM" to a.ascentM,
        "descentM" to a.descentM,
        "minAltM" to a.minAltM,
        "maxAltM" to a.maxAltM,
        "avgSpeed" to a.avgSpeed,
        "maxSpeed" to a.maxSpeed,
        "steps" to a.steps?.toLong(),
        "avgCadence" to a.avgCadence,
        "calories" to a.calories,
        "title" to a.title.take(TITLE_MAX),
        "note" to a.note.take(NOTE_MAX),
        "place" to a.place?.take(PLACE_MAX),
        "source" to a.source,
        "sourceId" to a.sourceId?.take(200),
        "route" to a.route,
        "splits" to a.splits.map {
            mapOf("index" to it.index.toLong(), "distanceM" to it.distanceM, "movingMs" to it.movingMs, "ascentM" to it.ascentM)
        },
        "editedAt" to a.updatedAt,
        "deletedAt" to a.deletedAt,
    )

    /** From a downloaded document; null if it is not a readable activity. */
    fun fromFields(f: Map<String, Any?>): ActivityEntity? {
        val id = f["id"] as? String ?: return null
        val sport = f["sport"] as? String ?: return null
        val startTime = f.long("startTime") ?: return null
        return ActivityEntity(
            id = id,
            sport = sport,
            status = ActivityStatus.SAVED,
            startTime = startTime,
            zoneId = f["zoneId"] as? String ?: "UTC",
            endTime = f.long("endTime"),
            elapsedMs = f.long("elapsedMs") ?: 0,
            activeMs = f.long("activeMs") ?: f.long("elapsedMs") ?: 0,
            movingMs = f.long("movingMs") ?: 0,
            distanceM = f.double("distanceM") ?: 0.0,
            ascentM = f.double("ascentM") ?: 0.0,
            descentM = f.double("descentM") ?: 0.0,
            minAltM = f.double("minAltM"),
            maxAltM = f.double("maxAltM"),
            avgSpeed = f.double("avgSpeed"),
            maxSpeed = f.double("maxSpeed"),
            steps = f.long("steps")?.toInt(),
            avgCadence = f.double("avgCadence"),
            calories = f.double("calories"),
            title = f["title"] as? String ?: "",
            note = f["note"] as? String ?: "",
            place = f["place"] as? String,
            source = f["source"] as? String ?: ActivityEntity.SOURCE_RECORDED,
            sourceId = f["sourceId"] as? String,
            splits = (f["splits"] as? List<*>).orEmpty().mapNotNull { split(it) },
            updatedAt = f.long("editedAt") ?: 0,
            deletedAt = f.long("deletedAt"),
            route = f["route"] as? String ?: "",
            dirty = false,
            trackDirty = false,
        )
    }

    private fun split(value: Any?): Split? {
        val m = value as? Map<*, *> ?: return null
        return Split(
            index = (m["index"] as? Number)?.toInt() ?: return null,
            distanceM = (m["distanceM"] as? Number)?.toDouble() ?: return null,
            movingMs = (m["movingMs"] as? Number)?.toLong() ?: return null,
            ascentM = (m["ascentM"] as? Number)?.toDouble() ?: 0.0,
        )
    }

    // Firestore hands numbers back as Long or Double, whichever they were stored as.
    private fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()
    private fun Map<String, Any?>.double(key: String): Double? = (this[key] as? Number)?.toDouble()
}
