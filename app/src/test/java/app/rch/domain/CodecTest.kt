package app.rch.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CodecTest {

    @Test
    fun `polyline matches Google's example and reads back`() {
        val points = listOf(LatLon(38.5, -120.2), LatLon(40.7, -120.95), LatLon(43.252, -126.453))
        val text = Polyline.encode(points)
        assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", text)
        Polyline.decode(text).zip(points).forEach { (a, b) ->
            assertEquals(b.lat, a.lat, 1e-5)
            assertEquals(b.lon, a.lon, 1e-5)
        }
    }

    @Test
    fun `a broken polyline gives the points before the break`() {
        val text = Polyline.encode(listOf(LatLon(44.8, 20.45), LatLon(44.81, 20.46)))
        assertEquals(1, Polyline.decode(text.dropLast(2)).size)
        assertEquals(0, Polyline.decode("").size)
    }

    @Test
    fun `the stored route is thin but keeps the shape`() {
        val sim = TrackSimulator()
        repeat(4) { sim.move(300, 3.0).turn(90.0) }
        val engine = sim.engine(Sport.RUN)
        val route = Polyline.decode(routeOf(engine.points))
        assertTrue("${route.size} points", route.size in 5..400)
        // the corners of the square are still there: the route spans about 900 m both ways
        val north = (route.maxOf { it.lat } - route.minOf { it.lat }) * 111_195
        assertTrue("north span $north", north in 850.0..950.0)

        val capped = Polyline.decode(routeOf(TrackSimulator(positionNoiseM = 8.0).move(3_600, 3.0).engine(Sport.RUN).points, maxPoints = 100))
        assertTrue("${capped.size} points", capped.size <= 100)
    }

    @Test
    fun `a track reads back the same, pauses and missing values included`() {
        val sim = TrackSimulator(altitudeNoiseM = 2.0)
        sim.move(120, 3.0, climbM = 10.0, cadence = 170.0)
        val engine = sim.engine(Sport.RUN)
        engine.pause(sim.now + 1_000)
        engine.resume(sim.now + 60_000)
        val more = Sample(sim.now + 61_000, 44.81, 20.46, 12.5f, null, null, 151.25, null)
        engine.onSample(more)
        val points = engine.points

        val back = TrackCodec.decode(TrackCodec.encode(points))
        assertEquals(points.size, back.size)
        points.zip(back).forEach { (a, b) ->
            assertEquals(a.segment, b.segment)
            assertEquals(a.sample.time, b.sample.time)
            assertEquals(a.sample.lat, b.sample.lat, 1e-6)
            assertEquals(a.sample.lon, b.sample.lon, 1e-6)
            assertEquals(a.sample.accuracyM, b.sample.accuracyM, 0.051f)
            assertClose(a.sample.speedMps?.toDouble(), b.sample.speedMps?.toDouble(), 0.006)
            assertClose(a.sample.gpsAltM, b.sample.gpsAltM, 0.051)
            assertClose(a.sample.baroAltM, b.sample.baroAltM, 0.051)
            assertEquals(a.sample.steps, b.sample.steps)
        }
        assertEquals(1, back.last().segment)
    }

    @Test
    fun `an hour of running is about 30 KB`() {
        val points = TrackSimulator(altitudeNoiseM = 1.0).move(3_600, 3.0, cadence = 170.0).engine(Sport.RUN).points
        val size = TrackCodec.encode(points).size
        assertTrue("$size bytes for an hour", size < 45_000)
    }

    @Test
    fun `big tracks are cut into parts and joined again`() {
        val bytes = ByteArray(2_000_000) { (it % 251).toByte() }
        val parts = TrackCodec.split(bytes)
        assertEquals(3, parts.size)
        assertTrue(parts.all { it.size <= TrackCodec.PART_BYTES })
        assertTrue(bytes.contentEquals(TrackCodec.join(parts)))
        assertEquals(1, TrackCodec.split(ByteArray(10)).size)
    }

    @Test
    fun `an empty track works`() {
        assertEquals(0, TrackCodec.decode(TrackCodec.encode(emptyList())).size)
    }

    private fun assertClose(expected: Double?, actual: Double?, delta: Double) {
        if (expected == null || actual == null) {
            assertEquals(expected, actual)
        } else {
            assertTrue("expected $expected, got $actual", abs(expected - actual) <= delta)
        }
    }
}
