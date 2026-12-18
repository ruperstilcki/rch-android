package app.rch.ui.share

import app.rch.domain.Sport
import app.rch.domain.StatsPeriod
import app.rch.ui.stats.StatsSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ShareSubjectTest {

    @Test
    fun `subjects survive the navigation route`() {
        listOf(
            ShareSubject.Activity("a1b2-c3"),
            ShareSubject.MedalOf("pr.run.5000"),
            ShareSubject.MedalOf("challenge.2026-12.run50"),
            ShareSubject.Stats(StatsSelection(StatsPeriod.MONTH, LocalDate.of(2026, 12, 18), Sport.RIDE)),
            ShareSubject.Stats(StatsSelection(StatsPeriod.ALL, LocalDate.of(2026, 1, 1), null)),
        ).forEach { assertEquals(it, ShareSubject.decode(it.encode())) }
    }

    @Test
    fun `nonsense is no subject`() {
        assertNull(ShareSubject.decode(""))
        assertNull(ShareSubject.decode("stats:DECADE:2026-12-18:all"))
        assertNull(ShareSubject.decode("photo:1"))
    }
}
