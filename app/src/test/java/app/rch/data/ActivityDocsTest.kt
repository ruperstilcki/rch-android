package app.rch.data

import app.rch.data.local.ActivityEntity
import app.rch.data.local.ActivityStatus
import app.rch.domain.Split
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ActivityDocsTest {
    private val run = ActivityEntity(
        id = "a1",
        sport = "run",
        status = ActivityStatus.SAVED,
        startTime = 1_797_448_721_965,
        zoneId = "Europe/Belgrade",
        endTime = 1_797_450_521_965,
        elapsedMs = 1_800_000,
        activeMs = 1_790_000,
        movingMs = 1_750_000,
        distanceM = 5012.4,
        ascentM = 42.5,
        descentM = 40.0,
        minAltM = 80.2,
        maxAltM = 121.0,
        avgSpeed = 2.86,
        maxSpeed = 4.1,
        steps = 5210,
        avgCadence = 168.5,
        calories = null,
        title = "Jutarnje trčanje",
        note = "Ada",
        place = "Beograd",
        splits = listOf(Split(1, 1000.0, 350_000, 8.0), Split(2, 1000.0, 345_000, 0.0)),
        updatedAt = 1_797_450_600_000,
        dirty = true,
        route = "_p~iF~ps|U",
        trackDirty = true,
    )

    @Test
    fun `an activity goes to the server and back unchanged`() {
        val back = ActivityDocs.fromFields(ActivityDocs.fields(run))!!
        assertEquals(run.copy(dirty = false, trackDirty = false), back)
    }

    @Test
    fun `the phone's change time is editedAt, the server sets updatedAt`() {
        val fields = ActivityDocs.fields(run)
        assertEquals(run.updatedAt, fields["editedAt"])
        assertFalse("updatedAt" in fields)
    }

    @Test
    fun `numbers come back as Long or Double, whichever was stored`() {
        val fields = ActivityDocs.fields(run).toMutableMap()
        fields["distanceM"] = 5000L
        fields["steps"] = 5210.0
        fields["splits"] = listOf(mapOf("index" to 1.0, "distanceM" to 1000L, "movingMs" to 350_000.0, "ascentM" to 8L))
        val back = ActivityDocs.fromFields(fields)!!
        assertEquals(5000.0, back.distanceM, 0.0)
        assertEquals(5210, back.steps)
        assertEquals(Split(1, 1000.0, 350_000, 8.0), back.splits.single())
    }

    @Test
    fun `missing values stay empty, a broken document is skipped`() {
        val bare = mapOf<String, Any?>("id" to "a2", "sport" to "hike", "startTime" to 1L, "editedAt" to 2L)
        val back = ActivityDocs.fromFields(bare)!!
        assertNull(back.place)
        assertNull(back.maxAltM)
        assertEquals(emptyList<Split>(), back.splits)
        assertNull(ActivityDocs.fromFields(mapOf("sport" to "run")))
    }

    @Test
    fun `text is cut to what the rules allow`() {
        val long = run.copy(title = "x".repeat(100), note = "y".repeat(2000), place = "z".repeat(200))
        val fields = ActivityDocs.fields(long)
        assertEquals(80, (fields["title"] as String).length)
        assertEquals(1000, (fields["note"] as String).length)
        assertEquals(120, (fields["place"] as String).length)
    }
}
