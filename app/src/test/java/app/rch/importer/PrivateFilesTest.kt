package app.rch.importer

import app.rch.data.local.ActivityEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real files, kept out of git: put GPX, TCX, FIT (also .gz) or a Strava ZIP in `private-tracks/`
 * at the project root and run the unit tests. Without the folder this test is skipped.
 */
class PrivateFilesTest {
    private val folder = File(System.getProperty("user.dir")).let { dir ->
        listOf(File(dir, "private-tracks"), File(dir, "../private-tracks")).firstOrNull { it.isDirectory }
    }
    private val files = folder?.walkTopDown()?.filter { it.isFile }?.toList().orEmpty()

    @Test
    fun `every track file is read and counted`() {
        val tracks = files.filter { TrackFiles.isTrackName(it.name) }
        assumeTrue(tracks.isNotEmpty())
        for (f in tracks) {
            val file = f.inputStream().use { TrackFiles.read(it) }
            val sport = file.sport ?: app.rch.domain.Sport.RUN
            val meta = ImportMeta("x", "", "", ActivityEntity.SOURCE_FILE, null, "UTC")
            val a = ImportBuilder.fromTrack(file, sport, meta, 0)?.activity
            println("${f.name}: ${file.sport ?: file.sportName} · ${file.points} points · " + (a?.let { "%.2f km, %d min moving".format(it.distanceM / 1000, it.movingMs / 60_000) } ?: "no route"))
        }
    }

    @Test
    fun `a Strava archive comes in once`() = runBlocking {
        val archives = files.filter { it.name.endsWith(".zip", ignoreCase = true) }
        assumeTrue(archives.isNotEmpty())
        for (zip in archives) {
            val saved = mutableListOf<Imported>()
            var n = 0
            fun ctx(existing: List<Existing>) = ImportContext(
                Duplicates(existing), "UTC", 75.0, { s, _ -> s.key }, newId = { "id${n++}" }, save = { saved += it },
            )
            val first = StravaArchive { zip.inputStream() }.import(ctx(emptyList())) { _, _ -> }
            println("${zip.name}: $first")
            val again = StravaArchive { zip.inputStream() }.import(
                ctx(saved.map { Existing(it.activity.sport, it.activity.startTime, it.activity.distanceM, it.activity.source, it.activity.sourceId) }),
            ) { _, _ -> }
            assertEquals(0, again.imported)
            assertTrue(first.imported > 0)
        }
    }
}
