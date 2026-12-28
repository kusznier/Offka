package app.kusz.offka.core.resolve

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneNumbersTest {
    @Test
    fun `dialledNumber keeps digits and dialing symbols, without spaces or a leading zero pair`() {
        assertEquals("48600100200", dialledNumber("+48 (600) 100-200"))
        assertEquals("48600100200", dialledNumber("0048 600 100 200"))
        assertEquals("600100200", dialledNumber(" 600 100 200 "))
        assertEquals("*100#", dialledNumber("*100#"))
        assertEquals("12,34;56", dialledNumber("12, 34; 56"))
        assertEquals("", dialledNumber("00"))
    }

    @Test
    fun `sameNumber matches Polish local numbers with any Polish country-code form`() {
        val local = "600 100 200"
        listOf(
            "600100200",
            "600-100-200",
            "+48 600 100 200",
            "+48600100200",
            "0048 600 100 200",
            "48 600 100 200",
        ).forEach { number ->
            assertTrue(sameNumber(local, number), number)
            assertTrue(sameNumber(number, local), number)
        }
        assertTrue(sameNumber("+48 600 100 200", "0048 600 100 200"))
        assertTrue(sameNumber("*100#", "*100#"))
    }

    @Test
    fun `sameNumber does not treat a foreign country code as a Polish local number`() {
        assertFalse(sameNumber("+1 600 100 200", "600 100 200"))
        assertFalse(sameNumber("1 600 100 200", "600 100 200"))
        assertFalse(sameNumber("+49 600 100 200", "600 100 200"))
        assertFalse(sameNumber("600 100 200", "+44 600 100 200"))
        assertFalse(sameNumber("Unknown", "Unknown"))
        assertFalse(sameNumber(" ", " "))
    }

    @Test
    fun `displayNumber groups Polish and ordinary numbers, and keeps dialing symbols`() {
        assertEquals("+48 600 100 200", displayNumber("0048 600 100 200"))
        assertEquals("+48 600 100 200", displayNumber("48 600 100 200"))
        assertEquals("+48 600 100 200", displayNumber("+48 600 100 200"))
        assertEquals("+48 600 100 200", displayNumber("+48 600-100-200"))
        assertEquals("600 100 200", displayNumber("600 100 200"))
        assertEquals("+491 234 567", displayNumber("+49 123 4567"))

        assertEquals("12 34", displayNumber("1234"))
        assertEquals("123 45 67", displayNumber("1234567"))
        assertEquals("1", displayNumber("1"))
        assertEquals("12", displayNumber("12"))
        assertEquals("123", displayNumber("123"))

        assertEquals("*100#", displayNumber(" *100# "))
        assertEquals("*100#;12,34", displayNumber(" *100#;12,34 "))
        assertEquals("12,34;56", displayNumber("12,34;56"))
        assertEquals("Unknown", displayNumber("  Unknown  "))
    }

    @Test
    fun `dialability requires at least one digit after dial normalization`() {
        assertTrue(isDialable("600 100 200"))
        assertTrue(isDialable("+48 600 100 200"))
        assertTrue(isDialable("*100#"))
        assertTrue(isDialable("12,34;56"))
        assertFalse(isDialable(null))
        assertFalse(isDialable(""))
        assertFalse(isDialable("   "))
        assertFalse(isDialable("Unknown"))
        assertFalse(isDialable("Private"))
        assertFalse(isDialable("*#;,"))
        assertFalse(isDialable("00"))
    }
}
