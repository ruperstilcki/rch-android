package app.rch.importer

import app.rch.domain.Sport
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** A point as a file gives it: [time] in epoch ms, altitude and speed only when the file has them. */
data class FilePoint(
    val time: Long,
    val lat: Double,
    val lon: Double,
    val altM: Double? = null,
    val speedMps: Float? = null,
)

/**
 * What a GPX, TCX or FIT file holds (SPEC §10). [segments] are split where the recording was
 * paused by hand; a device's own auto-pause only leaves a gap in the times.
 */
data class TrackFile(
    val sport: Sport?,
    /** The sport as the file names it, for the report when it is none of ours. */
    val sportName: String? = null,
    val name: String? = null,
    val description: String? = null,
    val segments: List<List<FilePoint>> = emptyList(),
    /** Seconds east of UTC at the start, when the file says (FIT). */
    val utcOffsetS: Int? = null,
) {
    val points: Int get() = segments.sumOf { it.size }
    val startTime: Long? get() = segments.firstOrNull { it.isNotEmpty() }?.first()?.time
}

enum class TrackFormat { GPX, TCX, FIT }

/** A file that is not GPX, TCX or FIT, or is broken. */
class UnreadableFileException(message: String, cause: Throwable? = null) : IOException(message, cause)

object TrackFiles {
    private val EXTENSIONS = listOf(".gpx", ".tcx", ".fit")

    /** Whether the name looks like a track file, packed with gzip or not. */
    fun isTrackName(name: String): Boolean {
        val n = name.lowercase().removeSuffix(".gz")
        return EXTENSIONS.any { n.endsWith(it) }
    }

    /**
     * Reads a track file, unpacking gzip first. The format comes from the content, so a file
     * with a wrong or missing name still works. Does not close [input].
     */
    fun read(input: InputStream): TrackFile {
        var stream: InputStream = BufferedInputStream(input, BUFFER)
        if (isGzip(stream)) stream = BufferedInputStream(GZIPInputStream(stream, BUFFER), BUFFER)
        val format = detect(stream) ?: throw UnreadableFileException("Not a GPX, TCX or FIT file")
        return try {
            when (format) {
                TrackFormat.GPX -> GpxParser.parse(stream)
                TrackFormat.TCX -> TcxParser.parse(stream)
                TrackFormat.FIT -> FitParser.parse(stream)
            }
        } catch (e: UnreadableFileException) {
            throw e
        } catch (e: Exception) {
            throw UnreadableFileException("Broken $format file: ${e.message}", e)
        }
    }

    private fun isGzip(stream: InputStream): Boolean {
        stream.mark(2)
        val a = stream.read()
        val b = stream.read()
        stream.reset()
        return a == 0x1f && b == 0x8b
    }

    /** By the first bytes: ".FIT" at offset 8, or the XML root element. */
    fun detect(stream: InputStream): TrackFormat? {
        stream.mark(SNIFF)
        val head = ByteArray(SNIFF)
        var n = 0
        while (n < SNIFF) {
            val read = stream.read(head, n, SNIFF - n)
            if (read < 0) break
            n += read
        }
        stream.reset()
        if (n >= 12 && head[8] == '.'.code.toByte() && head[9] == 'F'.code.toByte() &&
            head[10] == 'I'.code.toByte() && head[11] == 'T'.code.toByte()
        ) {
            return TrackFormat.FIT
        }
        val text = String(head, 0, n, Charsets.ISO_8859_1)
        return when {
            Regex("<(\\w+:)?gpx[\\s>]").containsMatchIn(text) -> TrackFormat.GPX
            Regex("<(\\w+:)?TrainingCenterDatabase[\\s>]").containsMatchIn(text) -> TrackFormat.TCX
            else -> null
        }
    }

    private const val BUFFER = 64 * 1024
    private const val SNIFF = 4096
}
