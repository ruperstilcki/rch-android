package app.rch.importer

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/**
 * A small reader of Garmin's FIT format (FIT protocol 1.0 and 2.0), enough for an activity:
 * the GPS records, the timer's stops and starts, and the sport. Everything else is skipped.
 *
 * Layout: a 12 or 14 byte header with ".FIT" at offset 8, then definition messages (which
 * fields a local message type has) and data messages that follow them.
 */
internal object FitParser {
    private const val MSG_SPORT = 12
    private const val MSG_SESSION = 18
    private const val MSG_RECORD = 20
    private const val MSG_EVENT = 21
    private const val MSG_ACTIVITY = 34

    private const val FIELD_TIMESTAMP = 253

    /** Seconds from 1970-01-01 to FIT's epoch, 1989-12-31 00:00 UTC. */
    private const val FIT_EPOCH_S = 631_065_600L
    private const val SEMICIRCLES_TO_DEG = 180.0 / 2147483648.0

    private class Field(val number: Int, val size: Int, val baseType: Int)

    private class Definition(val global: Int, val bigEndian: Boolean, val fields: List<Field>, val developerBytes: Int)

    fun parse(input: InputStream): TrackFile {
        val data = DataInputStream(input)
        val headerSize = data.readUnsignedByte()
        if (headerSize < 12) throw UnreadableFileException("Bad FIT header")
        data.readUnsignedByte() // protocol version
        data.readUnsignedShort() // profile version
        val dataSize = readInt32(data, false)
        val tag = ByteArray(4).also { data.readFully(it) }
        if (String(tag, Charsets.US_ASCII) != ".FIT") throw UnreadableFileException("Not a FIT file")
        skip(data, headerSize - 12L)

        val definitions = arrayOfNulls<Definition>(16)
        val segments = mutableListOf(mutableListOf<FilePoint>())
        var lastTimestamp = 0L
        var sport: Int? = null
        var sessionSport: Int? = null
        var utcOffsetS: Int? = null
        var stopped = false
        var read = 0L

        while (read < dataSize) {
            val header = try {
                data.readUnsignedByte()
            } catch (_: EOFException) {
                break
            }
            read++
            if (header and 0x80 != 0) {
                // Compressed timestamp header: local type in bits 5-6, a 5-bit time offset.
                val local = (header shr 5) and 0x03
                val offset = (header and 0x1F).toLong()
                lastTimestamp = if (offset >= (lastTimestamp and 0x1F)) {
                    (lastTimestamp and 0x1FL.inv()) + offset
                } else {
                    (lastTimestamp and 0x1FL.inv()) + offset + 0x20
                }
                val def = definitions[local] ?: throw UnreadableFileException("Data before its definition")
                val values = readValues(data, def)
                read += def.fields.sumOf { it.size } + def.developerBytes
                if (def.global == MSG_RECORD && !stopped) record(values, lastTimestamp)?.let { segments.last() += it }
                continue
            }
            val local = header and 0x0F
            if (header and 0x40 != 0) {
                // Definition message.
                data.readUnsignedByte() // reserved
                val bigEndian = data.readUnsignedByte() == 1
                val global = readInt16(data, bigEndian)
                val count = data.readUnsignedByte()
                val fields = List(count) { Field(data.readUnsignedByte(), data.readUnsignedByte(), data.readUnsignedByte()) }
                read += 5 + count * 3L
                var developerBytes = 0
                if (header and 0x20 != 0) {
                    val devCount = data.readUnsignedByte()
                    read += 1 + devCount * 3L
                    repeat(devCount) {
                        data.readUnsignedByte()
                        developerBytes += data.readUnsignedByte()
                        data.readUnsignedByte()
                    }
                }
                definitions[local] = Definition(global, bigEndian, fields, developerBytes)
                continue
            }
            val def = definitions[local] ?: throw UnreadableFileException("Data before its definition")
            val values = readValues(data, def)
            read += def.fields.sumOf { it.size } + def.developerBytes
            values[FIELD_TIMESTAMP]?.let { lastTimestamp = it }
            when (def.global) {
                MSG_RECORD -> if (!stopped) record(values, lastTimestamp)?.let { segments.last() += it }
                MSG_EVENT -> {
                    // Timer (event 0): start 0, stop 1, stop_all 4, stop_disable 8, stop_disable_all 9.
                    if (values[0] == 0L) {
                        when (values[1]) {
                            0L -> if (stopped) {
                                stopped = false
                                if (segments.last().isNotEmpty()) segments += mutableListOf<FilePoint>()
                            }
                            1L, 4L, 8L, 9L -> stopped = true
                        }
                    }
                }
                MSG_SESSION -> if (sessionSport == null) sessionSport = values[5]?.toInt()
                MSG_SPORT -> if (sport == null) sport = values[0]?.toInt()
                MSG_ACTIVITY -> {
                    val local = values[5]
                    val utc = values[FIELD_TIMESTAMP]
                    if (local != null && utc != null) utcOffsetS = (local - utc).toInt().takeIf { it in -14 * 3600..14 * 3600 }
                }
            }
        }

        val fitSport = sessionSport ?: sport
        return TrackFile(
            sport = SportNames.fit(fitSport),
            sportName = SportNames.fitName(fitSport),
            segments = segments.filter { it.isNotEmpty() },
            utcOffsetS = utcOffsetS,
        )
    }

