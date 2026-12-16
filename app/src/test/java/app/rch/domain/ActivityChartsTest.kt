package app.rch.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityChartsTest {

    @Test
    fun `distance along the track ends at the activity's distance`() {
        val engine = TrackSimulator().move(600, 3.0).engine(Sport.RUN)
        val d = ActivityCharts.distances(engine.points, engine.stats().distanceM)
        assertEquals(engine.stats().distanceM, d.last(), 0.001)
        assertTrue((1 until d.size).all { d[it] >= d[it - 1] })
    }

    @Test
    fun `elevation follows the climb`() {
        val engine = TrackSimulator(altitudeNoiseM = 2.0).move(600, 3.0, climbM = 60.0).engine(Sport.RUN)
        val series = ActivityCharts.elevation(engine.points, engine.stats().distanceM)!!
        assertTrue("${series.size} points", series.size in 2..400)
        assertEquals(100.0, series.y.first(), 6.0)
        assertEquals(160.0, series.y.last(), 6.0)
        assertEquals(1.8, series.x.last(), 0.05)
    }

    @Test
    fun `speed shows the change of pace, and the start of a piece is left out`() {
        val sim = TrackSimulator().move(300, 2.5).move(300, 4.0)
        val engine = sim.engine(Sport.RUN)
        val series = ActivityCharts.speed(engine.points, engine.stats().distanceM)!!
        assertEquals(2.5, series.at(0.4)!!, 0.25)
        assertEquals(4.0, series.at(1.8)!!, 0.3)
        assertTrue("starts at ${series.x.first()} km", series.x.first() > 0.02)
    }

    @Test
    fun `too little to draw gives no chart`() {
        assertNull(ActivityCharts.elevation(emptyList(), 0.0))
        assertNull(ActivityCharts.speed(emptyList(), 0.0))
    }

    @Test
    fun `axis ticks are round numbers`() {
        assertEquals(listOf(80.0, 100.0, 120.0), niceTicks(78.0, 121.0))
        assertEquals(listOf(0.0, 2.0, 4.0), niceTicks(0.0, 5.2, 3))
        assertEquals(listOf(5.0), niceTicks(5.0, 5.0))
    }

    @Test
    fun `elevation axis has round ends, a flat route is not blown up`() {
        val hilly = ChartAxes.elevation(doubleArrayOf(83.0, 140.0, 121.0))
        assertEquals(Axis(80.0, 140.0, listOf(80.0, 100.0, 120.0, 140.0)), hilly)
        val flat = ChartAxes.elevation(doubleArrayOf(100.0, 102.0))
        assertTrue(flat.max - flat.min >= 30)
    }

    @Test
    fun `pace axis is upside down and ignores a stop`() {
        val pace = DoubleArray(100) { 300.0 + it % 20 } + doubleArrayOf(3333.0, 3333.0)
        val axis = ChartAxes.pace(pace)
        assertTrue(axis.inverted)
        assertEquals(300.0, axis.min, 0.0)
        assertTrue("max ${axis.max}", axis.max <= 420)
        assertEquals(listOf(300.0, 330.0, 360.0), axis.ticks.take(3))
        val standing = ChartAxes.pace(DoubleArray(50) { 3333.0 })
        assertTrue("max ${standing.max}", standing.max <= 1800)
    }

    @Test
    fun `speed axis starts at zero`() {
        val axis = ChartAxes.speed(DoubleArray(50) { 20.0 + it % 10 })
        assertEquals(0.0, axis.min, 0.0)
        assertEquals(40.0, axis.max, 0.0)
        assertEquals(listOf(0.0, 20.0, 40.0), axis.ticks)
    }
}
