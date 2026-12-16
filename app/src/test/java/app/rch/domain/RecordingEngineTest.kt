package app.rch.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RecordingEngineTest {

    @Test
    fun `5 km run with GPS noise is within 2 percent`() {
        val stats = TrackSimulator(positionNoiseM = 3.0).move(1667, 3.0).engine(Sport.RUN).stats()
        assertWithin(5000.0, stats.distanceM, 0.02)
        assertWithin(1667_000.0, stats.movingMs.toDouble(), 0.01)
    }

    @Test
    fun `curves are not cut short`() {
        // five laps of a 400 m track
        val laps = TrackSimulator().move(667, 3.0, turnDegPerSecond = 360.0 * 3.0 / 400.0).engine(Sport.RUN).stats()
        assertWithin(2000.0, laps.distanceM, 0.02)

        // city blocks: a right-angle corner every 200 m
        val city = TrackSimulator()
        repeat(10) { i -> city.move(67, 3.0).turn(if (i % 2 == 0) 90.0 else -90.0) }
        assertWithin(2010.0, city.engine(Sport.RUN).stats().distanceM, 0.02)
    }

    @Test
    fun `standing at a traffic light pauses running and leaves moving time out`() {
        val sim = TrackSimulator().move(300, 3.0).stand(30).move(300, 3.0)
        val stats = sim.engine(Sport.RUN).stats()
        assertEquals(630_000, stats.elapsedMs)
        assertEquals(630_000, stats.activeMs)
        // 30 s standing, minus the few seconds it takes to notice the stop
        val standingCounted = stats.movingMs - 600_000
        assertTrue("moving time counted $standingCounted ms of the stop", standingCounted in 0..6_000)
        assertWithin(1800.0, stats.distanceM, 0.02)
    }

    @Test
    fun `auto-pause shows on the screen and ends when running again`() {
        val sim = TrackSimulator().move(60, 3.0).stand(20)
        val engine = sim.engine(Sport.RUN)
        assertTrue(engine.stats().autoPaused)
        assertNull(engine.stats().currentSpeed)
        val before = sim.samples.size
        sim.move(10, 3.0).samples.drop(before).forEach(engine::onSample)
        assertFalse(engine.stats().autoPaused)
    }

    @Test
    fun `hiking never pauses but still knows moving time`() {
        val sim = TrackSimulator(intervalMs = 3_000).move(600, 1.2).stand(120).move(600, 1.2)
        val stats = sim.engine(Sport.HIKE).stats()
        assertFalse(stats.autoPaused)
        assertEquals(1_320_000, stats.activeMs)
        assertTrue("moving ${stats.movingMs}", stats.movingMs in 1_200_000..1_230_000)
    }

    @Test
    fun `without speed in the fixes, distance and moving time still hold`() {
        val stats = TrackSimulator(doppler = false).move(600, 3.0).engine(Sport.RUN).stats()
        assertWithin(1800.0, stats.distanceM, 0.02)
        assertTrue("moving ${stats.movingMs} ms", stats.movingMs >= 590_000)

        val hike = TrackSimulator(intervalMs = 3_000, doppler = false).move(600, 1.2).engine(Sport.HIKE).stats()
        assertWithin(720.0, hike.distanceM, 0.03)
        assertTrue("hike moving ${hike.movingMs} ms", hike.movingMs >= 570_000)
    }

    @Test
    fun `indoor jitter without speed is not movement`() {
        // Wi-Fi location: 18 m accuracy, positions wandering by about 10 m, no speed
        val stats = TrackSimulator(positionNoiseM = 10.0, doppler = false)
            .move(300, 0.0, accuracyM = 18f)
            .engine(Sport.RUN)
            .stats()
        assertTrue("moving ${stats.movingMs} ms while standing", stats.movingMs <= 15_000)
        assertTrue("distance ${stats.distanceM} m while standing", stats.distanceM < 40)
    }

    @Test
    fun `fixes from before the start or from the pause are dropped`() {
        val sim = TrackSimulator()
        val engine = sim.engine(Sport.RUN)
        val start = sim.now
        val old = Sample(start - 2_000, 44.8, 20.45, 5f, 0f, null, null, null)
        assertFalse(engine.onSample(old))
        engine.pause(start + 10_000)
        engine.resume(start + 20_000)
        assertFalse(engine.onSample(old.copy(time = start + 15_000)))
        assertTrue(engine.onSample(old.copy(time = start + 21_000)))
    }

    @Test
    fun `standing still while hiking adds almost no distance`() {
        val stats = TrackSimulator(intervalMs = 3_000, positionNoiseM = 4.0).stand(600).engine(Sport.HIKE).stats()
        assertTrue("distance ${stats.distanceM}", stats.distanceM < 40)
    }

    @Test
    fun `fixes that are too inaccurate or jump too far are dropped`() {
        val sim = TrackSimulator().move(120, 3.0).spike(2_000.0).move(1, 3.0, accuracyM = 60f).move(120, 3.0)
        val engine = sim.engine(Sport.RUN)
        assertWithin(720.0, engine.stats().distanceM, 0.03)
        assertEquals(sim.samples.size - 2, engine.points.size)
    }

    @Test
    fun `manual pause stops time and the route is not joined across it`() {
        val sim = TrackSimulator().move(300, 3.0)
        val engine = sim.engine(Sport.RUN)
        engine.pause(sim.now)
        sim.silence(120)
        sim.move(1, 3.0) // a fix while paused is ignored
        engine.onSample(sim.samples.last())
        engine.resume(sim.now)
        // continues 1.4 km further north, as if walked while paused
        val after = TrackSimulator(seed = 9, start = sim.now)
        after.move(300, 3.0).samples.forEach { engine.onSample(it.copy(lat = it.lat + 1400 / TrackSimulator.M_PER_DEG)) }
        engine.tick(after.now)
        val stats = engine.stats()
        assertEquals(721_000, stats.elapsedMs)
        assertEquals(600_000, stats.activeMs)
        assertWithin(1800.0, stats.distanceM, 0.02)
        assertEquals(setOf(0, 1), engine.points.map { it.segment }.toSet())
    }

    @Test
    fun `run splits every kilometer, the last one partial`() {
        val stats = TrackSimulator(positionNoiseM = 1.0).move(1100, 3.0).engine(Sport.RUN).stats()
        assertEquals(4, stats.splits.size)
        stats.splits.take(3).forEach {
            assertEquals(1000.0, it.distanceM, 0.0)
            assertWithin(333_333.0, it.movingMs.toDouble(), 0.03)
        }
        assertWithin(300.0, stats.splits.last().distanceM, 0.05)
    }

    @Test
    fun `ride splits every 5 km`() {
        val stats = TrackSimulator().move(1700, 7.0).engine(Sport.RIDE).stats()
        assertEquals(3, stats.splits.size)
        assertEquals(5000.0, stats.splits[0].distanceM, 0.0)
        assertWithin(714_286.0, stats.splits[0].movingMs.toDouble(), 0.03)
    }

    @Test
    fun `climb is counted and altitude noise is not`() {
        val climb = TrackSimulator(altitudeNoiseM = 2.0, intervalMs = 3_000)
            .move(1800, 1.0, climbM = 300.0).move(1800, 1.0, climbM = -300.0)
            .engine(Sport.HIKE).stats()
        assertWithin(300.0, climb.ascentM, 0.1)
        assertWithin(300.0, climb.descentM, 0.1)
        assertWithin(400.0, climb.maxAltM!!, 0.02)

        val flat = TrackSimulator(altitudeNoiseM = 1.0).move(1800, 3.0).engine(Sport.RUN).stats()
        assertTrue("ascent on flat ground ${flat.ascentM}", flat.ascentM < 10)
    }

    @Test
    fun `barometer gives the climb and GPS sets the level`() {
        val sim = TrackSimulator().move(600, 1.0, climbM = 60.0)
        val samples = sim.samples.mapIndexed { i, s ->
            // barometer: smooth, but about 120 m off in absolute terms; GPS: right level, noisy
            s.copy(baroAltM = s.gpsAltM!! - 120, gpsAltM = s.gpsAltM + if (i % 2 == 0) 8.0 else -8.0)
        }
        val engine = RecordingEngine(Sport.HIKE, samples.first().time - 1000, useBarometer = true)
        samples.forEach(engine::onSample)
        val stats = engine.stats()
        assertWithin(60.0, stats.ascentM, 0.1)
        assertWithin(160.0, stats.maxAltM!!, 0.03)
    }

    @Test
    fun `steps and cadence for running`() {
        val stats = TrackSimulator().move(300, 3.0, cadence = 170.0).engine(Sport.RUN).stats()
        assertWithin(850.0, stats.steps!!.toDouble(), 0.01)
        assertWithin(170.0, stats.cadence!!, 0.03)
        assertWithin(170.0, stats.avgCadence!!, 0.03)
    }

    @Test
    fun `cycling has no steps`() {
        val stats = TrackSimulator().move(300, 7.0, cadence = 80.0).engine(Sport.RIDE).stats()
        assertNull(stats.steps)
        assertNull(stats.cadence)
    }

    @Test
    fun `current pace follows a change of speed`() {
        val engine = TrackSimulator().move(120, 2.5).move(60, 4.0).engine(Sport.RUN)
        assertWithin(4.0, engine.stats().currentSpeed!!, 0.05)
        assertNotNull(engine.stats().maxSpeed)
    }

    @Test
    fun `replay after the app was killed gives the same numbers`() {
        val sim = TrackSimulator().move(300, 3.0)
        val live = sim.engine(Sport.RUN)
        val pauseAt = sim.now
        live.pause(pauseAt)
        sim.silence(60)
        live.resume(sim.now)
        val resumeAt = sim.now
        val rest = TrackSimulator(seed = 3, start = sim.now).move(200, 3.0)
        rest.samples.forEach(live::onSample)
        live.tick(rest.now)

        val replayed = RecordingEngine.replay(
            Sport.RUN, live.startTime, useBarometer = false, live.points,
            listOf(PauseInterval(pauseAt, resumeAt)), until = rest.now,
        )
        val a = live.stats()
        val b = replayed.stats()
        assertEquals(a.distanceM, b.distanceM, 0.5)
        assertEquals(a.movingMs.toDouble(), b.movingMs.toDouble(), 2_000.0)
        assertEquals(a.activeMs, b.activeMs)
        assertEquals(a.elapsedMs, b.elapsedMs)
        assertEquals(live.points.map { it.segment }, replayed.points.map { it.segment })
    }

    @Test
    fun `a jump that GPS keeps reporting is believed, without adding its distance`() {
        val sim = TrackSimulator().move(120, 3.0)
        val engine = sim.engine(Sport.RUN)
        // GPS was wrong before: the next fixes are all 300 m away, and agree with each other
        TrackSimulator(seed = 4, start = sim.now).move(60, 3.0).samples
            .forEach { engine.onSample(it.copy(lat = it.lat + 660 / TrackSimulator.M_PER_DEG)) }
        val stats = engine.stats()
        assertWithin(536.0, stats.distanceM, 0.03) // 360 m + 176 m after the 4 doubted fixes
        assertEquals(2, engine.points.map { it.segment }.toSet().size)

        val replayed = RecordingEngine.replay(Sport.RUN, engine.startTime, false, engine.points, emptyList(), sim.now + 60_000)
        assertEquals(stats.distanceM, replayed.stats().distanceM, 0.5)
    }

    @Test
    fun `calories only with a weight`() {
        assertNull(estimateCalories(Sport.RUN, null, 1_800_000, 5000.0))
        val kcal = estimateCalories(Sport.RUN, 70.0, 1_800_000, 5000.0)!!
        assertWithin(350.0, kcal, 0.05)
    }

    private fun assertWithin(expected: Double, actual: Double, fraction: Double) {
        assertTrue("expected $expected ± ${fraction * 100}%, got $actual", abs(actual - expected) <= abs(expected) * fraction)
    }
}
