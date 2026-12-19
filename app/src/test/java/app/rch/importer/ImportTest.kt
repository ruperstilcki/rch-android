package app.rch.importer

import app.rch.data.local.ActivityEntity
import app.rch.domain.Sport
import app.rch.domain.TrackSimulator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.StringReader

class ImportTest {
    private val start = 1_800_000_000_000L

    private fun meta(id: String = "a") = ImportMeta(id, "Imported", "", ActivityEntity.SOURCE_FILE, null, "UTC")

    private fun read(bytes: ByteArray) = TrackFiles.read(ByteArrayInputStream(bytes))

    /** 10 min of running at 3 m/s with a long bend: 1800 m. */
    private fun run(sim: TrackSimulator = TrackSimulator(positionNoiseM = 2.0, altitudeNoiseM = 0.5)) =
        sim.move(300, 3.0, turnDegPerSecond = 0.3).move(300, 3.0, climbM = 30.0)

    @Test
    fun `GPX from Strava gives the same distance and time as the route`() {
        val sim = run()
        val file = read(TrackFixtures.gpx(listOf(sim.samples)).toByteArray())
        assertEquals(Sport.RUN, file.sport)
        assertEquals("Evening Run", file.name)
        assertEquals(600, file.points)
        val a = ImportBuilder.fromTrack(file, Sport.RUN, meta(), 0)!!.activity
        assertEquals(1800.0, a.distanceM, 1800 * 0.02)
        assertEquals(600_000.0, a.movingMs.toDouble(), 10_000.0)
        assertEquals(599_000L, a.elapsedMs)
        assertEquals(30.0, a.ascentM, 8.0)
        assertTrue(a.route.isNotEmpty())
        assertEquals(listOf(1000.0, 800.0), a.splits.map { Math.round(it.distanceM / 10) * 10.0 })
        assertTrue(a.trackDirty)
    }

    @Test
    fun `a gap where the device stood still is not moving time`() {
        val sim = TrackSimulator(positionNoiseM = 2.0).move(300, 3.0).silence(180).move(300, 3.0)
        val a = ImportBuilder.fromTrack(read(TrackFixtures.gpx(listOf(sim.samples)).toByteArray()), Sport.RUN, meta(), 0)!!.activity
        assertEquals(600_000.0, a.movingMs.toDouble(), 10_000.0)
        assertEquals(779_000L, a.elapsedMs)
        assertEquals(a.elapsedMs, a.activeMs)
        assertEquals(1800.0, a.distanceM, 1800 * 0.02)
    }

    @Test
    fun `a gap at full speed (a tunnel) keeps its distance`() {
        val sim = TrackSimulator(positionNoiseM = 2.0).move(300, 3.0)
        val before = sim.samples.toList()
        sim.move(60, 3.0)
        sim.samples.subList(before.size, sim.samples.size).clear()
        sim.move(240, 3.0)
        val a = ImportBuilder.fromTrack(read(TrackFixtures.gpx(listOf(sim.samples)).toByteArray()), Sport.RUN, meta(), 0)!!.activity
        assertEquals(1800.0, a.distanceM, 1800 * 0.02)
    }

    @Test
    fun `GPX segments are manual pauses`() {
        val sim = TrackSimulator(positionNoiseM = 2.0)
        sim.move(300, 3.0)
        val first = sim.samples.toList()
        sim.silence(120).move(300, 3.0)
        val second = sim.samples.drop(first.size)
        val file = read(TrackFixtures.gpx(listOf(first, second)).toByteArray())
        assertEquals(2, file.segments.size)
        val item = ImportBuilder.fromTrack(file, Sport.RUN, meta(), 0)!!
        assertEquals(720_000.0 - 1_000, item.activity.elapsedMs.toDouble(), 1_000.0)
        assertEquals(600_000.0, item.activity.activeMs.toDouble(), 2_000.0)
        assertEquals(setOf(0, 1), item.points.map { it.segment }.toSet())
        // No distance across the pause.
        assertEquals(1800.0, item.activity.distanceM, 1800 * 0.02)
    }

