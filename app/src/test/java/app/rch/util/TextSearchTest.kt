package app.rch.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {

    @Test
    fun `script, case and marks do not matter`() {
        assertEquals("beograd", TextSearch.normalize("Београд"))
        assertEquals("cacak", TextSearch.normalize("Čačak"))
        assertEquals("djerdap", TextSearch.normalize("Ђердап"))
        assertEquals("djerdap", TextSearch.normalize("Đerdap"))
        assertEquals("ljubljana njegos dzak", TextSearch.normalize("Љубљана Његош Џак"))
        assertEquals("cafe", TextSearch.normalize("Café"))
    }

    @Test
    fun `every word must be found, in any field`() {
        val fields = listOf("Jutarnje trčanje", "Ada Ciganlija, krug", "Београд")
        assertTrue(TextSearch.matches("ada beograd", fields))
        assertTrue(TextSearch.matches("TRCANJE", fields))
        assertTrue(TextSearch.matches("", fields))
        assertTrue(TextSearch.matches("  ", fields))
        assertFalse(TextSearch.matches("ada novi sad", fields))
        assertTrue(TextSearch.matches("krug", listOf(null, "krug")))
    }
}
