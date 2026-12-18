package app.rch.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BestEffortsTest {

    /** A clean track: one fix a second, no GPS noise. */
    private fun clean() = TrackSimulator(positionNoiseM = 0.0)

    private fun points(sim: TrackSimulator, segmentsAfter: Set<Int> = emptySet()): List<TrackPoint> {
        var segment = 0
        return sim.samples.mapIndexed { i, s ->
            if (i in segmentsAfter) segment++
            TrackPoint(s, segment)
        }
    }

    private fun total(points: List<TrackPoint>): Double {
        var d = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1].sample
            val b = points[i].sample
            if (points[i].segment == points[i - 1].segment) d += distanceM(a.lat, a.lon, b.lat, b.lon)
        }
        return d
    }

    @Test
    fun `steady pace gives the time of the distance`() {
        // 4 m/s for 30 minutes: 7.2 km, so 1 km in 250 s and 5 km in 1250 s.
        val p = points(clean().move(1_800, 4.0))
        val e = BestEfforts.compute(p, total(p))
        assertEquals(250_000.0, e.getValue(1_000).toDouble(), 1_500.0)
        assertEquals(1_250_000.0, e.getValue(5_000).toDouble(), 1_500.0)
        assertNull(e[10_000])
    }

    @Test
    fun `the fastest stretch is found inside a longer run`() {
        // 2 km easy, 5 km fast, 3 km easy: the 5 km record is the fast part, not the start.
        val sim = clean().move(667, 3.0).move(1_250, 4.0).move(1_100, 3.0)
        val p = points(sim)
        val e = BestEfforts.compute(p, total(p))
        assertEquals(1_250_000.0, e.getValue(5_000).toDouble(), 3_000.0)
        assertEquals(250_000.0, e.getValue(1_000).toDouble(), 1_500.0)
        assertTrue(e.getValue(10_000) > 2_900_000)
    }

    @Test
    fun `standing counts like on a race clock, a manual pause does not`() {
        val standing = clean().move(630, 4.0).stand(60).move(630, 4.0)
        val ps = points(standing)
        assertEquals(1_310_000.0, BestEfforts.compute(ps, total(ps)).getValue(5_000).toDouble(), 3_000.0)

        val paused = clean().move(630, 4.0).silence(300).move(630, 4.0)
        val pp = points(paused, segmentsAfter = setOf(630))
        assertEquals(1_250_000.0, BestEfforts.compute(pp, total(pp)).getValue(5_000).toDouble(), 3_000.0)
    }

    @Test
    fun `distance between fixes follows the activity's own distance`() {
        val p = points(clean().move(1_250, 4.0))
        // The activity says 4.9 km (its smoothed distance): there is no full 5 km.
        assertNull(BestEfforts.compute(p, 4_900.0)[5_000])
    }

    @Test
    fun `noisy GPS still gives a time close to the truth`() {
        val sim = TrackSimulator(positionNoiseM = 4.0).move(1_500, 3.5)
        val engine = sim.engine(Sport.RUN)
        val p = engine.points
        val e = BestEfforts.compute(p, engine.distanceM)
        val truth = 5_000 / 3.5 * 1000
        assertEquals(truth, e.getValue(5_000).toDouble(), truth * 0.03)
    }

    @Test
    fun `encode and decode`() {
        val e = mapOf(5_000 to 1_250_000L, 1_000 to 250_000L)
        assertEquals("1000:250000,5000:1250000", BestEfforts.encode(e))
        assertEquals(e, BestEfforts.decode(BestEfforts.encode(e)))
        assertEquals(emptyMap<Int, Long>(), BestEfforts.decode(""))
    }

    @Test
    fun `too short or empty tracks have no efforts`() {
        assertTrue(BestEfforts.compute(emptyList(), 0.0).isEmpty())
        val p = points(clean().move(100, 4.0))
        assertTrue(BestEfforts.compute(p, total(p)).isEmpty())
    }
}
