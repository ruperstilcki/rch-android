package app.rch.domain

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToLong

/**
 * The full track in a compact binary form for Firestore (SPEC §11): each value as the change from
 * the previous point, in variable-length integers, then gzip. About 30 KB for an hour of running.
 *
 * Precision: position 1e-6° (about 0.1 m), time 1 ms, accuracy and altitude 0.1 m, speed 0.01 m/s.
 */
object TrackCodec {
    const val FORMAT = 1

    /** Firestore allows 1 MiB a document; a part stays well under it. */
    const val PART_BYTES = 900_000

    private const val HAS_SPEED = 1
    private const val HAS_GPS_ALT = 2
    private const val HAS_BARO_ALT = 4
    private const val HAS_STEPS = 8
    private const val NEW_SEGMENT = 16

    fun encode(points: List<TrackPoint>): ByteArray {
        val raw = ByteArrayOutputStream(points.size * 14 + 8)
        raw.writeVarLong(points.size.toLong())
        var time = 0L
        var lat = 0L
        var lon = 0L
        var gpsAlt = 0L
        var baroAlt = 0L
        var steps = 0L
        var segment = 0
        for (p in points) {
            val s = p.sample
            var flags = 0
            if (s.speedMps != null) flags = flags or HAS_SPEED
            if (s.gpsAltM != null) flags = flags or HAS_GPS_ALT
            if (s.baroAltM != null) flags = flags or HAS_BARO_ALT
            if (s.steps != null) flags = flags or HAS_STEPS
            if (p.segment != segment) flags = flags or NEW_SEGMENT
            raw.write(flags)

            raw.writeSigned(s.time - time).also { time = s.time }
            val la = (s.lat * 1e6).roundToLong()
            val lo = (s.lon * 1e6).roundToLong()
            raw.writeSigned(la - lat).also { lat = la }
            raw.writeSigned(lo - lon).also { lon = lo }
            raw.writeVarLong((s.accuracyM * 10).roundToLong().coerceAtLeast(0))
            s.speedMps?.let { raw.writeVarLong((it * 100).roundToLong().coerceAtLeast(0)) }
            s.gpsAltM?.let { val a = (it * 10).roundToLong(); raw.writeSigned(a - gpsAlt); gpsAlt = a }
            s.baroAltM?.let { val a = (it * 10).roundToLong(); raw.writeSigned(a - baroAlt); baroAlt = a }
            s.steps?.let { raw.writeSigned(it - steps); steps = it.toLong() }
            if (p.segment != segment) {
                raw.writeVarLong(p.segment.toLong())
                segment = p.segment
            }
        }
        val zipped = ByteArrayOutputStream(raw.size() / 2 + 64)
        GZIPOutputStream(zipped).use { it.write(raw.toByteArray()) }
        return zipped.toByteArray()
    }

    fun decode(bytes: ByteArray): List<TrackPoint> {
        val input = GZIPInputStream(ByteArrayInputStream(bytes)).buffered()
        val count = input.readVarLong().toInt()
        require(count in 0..MAX_POINTS) { "bad point count $count" }
        val points = ArrayList<TrackPoint>(count)
        var time = 0L
        var lat = 0L
        var lon = 0L
        var gpsAlt = 0L
        var baroAlt = 0L
        var steps = 0L
        var segment = 0
        repeat(count) {
            val flags = input.read()
            require(flags >= 0) { "track ends early" }
            time += input.readSigned()
            lat += input.readSigned()
            lon += input.readSigned()
            val accuracy = input.readVarLong() / 10f
            val speed = if (flags and HAS_SPEED != 0) input.readVarLong() / 100f else null
            val gps = if (flags and HAS_GPS_ALT != 0) { gpsAlt += input.readSigned(); gpsAlt / 10.0 } else null
            val baro = if (flags and HAS_BARO_ALT != 0) { baroAlt += input.readSigned(); baroAlt / 10.0 } else null
            val stepCount = if (flags and HAS_STEPS != 0) { steps += input.readSigned(); steps.toInt() } else null
            if (flags and NEW_SEGMENT != 0) segment = input.readVarLong().toInt()
            points += TrackPoint(Sample(time, lat / 1e6, lon / 1e6, accuracy, speed, gps, baro, stepCount), segment)
        }
        return points
    }

    /** The encoded track cut into parts for documents of at most [PART_BYTES]. */
    fun split(bytes: ByteArray): List<ByteArray> =
        if (bytes.isEmpty()) listOf(bytes) else (bytes.indices step PART_BYTES).map { bytes.copyOfRange(it, minOf(it + PART_BYTES, bytes.size)) }

    fun join(parts: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream(parts.sumOf { it.size })
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    /** A day at one fix a second is 86 400; this guards against a broken file, not a real limit. */
    private const val MAX_POINTS = 2_000_000

    private fun OutputStream.writeVarLong(value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) {
            write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
        write(v.toInt())
    }

    private fun OutputStream.writeSigned(value: Long) = writeVarLong((value shl 1) xor (value shr 63))

    private fun InputStream.readVarLong(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = read()
            require(b >= 0) { "track ends early" }
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            require(shift < 64) { "bad number in track" }
        }
    }

    private fun InputStream.readSigned(): Long {
        val v = readVarLong()
        return (v ushr 1) xor -(v and 1)
    }
}
