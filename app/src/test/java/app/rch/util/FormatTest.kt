package app.rch.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormatTest {
    private val sr = Locale.forLanguageTag("sr-Latn")
    private val en = Locale.ENGLISH

    @Test
    fun `kilometers use the language's decimal mark and never round up`() {
        assertEquals("5,84", Format.km(5843.0, sr))
        assertEquals("5.84", Format.km(5843.0, en))
        assertEquals("5,99", Format.km(5999.9, sr))
        assertEquals("0,00", Format.km(0.0, sr))
        assertEquals("42,2", Format.kmShort(42_195.0, sr))
        assertEquals("1.095,4", Format.kmShort(1_095_400.0, sr))
    }

    @Test
    fun `durations switch to hours after 59 minutes`() {
        assertEquals("0:00", Format.duration(0))
        assertEquals("30:21", Format.duration(1_821_400))
        assertEquals("1:02:03", Format.duration(3_723_000))
    }

    @Test
    fun `pace in minutes per kilometer, a dash when standing`() {
        assertEquals("5:00", Format.pace(1000.0 / 300))
        assertEquals("5:11", Format.pace(1000.0 / 311))
        assertEquals(Format.NO_VALUE, Format.pace(0.1))
        assertEquals(Format.NO_VALUE, Format.pace(null))
    }

    @Test
    fun `speed in km per hour with one decimal`() {
        assertEquals("24,3", Format.speed(24.3 / 3.6, sr))
        assertEquals("24.0", Format.speed(24.0 / 3.6, en))
        assertEquals(Format.DASH, Format.speed(null, sr))
    }
}