    @Test
    fun `the maker's distance and moving time win, and the splits follow`() {
        val file = read(TrackFixtures.gpx(listOf(run().samples)).toByteArray())
        val measured = ImportBuilder.fromTrack(file, Sport.RUN, meta(), 0)!!.activity
        val a = ImportBuilder.fromTrack(file, Sport.RUN, meta().copy(distanceM = 2_000.0, movingMs = 580_000), 0)!!.activity
        assertEquals(2_000.0, a.distanceM, 0.0)
        assertEquals(580_000L, a.movingMs)
        assertEquals(2_000.0 / 580, a.avgSpeed!!, 1e-9)
        assertTrue(a.activeMs >= a.movingMs)
        assertEquals(measured.elapsedMs, a.elapsedMs)
        assertEquals(listOf(1000.0, 1000.0), a.splits.map { it.distanceM })
        assertEquals(580_000.0, a.splits.sumOf { it.movingMs }.toDouble(), 2.0)
        assertEquals(measured.ascentM, a.splits.sumOf { it.ascentM }, 1.0)
        // Steady pace: the stretched splits stay about even.
        assertEquals(a.splits[0].movingMs.toDouble(), a.splits[1].movingMs.toDouble(), 20_000.0)
    }

    @Test
    fun `implausible maker totals are ignored`() {
        val file = read(TrackFixtures.gpx(listOf(run().samples)).toByteArray())
        val measured = ImportBuilder.fromTrack(file, Sport.RUN, meta(), 0)!!.activity
        // Ten times the distance, a tenth of the time: about something else, so the points count.
        val a = ImportBuilder.fromTrack(file, Sport.RUN, meta().copy(distanceM = 18_000.0, movingMs = 60_000), 0)!!.activity
        assertEquals(measured.distanceM, a.distanceM, 0.0)
        assertEquals(measured.movingMs, a.movingMs)
        assertEquals(measured.splits, a.splits)
        // A moving time longer than the whole activity is cut to it.
        val b = ImportBuilder.fromTrack(file, Sport.RUN, meta().copy(movingMs = measured.elapsedMs + 30_000), 0)!!.activity
        assertEquals(measured.elapsedMs, b.movingMs)
    }

    @Test
    fun `stretched splits keep a short last split and drop a tiny one`() {
        val splits = listOf(
            app.rch.domain.Split(1, 1000.0, 300_000, 5.0),
            app.rch.domain.Split(2, 1000.0, 330_000, 0.0),
            app.rch.domain.Split(3, 500.0, 150_000, 2.0),
        )
        val longer = ImportBuilder.stretchSplits(splits, 1.2, 1.0, 1000)
        assertEquals(listOf(1000.0, 1000.0, 1000.0), longer.map { Math.round(it.distanceM * 1000) / 1000.0 })
        assertEquals(780_000L, longer.sumOf { it.movingMs })
        assertEquals(7.0, longer.sumOf { it.ascentM }, 1e-9)
        val shorter = ImportBuilder.stretchSplits(splits, 0.8, 1.0, 1000)
        assertEquals(listOf(1000.0, 1000.0), shorter.map { Math.round(it.distanceM * 1000) / 1000.0 })
        assertEquals(780_000L, shorter.sumOf { it.movingMs })
    }

    @Test
    fun `TCX with tracks, speed and notes`() {
        val sim = TrackSimulator(positionNoiseM = 1.0)
        sim.move(300, 8.0)
        val first = sim.samples.toList()
        sim.silence(60).move(300, 8.0)
        val file = read(TrackFixtures.tcx(listOf(first, sim.samples.drop(first.size))).toByteArray())
        assertEquals(Sport.RIDE, file.sport)
        assertEquals("Easy spin", file.description)
        assertEquals(2, file.segments.size)
        assertEquals(600, file.points)
        assertTrue(file.segments.flatten().all { it.speedMps != null })
        val a = ImportBuilder.fromTrack(file, Sport.RIDE, meta(), 0)!!.activity
        assertEquals(4800.0, a.distanceM, 4800 * 0.02)
    }

