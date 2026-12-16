package app.rch.importer

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import javax.xml.parsers.SAXParserFactory

/** Times in GPX and TCX: ISO 8601 with "Z" or an offset; without one they are UTC. */
internal fun parseIsoTime(text: String): Long? {
    val t = text.trim()
    if (t.isEmpty()) return null
    return try {
        OffsetDateTime.parse(t, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(t, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

/**
 * A SAX handler that knows the path of open elements by local name (namespace prefixes ignored)
 * and collects their text. Streams, so a long track never sits in memory as XML.
 */
internal abstract class PathHandler : DefaultHandler() {
    protected val path = ArrayList<String>()
    private val text = StringBuilder()

    protected abstract fun start(name: String, attributes: Attributes)
    protected abstract fun end(name: String, text: String)

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
        val name = localOf(localName, qName)
        path += name
        text.setLength(0)
        start(name, attributes)
    }

    override fun endElement(uri: String?, localName: String?, qName: String?) {
        val name = localOf(localName, qName)
        end(name, text.toString())
        text.setLength(0)
        if (path.isNotEmpty()) path.removeAt(path.lastIndex)
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (text.length < MAX_TEXT) text.appendRange(ch, start, start + length)
    }

    /** The element [depth] levels above the current one ("" if none). */
    protected fun parent(depth: Int = 1): String = path.getOrNull(path.size - 1 - depth) ?: ""

    protected fun Attributes.byLocalName(name: String): String? {
        for (i in 0 until length) if (localOf(getLocalName(i), getQName(i)) == name) return getValue(i)
        return null
    }

    private fun localOf(localName: String?, qName: String?): String =
        localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfter(':')

    companion object {
        private const val MAX_TEXT = 8_192

        fun parse(input: InputStream, handler: PathHandler) {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            val reader = factory.newSAXParser().xmlReader
            // No external entities or DTDs: a file must not make the parser reach out.
            runCatching { reader.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { reader.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            reader.contentHandler = handler
            reader.parse(InputSource(input))
        }
    }
}

/** GPX 1.0 and 1.1: tracks with segments; routes and waypoints have no times and are ignored. */
internal object GpxParser {
    fun parse(input: InputStream): TrackFile {
        val handler = Handler()
        PathHandler.parse(input, handler)
        return handler.result()
    }

    private class Handler : PathHandler() {
        private val segments = mutableListOf<MutableList<FilePoint>>()
        private var segment: MutableList<FilePoint>? = null
        private var name: String? = null
        private var description: String? = null
        private var type: String? = null
        private var lat = Double.NaN
        private var lon = Double.NaN
        private var time: Long? = null
        private var ele: Double? = null
        private var speed: Float? = null

        override fun start(name: String, attributes: Attributes) {
            when (name) {
                "trkseg" -> segment = mutableListOf<FilePoint>().also { segments += it }
                "trkpt" -> {
                    lat = attributes.byLocalName("lat")?.toDoubleOrNull() ?: Double.NaN
                    lon = attributes.byLocalName("lon")?.toDoubleOrNull() ?: Double.NaN
                    time = null
                    ele = null
                    speed = null
                }
            }
        }

        override fun end(name: String, text: String) {
            val inPoint = "trkpt" in path
            when {
                name == "trkpt" -> {
                    val t = time
                    if (t != null && !lat.isNaN() && !lon.isNaN() && validLatLon(lat, lon)) {
                        (segment ?: mutableListOf<FilePoint>().also { segments += it; segment = it }) +=
                            FilePoint(t, lat, lon, ele, speed)
                    }
                }
                inPoint && name == "time" -> time = parseIsoTime(text)
                inPoint && name == "ele" -> ele = text.trim().toDoubleOrNull()
                inPoint && name == "speed" -> speed = text.trim().toFloatOrNull()?.takeIf { it >= 0 }
                name == "trkseg" -> segment = null
                parent() == "trk" && name == "name" -> this.name = text.trim().ifEmpty { null }
                parent() == "trk" && name == "desc" -> description = text.trim().ifEmpty { null }
                parent() == "trk" && name == "type" -> type = text.trim().ifEmpty { null }
                parent() == "metadata" && name == "name" && this.name == null -> this.name = text.trim().ifEmpty { null }
            }
        }

        fun result() = TrackFile(
            sport = SportNames.fromFile(type),
            sportName = type,
            name = name,
            description = description,
            segments = segments.filter { it.isNotEmpty() },
        )
    }
}

/** Garmin's Training Center XML: each Track inside a Lap is a piece without a manual pause. */
internal object TcxParser {
    fun parse(input: InputStream): TrackFile {
        val handler = Handler()
        PathHandler.parse(input, handler)
        return handler.result()
    }

    private class Handler : PathHandler() {
        private val segments = mutableListOf<MutableList<FilePoint>>()
        private var sportName: String? = null
        private var notes: String? = null
        private var activities = 0
        private var time: Long? = null
        private var lat = Double.NaN
        private var lon = Double.NaN
        private var alt: Double? = null
        private var speed: Float? = null

        override fun start(name: String, attributes: Attributes) {
            when (name) {
                "Activity" -> {
                    activities++
                    if (activities == 1) sportName = attributes.byLocalName("Sport")
                }
                "Track" -> if (activities == 1) segments += mutableListOf<FilePoint>()
                "Trackpoint" -> {
                    time = null
                    lat = Double.NaN
                    lon = Double.NaN
                    alt = null
                    speed = null
                }
            }
        }

        override fun end(name: String, text: String) {
            // One activity per file; a multisport file keeps only its first part.
            if (activities != 1) return
            val inPoint = "Trackpoint" in path
            when {
                name == "Trackpoint" -> {
                    val t = time
                    if (t != null && !lat.isNaN() && !lon.isNaN() && validLatLon(lat, lon)) {
                        segments.lastOrNull()?.add(FilePoint(t, lat, lon, alt, speed))
                    }
                }
                inPoint && name == "Time" -> time = parseIsoTime(text)
                inPoint && name == "LatitudeDegrees" -> lat = text.trim().toDoubleOrNull() ?: Double.NaN
                inPoint && name == "LongitudeDegrees" -> lon = text.trim().toDoubleOrNull() ?: Double.NaN
                inPoint && name == "AltitudeMeters" -> alt = text.trim().toDoubleOrNull()
                inPoint && name == "Speed" -> speed = text.trim().toFloatOrNull()?.takeIf { it >= 0 }
                name == "Notes" && parent() == "Activity" -> notes = text.trim().ifEmpty { null }
            }
        }

        fun result() = TrackFile(
            sport = SportNames.fromFile(sportName),
            sportName = sportName,
            description = notes,
            segments = segments.filter { it.isNotEmpty() },
        )
    }
}

internal fun validLatLon(lat: Double, lon: Double) =
    lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)
