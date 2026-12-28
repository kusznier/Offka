package app.kusz.offka.core.answer

import app.kusz.offka.core.interpret.NotUnderstood
import app.kusz.offka.core.interpret.interpret
import app.kusz.offka.core.interpret.wordsOf
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DecimalsTest {
    private fun assertDecimal(text: String, expected: String, length: Int) {
        val found = assertNotNull(decimalAt(wordsOf(text), 0), text)
        assertEquals(0, found.value.compareTo(BigDecimal(expected)), text)
        assertEquals(length, found.length, text)
    }

    @Test
    fun `numbers written with digits, including a decimal point or comma`() {
        assertDecimal("12", "12", 1)
        assertDecimal("1000", "1000", 1)
        assertDecimal("2,5", "2.5", 1)
        assertDecimal("2.25", "2.25", 1)
        assertDecimal("1,500", "1.5", 1)
        assertDecimal("0.125", "0.125", 1)
        assertDecimal("5 i pół", "5.5", 3)
        assertDecimal("5 i 7", "5", 1)
        listOf("1.500", "12.000", "250.125").forEach { assertNull(decimalAt(wordsOf(it), 0), it) }
        assertEquals(NotUnderstood, interpret("Ile to 1.500 razy 2"))
        assertDecimal("0", "0", 1)
        assertEquals(42, assertNotNull(integerAt(wordsOf("42"), 0)).value)
        assertEquals(1000, assertNotNull(integerAt(wordsOf("1000"), 0)).value)
    }

    @Test
    fun `numbers in words go up to 999`() {
        mapOf(
            "zero" to 0,
            "dwa" to 2,
            "dwie" to 2,
            "piętnaście" to 15,
            "dwadzieścia pięć" to 25,
            "sto dwadzieścia" to 120,
            "trzysta czterdzieści cztery" to 344,
            "dziewięćset dziewięćdziesiąt dziewięć" to 999,
        ).forEach { (text, number) ->
            val found = assertNotNull(integerAt(wordsOf(text), 0), text)
            assertEquals(number, found.value, text)
        }
        assertEquals(50, assertNotNull(integerAt(wordsOf("pięćdziesiąt"), 0)).value)
    }

    @Test
    fun `fractions and decimals in words`() {
        assertDecimal("dwa przecinek pięć", "2.5", 3)
        assertDecimal("dwa i pół", "2.5", 3)
        assertDecimal("pół", "0.5", 1)
        assertDecimal("ćwierć", "0.25", 1)
        assertDecimal("półtora", "1.5", 1)
        assertDecimal("półtorej", "1.5", 1)
        assertDecimal("dwa przecinek dwadzieścia pięć", "2.25", 4)
        assertDecimal("pięćdziesiąt przecinek zero pięć", "50.05", 4)
    }

    @Test
    fun `genitive forms are read as their cardinal`() {
        mapOf("dwóch" to 2, "trzech" to 3, "piętnastu" to 15, "osiemdziesięciu" to 80).forEach { (word, number) ->
            assertDecimal(word, number.toString(), 1)
        }
    }

    @Test
    fun `anything else is not a number`() {
        assertNull(decimalAt(wordsOf("cebula"), 0))
        assertNull(decimalAt(wordsOf(""), 0))
        assertNull(integerAt(wordsOf("pół"), 0))
        assertTrue(isNumericWord("12"))
        assertTrue(isNumericWord("pol"))
        assertTrue(isNumericWord("osiemdziesieciu"))
        assertFalse(isNumericWord("cebula"))
    }
}
