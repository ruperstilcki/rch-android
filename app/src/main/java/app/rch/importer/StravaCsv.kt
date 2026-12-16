package app.rch.importer

import java.io.Reader
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** One line of Strava's `activities.csv`; times in seconds, distances in meters, speeds in m/s. */
data class StravaRow(
    val id: String,
    /** Start in epoch ms; Strava writes it in UTC. Null if the date could not be read. */
    val startTime: Long?,
    val name: String,
    val type: String,
    val description: String,
    /** Path inside the archive ("activities/123.fit.gz"), empty without a file. */
    val filename: String,
    val elapsedS: Double?,
    val movingS: Double?,
    val distanceM: Double?,
    val elevationGainM: Double?,
    val elevationLossM: Double?,
    val elevationLowM: Double?,
    val elevationHighM: Double?,
    val maxSpeed: Double?,
    val calories: Double?,
)

/**
 * Reads `activities.csv` from a Strava archive (SPEC §10.1). Some column names appear twice:
 * the first "Distance" is in km and the second in meters, so columns are found by name and the
 * last one with a value wins where Strava repeats them.
 */
object StravaCsv {
    fun parse(reader: Reader): List<StravaRow> {
        val records = records(reader)
        if (records.isEmpty()) return emptyList()
        val header = records.first().map { it.trim().removePrefix("\uFEFF") }
        val columns = HashMap<String, MutableList<Int>>()
        header.forEachIndexed { i, name -> columns.getOrPut(name.lowercase()) { mutableListOf() } += i }
        require("activity id" in columns && "activity type" in columns) { "Not Strava's activities.csv" }

        fun List<String>.text(name: String): String =
            columns[name]?.asReversed()?.firstNotNullOfOrNull { getOrNull(it)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()

        fun List<String>.number(name: String): Double? =
            columns[name]?.asReversed()?.firstNotNullOfOrNull { getOrNull(it)?.let(::parseNumber) }

        return records.drop(1).filter { row -> row.any { it.isNotBlank() } }.map { row ->
            val distances = columns["distance"].orEmpty()
            // With two Distance columns the second is in meters; a lone one is in kilometers.
            val distanceM = if (distances.size >= 2) row.number("distance") else row.number("distance")?.times(1000)
            StravaRow(
                id = row.text("activity id"),
                startTime = parseDate(row.text("activity date")),
                name = row.text("activity name"),
                type = row.text("activity type"),
                description = row.text("activity description"),
                filename = row.text("filename"),
                elapsedS = row.number("elapsed time"),
                movingS = row.number("moving time"),
                distanceM = distanceM,
                elevationGainM = row.number("elevation gain"),
                elevationLossM = row.number("elevation loss"),
                elevationLowM = row.number("elevation low"),
                elevationHighM = row.number("elevation high"),
                maxSpeed = row.number("max speed"),
                calories = row.number("calories"),
            )
        }
    }

    private val DATE_FORMATS = listOf(
        DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy, H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    )

    /** "Dec 16, 2026, 7:18:43 PM" in UTC; newer files put a narrow space before PM. */
    fun parseDate(text: String): Long? {
        val t = text.replace(' ', ' ').replace(' ', ' ').trim()
        if (t.isEmpty()) return null
        for (format in DATE_FORMATS) {
            try {
                return LocalDateTime.parse(t, format).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: DateTimeParseException) {
            }
        }
        return null
    }

    /** Numbers use a dot; a lone comma is read as a decimal comma. */
    private fun parseNumber(text: String): Double? {
        val t = text.trim()
        return t.toDoubleOrNull() ?: if (t.count { it == ',' } == 1 && '.' !in t) t.replace(',', '.').toDoubleOrNull() else null
    }

    /** RFC 4180: commas, quotes doubled inside quotes, line breaks inside quoted fields. */
    internal fun records(reader: Reader): List<List<String>> {
        val records = mutableListOf<List<String>>()
        var fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var c = reader.read()
        while (c >= 0) {
            val ch = c.toChar()
            if (quoted) {
                if (ch == '"') {
                    val next = reader.read()
                    if (next == '"'.code) {
                        field.append('"')
                    } else {
                        quoted = false
                        c = next
                        continue
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> quoted = true
                    ',' -> {
                        fields += field.toString()
                        field.setLength(0)
                    }
                    '\r' -> Unit
                    '\n' -> {
                        fields += field.toString()
                        field.setLength(0)
                        records += fields
                        fields = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            c = reader.read()
        }
        if (field.isNotEmpty() || fields.isNotEmpty()) {
            fields += field.toString()
            records += fields
        }
        return records
    }
}