    private fun record(values: Map<Int, Long>, timestamp: Long): FilePoint? {
        val latRaw = values[0] ?: return null
        val lonRaw = values[1] ?: return null
        if (timestamp == 0L) return null
        val lat = latRaw * SEMICIRCLES_TO_DEG
        val lon = lonRaw * SEMICIRCLES_TO_DEG
        if (!validLatLon(lat, lon)) return null
        val alt = (values[78] ?: values[2])?.let { it / 5.0 - 500.0 }
        val speed = (values[73] ?: values[6])?.let { (it / 1000.0).toFloat() }
        return FilePoint((timestamp + FIT_EPOCH_S) * 1000, lat, lon, alt, speed)
    }

    /** The numeric fields of one message by field number; invalid values are left out. */
    private fun readValues(data: DataInputStream, def: Definition): Map<Int, Long> {
        val values = HashMap<Int, Long>(def.fields.size)
        for (f in def.fields) {
            val bytes = ByteArray(f.size)
            data.readFully(bytes)
            value(bytes, f, def.bigEndian)?.let { values[f.number] = it }
        }
        skip(data, def.developerBytes.toLong())
        return values
    }

    private fun value(bytes: ByteArray, f: Field, bigEndian: Boolean): Long? {
        val type = f.baseType and 0x1F
        val width = when (type) {
            0x00, 0x01, 0x02, 0x0A, 0x0D -> 1
            0x03, 0x04, 0x0B -> 2
            0x05, 0x06, 0x0C -> 4
            else -> return null // strings, floats and 64-bit values are not needed here
        }
        if (bytes.size < width) return null
        var raw = 0L
        for (i in 0 until width) {
            val b = bytes[if (bigEndian) i else width - 1 - i].toLong() and 0xFF
            raw = (raw shl 8) or b
        }
        return when (type) {
            0x01 -> if (raw == 0x7FL) null else raw.toByte().toLong()
            0x03 -> if (raw == 0x7FFFL) null else raw.toShort().toLong()
            0x05 -> if (raw == 0x7FFFFFFFL) null else raw.toInt().toLong()
            0x0A, 0x0B, 0x0C -> if (raw == 0L) null else raw
            0x00, 0x02, 0x0D -> if (raw == 0xFFL) null else raw
            0x04 -> if (raw == 0xFFFFL) null else raw
            0x06 -> if (raw == 0xFFFFFFFFL) null else raw
            else -> null
        }
    }

    private fun readInt16(data: DataInputStream, bigEndian: Boolean): Int {
        val a = data.readUnsignedByte()
        val b = data.readUnsignedByte()
        return if (bigEndian) (a shl 8) or b else (b shl 8) or a
    }

    private fun readInt32(data: DataInputStream, bigEndian: Boolean): Long {
        val b = IntArray(4) { data.readUnsignedByte() }
        return if (bigEndian) {
            (b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()
        } else {
            (b[3].toLong() shl 24) or (b[2].toLong() shl 16) or (b[1].toLong() shl 8) or b[0].toLong()
        }
    }

    private fun skip(data: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val skipped = data.skip(left)
            if (skipped <= 0) {
                data.readByte()
                left--
            } else {
                left -= skipped
            }
        }
    }
}
