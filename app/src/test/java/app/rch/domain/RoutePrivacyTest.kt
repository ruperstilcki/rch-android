package app.rch.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePrivacyTest {

    /** A straight line east from Belgrade, one point every 10 m. */
    private fun line(meters: Int, fromM: Int = 0): List<LatLon> {
        val metersPerDegree = 111_320 * kotlin.math.cos(Math.toRadians(44.8))
        return (fromM..fromM + meters step 10).map { LatLon(44.8, 20.4 + it / metersPerDegree) }
    }

    @Test
    fun `no zone keeps the route`() {
        val route = listOf(line(1000))
        val visible = RoutePrivacy.hideEnds(route, 0)
        assertEquals(route, visible.route)
        assertFalse(visible.trimmed)
    }

    @Test
    fun `ends are hidden and nothing near them is left`() {
        val route = listOf(line(2000))
        val start = route[0].first()
        val end = route[0].last()
        val visible = RoutePrivacy.hideEnds(route, 200)
        assertTrue(visible.trimmed)
        val left = visible.route.flatten()
        assertTrue(left.all { distanceM(it, start) >= 200 && distanceM(it, end) >= 200 })
        // About 1600 m of the 2000 m are still drawn.
        assertEquals(1, visible.route.size)
        assertEquals(1590.0, distanceM(left.first(), left.last()), 30.0)
    }

    @Test
    fun `a loop past the start is cut there`() {
        // Out 1 km east, back to the start, and 1 km east again: the middle pass through the
        // zone splits the route, the last point is the end.
        val out = line(1000)
        val back = out.reversed()
        val again = line(1000)
        val visible = RoutePrivacy.hideEnds(listOf(out + back + again), 200)
        val start = out.first()
        assertTrue(visible.route.flatten().all { distanceM(it, start) >= 200 })
        assertTrue(visible.route.size >= 2)
    }

    @Test
    fun `segments stay apart and short pieces are dropped`() {
        val first = line(1000)
        val second = line(1000, fromM = 3000)
        val visible = RoutePrivacy.hideEnds(listOf(first, listOf(LatLon(44.9, 20.5)), second), 200)
        assertEquals(2, visible.route.size)
    }

    @Test
    fun `a short route inside the zone is all hidden`() {
        val visible = RoutePrivacy.hideEnds(listOf(line(300)), 200)
        assertTrue(visible.isEmpty)
        assertTrue(visible.trimmed)
    }
}