    @Test
    fun `FIT with compressed times, a timer stop, big endian and developer fields`() {
        val sim = TrackSimulator(positionNoiseM = 1.0, altitudeNoiseM = 0.3)
        sim.move(600, 1.2, climbM = 80.0)
        val first = sim.samples.toList()
        sim.silence(300).move(600, 1.2, climbM = -40.0)
        val second = sim.samples.drop(first.size)
        val file = read(TrackFixtures.gzip(TrackFixtures.fit(listOf(first, second), sport = 17, utcOffsetS = 3600)))
        assertEquals(Sport.HIKE, file.sport)
        assertEquals(3600, file.utcOffsetS)
        assertEquals(2, file.segments.size)
        assertEquals(1200, file.points)
        val p = file.segments.first()[1]
        val s = first[1]
        assertEquals(s.lat, p.lat, 1e-6)
        assertEquals(s.lon, p.lon, 1e-6)
        assertEquals(s.time / 1000 * 1000, p.time)
        assertEquals(s.gpsAltM!!, p.altM!!, 0.2)
        assertEquals(s.speedMps!!.toDouble(), p.speedMps!!.toDouble(), 0.001)
        val a = ImportBuilder.fromTrack(file, Sport.HIKE, meta(), 0)!!.activity
        assertEquals(1440.0, a.distanceM, 1440 * 0.02)
        assertEquals(80.0, a.ascentM, 10.0)
        assertEquals(40.0, a.descentM, 10.0)
        assertEquals(1_200_000.0, a.activeMs.toDouble(), 3_000.0)
    }

    @Test
    fun `a file that is no track is refused`() {
        try {
            read("""{"type":"FeatureCollection"}""".toByteArray())
            fail()
        } catch (_: UnreadableFileException) {
        }
        // FIT data that refers to a message type never defined.
        val broken = TrackFixtures.fit(listOf(run().samples)).also { it[14] = 0x05 }
        try {
            read(broken)
            fail()
        } catch (_: UnreadableFileException) {
        }
    }

    @Test
    fun `sport names`() {
        assertEquals(Sport.RUN, SportNames.strava("Trail Run"))
        assertEquals(Sport.RUN, SportNames.strava("TrailRun"))
        assertEquals(Sport.RIDE, SportNames.strava("E-Bike Ride"))
        assertEquals(Sport.RIDE, SportNames.strava("MountainBikeRide"))
        assertEquals(Sport.HIKE, SportNames.strava("Hike"))
        assertNull(SportNames.strava("Walk"))
        assertNull(SportNames.strava("Weight Training"))
        assertEquals(Sport.RIDE, SportNames.fromFile("road_biking"))
        assertEquals(Sport.RUN, SportNames.fromFile("9"))
        assertNull(SportNames.fromFile("swimming"))
    }

    private val csv = "Activity ID,Activity Date,Activity Name,Activity Type,Activity Description,Elapsed Time,Distance," +
        "Filename,Elapsed Time,Moving Time,Distance,Max Speed,Elevation Gain,Calories\n"

    @Test
    fun `Strava CSV with repeated columns, quotes and line breaks`() {
        val text = csv +
            "101,\"Dec 16, 2026, 7:18:43 PM\",\"Run, \"\"easy\"\"\",Run,\"Line one\nline two\",1820,5.01,activities/101.gpx,1820.0,1750.0,5012.3,4.1,42.0,380\n" +
            "102,\"Jan 2, 2020, 6:03:44 AM\",Swim,Swim,,1200,1.00,,1200.0,1100.0,1000.0,,,\n"
        val rows = StravaCsv.parse(StringReader(text))
        assertEquals(2, rows.size)
        val r = rows.first()
        assertEquals("101", r.id)
        assertEquals("Run, \"easy\"", r.name)
        assertEquals("Line one\nline two", r.description)
        assertEquals(5012.3, r.distanceM!!, 0.001)
        assertEquals(1750.0, r.movingS!!, 0.0)
        assertEquals(java.time.Instant.parse("2026-12-16T19:18:43Z").toEpochMilli(), r.startTime)
        assertEquals("activities/101.gpx", r.filename)
        assertEquals(380.0, r.calories!!, 0.0)
        assertEquals("", rows[1].filename)
        assertEquals(java.time.Instant.parse("2020-01-02T06:03:44Z").toEpochMilli(), rows[1].startTime)
    }

