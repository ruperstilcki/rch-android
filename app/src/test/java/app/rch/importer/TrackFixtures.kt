package app.rch.importer

import app.rch.domain.Sample
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes simulated tracks as GPX, TCX and FIT files, the way devices and Strava write them. */
object TrackFixtures {

    fun gpx(segments: List<List<Sample>>, type: String? = "running", name: String? = "Evening Run"): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx creator="StravaGPX" version="1.1" xmlns="http://www.topografix.com/GPX/1/1" """)
        append("""xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">""").append('\n')
        append("<metadata><time>${iso(segments.first().first().time)}</time></metadata>\n")
        append("<trk>")
        name?.let { append("<name>").append(it.replace("&", "&amp;")).append("</name>") }
        type?.let { append("<type>$it</type>") }
        append('\n')
        for (seg in segments) {
            append("<trkseg>\n")
            for (s in seg) {
                append("""<trkpt lat="${s.lat}" lon="${s.lon}">""")
                s.gpsAltM?.let { append("<ele>%.1f</ele>".format(java.util.Locale.ROOT, it)) }
                append("<time>${iso(s.time)}</time>")
                append("<extensions><gpxtpx:TrackPointExtension><gpxtpx:hr>140</gpxtpx:hr></gpxtpx:TrackPointExtension></extensions>")
                append("</trkpt>\n")
            }
            append("</trkseg>\n")
        }
        append("</trk></gpx>\n")
    }

    fun tcx(segments: List<List<Sample>>, sport: String = "Biking"): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2" """)
        append("""xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2">""").append('\n')
        append("""<Activities><Activity Sport="$sport"><Id>${iso(segments.first().first().time)}</Id>""").append('\n')
        append("""<Lap StartTime="${iso(segments.first().first().time)}">""")
        for (seg in segments) {
            append("<Track>\n")
            for (s in seg) {
                append("<Trackpoint><Time>${iso(s.time)}</Time>")
                append("<Position><LatitudeDegrees>${s.lat}</LatitudeDegrees><LongitudeDegrees>${s.lon}</LongitudeDegrees></Position>")
                s.gpsAltM?.let { append("<AltitudeMeters>$it</AltitudeMeters>") }
                s.speedMps?.let { append("<Extensions><ns3:TPX><ns3:Speed>$it</ns3:Speed></ns3:TPX></Extensions>") }
                append("</Trackpoint>\n")
            }
            // An indoor point without position, as TCX files often have: skipped.
            append("<Trackpoint><Time>${iso(seg.last().time + 500)}</Time></Trackpoint>\n")
            append("</Track>\n")
        }
        append("</Lap><Notes>Easy spin</Notes></Activity></Activities></TrainingCenterDatabase>\n")
    }

    /**
     * A FIT activity: records with full and compressed timestamps, a timer stop and start between
     * segments, a big-endian definition and a developer field, so every path of the reader runs.
     */
    fun fit(segments: List<List<Sample>>, sport: Int = 17, utcOffsetS: Int = 3600): ByteArray {
        val body = ByteArrayOutputStream()
        fun u8(v: Int) = body.write(v and 0xFF)
        fun bytes(v: Long, size: Int, bigEndian: Boolean = false) {
            val b = ByteBuffer.allocate(8).order(if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
            b.putLong(0, if (bigEndian) v shl ((8 - size) * 8) else v)
            body.write(b.array(), 0, size)
        }
        fun define(local: Int, global: Int, fields: List<Triple<Int, Int, Int>>, bigEndian: Boolean = false, devFields: Int = 0) {
            u8(0x40 or local or (if (devFields > 0) 0x20 else 0))
            u8(0)
            u8(if (bigEndian) 1 else 0)
            if (bigEndian) { u8(global shr 8); u8(global) } else { u8(global); u8(global shr 8) }
            u8(fields.size)
            fields.forEach { (num, size, type) -> u8(num); u8(size); u8(type) }
            if (devFields > 0) {
                u8(devFields)
                repeat(devFields) { u8(it); u8(2); u8(0) }
            }
        }
        fun fitTime(ms: Long) = ms / 1000 - 631_065_600L
        fun semicircles(deg: Double) = Math.round(deg * 2147483648.0 / 180.0)

        // local 0: record with timestamp (little endian, one developer field of 2 bytes)
        define(0, 20, listOf(Triple(253, 4, 0x86), Triple(0, 4, 0x85), Triple(1, 4, 0x85), Triple(2, 2, 0x84), Triple(6, 2, 0x84)), devFields = 1)
        // local 1: record without timestamp, big endian, for compressed-timestamp headers
        define(1, 20, listOf(Triple(0, 4, 0x85), Triple(1, 4, 0x85), Triple(2, 2, 0x84), Triple(6, 2, 0x84)), bigEndian = true)
        // local 2: event
        define(2, 21, listOf(Triple(253, 4, 0x86), Triple(0, 1, 0x00), Triple(1, 1, 0x00)))

        fun record(s: Sample, compressed: Boolean) {
            val alt = ((s.gpsAltM ?: 0.0) + 500) * 5
            val speed = ((s.speedMps ?: 0f) * 1000).toLong()
            if (compressed) {
                u8(0x80 or (1 shl 5) or (fitTime(s.time) and 0x1F).toInt())
                bytes(semicircles(s.lat), 4, true)
                bytes(semicircles(s.lon), 4, true)
                bytes(Math.round(alt), 2, true)
                bytes(speed, 2, true)
            } else {
                u8(0)
                bytes(fitTime(s.time), 4)
                bytes(semicircles(s.lat), 4)
                bytes(semicircles(s.lon), 4)
                bytes(Math.round(alt), 2)
                bytes(speed, 2)
                bytes(0xBEEF, 2) // developer field
            }
        }
        fun event(time: Long, type: Int) {
            u8(2)
            bytes(fitTime(time), 4)
            u8(0)
            u8(type)
        }

        event(segments.first().first().time, 0)
        segments.forEachIndexed { i, seg ->
            if (i > 0) event(seg.first().time, 0)
            seg.forEachIndexed { j, s -> record(s, compressed = j % 2 == 1) }
            event(seg.last().time, 4)
        }
        val last = segments.last().last().time
        // local 3: session with the sport; local 4: activity with the local time
        define(3, 18, listOf(Triple(253, 4, 0x86), Triple(5, 1, 0x00), Triple(2, 4, 0x86)))
        u8(3); bytes(fitTime(last), 4); u8(sport); bytes(fitTime(segments.first().first().time), 4)
        define(4, 34, listOf(Triple(253, 4, 0x86), Triple(5, 4, 0x86)))
        u8(4); bytes(fitTime(last), 4); bytes(fitTime(last) + utcOffsetS, 4)

        val data = body.toByteArray()
        val out = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
        header.put(14.toByte()).put(0x20.toByte()).putShort(2132.toShort()).putInt(data.size).put(".FIT".toByteArray()).putShort(0.toShort())
        out.write(header.array())
        out.write(data)
        out.write(byteArrayOf(0, 0)) // CRC, not checked
        return out.toByteArray()
    }

    fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(bytes) } }.toByteArray()

    fun zip(entries: List<Pair<String, ByteArray>>): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z ->
            entries.forEach { (name, data) ->
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
    }.toByteArray()

    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()
}