    @Test
    fun `duplicates by time and distance, or by Strava ID`() {
        val d = Duplicates(listOf(Existing("run", start, 5000.0, ActivityEntity.SOURCE_RECORDED, null)))
        assertTrue(d.isDuplicate(Sport.RUN, start + 110_000, 5200.0, "strava", "9"))
        assertTrue(!d.isDuplicate(Sport.RUN, start + 130_000, 5000.0, "strava", "9"))
        assertTrue(!d.isDuplicate(Sport.RUN, start, 5300.0, "strava", "9"))
        assertTrue(!d.isDuplicate(Sport.RIDE, start, 5000.0, "strava", "9"))
        d.add(Existing("ride", start + 86_400_000, 30_000.0, "strava", "77"))
        assertTrue(d.isDuplicate(Sport.RIDE, 0, 1.0, "strava", "77"))
    }

    @Test
    fun `Strava archive, read twice, with every kind of row`() = runBlocking {
        val runSim = run(TrackSimulator(positionNoiseM = 2.0, start = start))
        val rideSim = TrackSimulator(positionNoiseM = 1.0, start = start + 86_400_000).move(900, 8.0)
        fun date(ms: Long) = java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm:ss a", java.util.Locale.US)
            .format(java.time.Instant.ofEpochMilli(ms).atOffset(java.time.ZoneOffset.UTC))
        val rows = csv +
            "1,\"${date(start)}\",Morning Run,Run,Ada,600,1.80,activities/1.gpx.gz,600,600,1800,,30,\n" +
            "2,\"${date(start + 86_400_000)}\",Long Ride,Ride,,900,7.2,activities/2.fit.gz,900,900,7200,,,\n" +
            "3,\"${date(start + 2 * 86_400_000)}\",Pool,Swim,,1800,1.5,,1800,1700,1500,,,\n" +
            "4,\"${date(start + 3 * 86_400_000)}\",Avala,Hike,,7200,9.0,,7200,6000,9000,,400,\n" +
            "5,\"${date(start + 4 * 86_400_000)}\",Lost file,Run,,1500,5.0,activities/5.gpx,1500,1450,5000,,,\n" +
            "6,\"${date(start + 5 * 86_400_000)}\",Already here,Run,,1800,5.0,,1800,1800,5000,,,\n" +
            "7,\"${date(start + 6 * 86_400_000)}\",Gym,Weight Training,,3600,0,,3600,3600,0,,,\n"
        val zip = TrackFixtures.zip(
            listOf(
                // Files first, the CSV last: the archive has to be read twice.
                "export_123/activities/1.gpx.gz" to TrackFixtures.gzip(TrackFixtures.gpx(listOf(runSim.samples), name = null).toByteArray()),
                "export_123/activities/2.fit.gz" to TrackFixtures.gzip(TrackFixtures.fit(listOf(rideSim.samples), sport = 2)),
                "export_123/media/photo.jpg" to ByteArray(1000),
                "export_123/activities.csv" to rows.toByteArray(),
            ),
        )
        val existing = Existing("run", start + 5 * 86_400_000 + 30_000, 5100.0, ActivityEntity.SOURCE_RECORDED, null)
        val saved = mutableListOf<Imported>()
        var ids = 0
        fun ctx(dups: Duplicates) = ImportContext(
            duplicates = dups,
            zoneId = "Europe/Belgrade",
            weightKg = 70.0,
            autoTitle = { sport, _ -> "Auto ${sport.key}" },
            now = { 42L },
            newId = { "id${ids++}" },
            save = { saved += it },
        )
        val progress = mutableListOf<Pair<Int, Int>>()
        val report = StravaArchive { ByteArrayInputStream(zip) }.import(ctx(Duplicates(listOf(existing)))) { d, t -> progress += d to t }

        assertEquals(4, report.imported)
        assertEquals(1, report.duplicates)
        assertEquals(mapOf("Swim" to 1, "Weight Training" to 1), report.skipped)
        assertEquals(2, report.withoutMap)
        assertEquals(4 to 4, progress.last())

        val byTitle = saved.associateBy { it.activity.title }
        val morning = byTitle.getValue("Morning Run")
        assertEquals("run", morning.activity.sport)
        assertEquals("Ada", morning.activity.note)
        assertEquals(ActivityEntity.SOURCE_STRAVA, morning.activity.source)
        assertEquals("1", morning.activity.sourceId)
        assertEquals(600, morning.points.size)
        // Strava's own distance from the CSV, not the one measured from the points.
        assertEquals(1800.0, morning.activity.distanceM, 0.0)
        val ride = byTitle.getValue("Long Ride")
        assertEquals("ride", ride.activity.sport)
        assertEquals(7200.0, ride.activity.distanceM, 150.0)
        val hike = byTitle.getValue("Avala")
        assertTrue(hike.points.isEmpty())
        assertEquals(9000.0, hike.activity.distanceM, 0.0)
        assertEquals(6_000_000L, hike.activity.movingMs)
        assertEquals(400.0, hike.activity.ascentM, 0.0)
        assertEquals(1.5, hike.activity.avgSpeed!!, 0.001)
        val lost = byTitle.getValue("Lost file")
        assertTrue(lost.points.isEmpty())
        assertEquals("", lost.activity.route)

        // The same archive again: nothing new.
        val all = saved.map { Existing(it.activity.sport, it.activity.startTime, it.activity.distanceM, it.activity.source, it.activity.sourceId) }
        saved.clear()
        val again = StravaArchive { ByteArrayInputStream(zip) }.import(ctx(Duplicates(all + existing))) { _, _ -> }
        assertEquals(0, again.imported)
        assertEquals(5, again.duplicates)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a ZIP without activities csv is not a Strava archive`() {
        val zip = TrackFixtures.zip(listOf("a.txt" to ByteArray(3)))
        try {
            StravaArchive { ByteArrayInputStream(zip) }.readIndex()
            fail()
        } catch (_: StravaArchive.NotAnArchiveException) {
        }
    }

    @Test
    fun `single files take the sport from the file, else the chosen one`() = runBlocking {
        val sim = run()
        val withSport = TrackFixtures.gpx(listOf(sim.samples)).toByteArray()
        val noSport = TrackFixtures.gpx(listOf(TrackSimulator(start = start + 86_400_000).move(600, 1.3).samples), type = null, name = null).toByteArray()
        val saved = mutableListOf<Imported>()
        val ctx = ImportContext(Duplicates(emptyList()), "UTC", null, { s, _ -> "Auto ${s.key}" }, save = { saved += it })
        val report = FileImport.import(
            listOf(
                "run.gpx" to { ByteArrayInputStream(withSport) },
                "walk.gpx" to { ByteArrayInputStream(noSport) },
                "again.gpx" to { ByteArrayInputStream(withSport) },
                "notes.txt" to { ByteArrayInputStream("hello".toByteArray()) },
            ),
            fallback = Sport.HIKE,
            ctx = ctx,
        ) { _, _ -> }
        assertEquals(2, report.imported)
        assertEquals(1, report.duplicates)
        assertEquals(listOf("notes.txt"), report.failed)
        assertEquals(listOf("run", "hike"), saved.map { it.activity.sport })
        assertEquals("Auto hike", saved[1].activity.title)
        assertEquals(ActivityEntity.SOURCE_FILE, saved[0].activity.source)
    }
}
