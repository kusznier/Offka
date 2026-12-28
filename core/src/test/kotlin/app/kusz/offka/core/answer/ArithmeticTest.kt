package app.kusz.offka.core.answer

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ArithmeticTest {
    private fun value(sum: Sum): BigDecimal = assertIs<ArithmeticOutcome.Value>(calculate(sum)).value

    private fun assertNumber(expected: String, sum: Sum) =
        assertEquals(0, value(sum).compareTo(BigDecimal(expected)), "$sum")

    @Test
    fun `every operation works on two numbers`() {
        assertNumber("84", Sum(BigDecimal("12"), SumOperator.TIMES, BigDecimal("7")))
        assertNumber("19", Sum(BigDecimal("12"), SumOperator.PLUS, BigDecimal("7")))
        assertNumber("5", Sum(BigDecimal("12"), SumOperator.MINUS, BigDecimal("7")))
        assertNumber("12", Sum(BigDecimal("15"), SumOperator.PERCENT_OF, BigDecimal("80")))
        assertNumber("12.4", Sum(BigDecimal("15.5"), SumOperator.PERCENT_OF, BigDecimal("80")))
        assertNumber("2.5", Sum(BigDecimal("7.5"), SumOperator.DIVIDED_BY, BigDecimal("3")))
        assertNumber("2.75", Sum(BigDecimal("2.5"), SumOperator.PLUS, BigDecimal("0.25")))
        assertNumber("0.3", Sum(BigDecimal("0.1"), SumOperator.PLUS, BigDecimal("0.2")))
    }

    @Test
    fun `division keeps enough digits and rounds only when shown`() {
        val third = value(Sum(BigDecimal("10"), SumOperator.DIVIDED_BY, BigDecimal("3")))
        assertEquals("3,33", formatDecimal(third))
        assertTrue(isRounded(third))
        assertFalse(third.compareTo(BigDecimal("3.3333")) < 0)
    }

    @Test
    fun `dividing by zero is reported, also as a decimal zero`() {
        listOf("0", "0.0", "0.00").forEach { zero ->
            val result = calculate(Sum(BigDecimal("5"), SumOperator.DIVIDED_BY, BigDecimal(zero)))
            assertEquals(ArithmeticOutcome.DivideByZero, result, zero)
        }
        assertEquals(
            ArithmeticOutcome.DivideByZero,
            calculate(Sum(BigDecimal("0"), SumOperator.DIVIDED_BY, BigDecimal("0"))),
        )
    }

    @Test
    fun `results have at most two decimal places with a comma`() {
        mapOf(
            "12" to "12",
            "12.00" to "12",
            "2.5" to "2,5",
            "0.10" to "0,1",
            "3.3333" to "3,33",
            "2.345" to "2,35",
            "0.004" to "0",
            "0" to "0",
            "100.00" to "100",
            "-2.5" to "-2,5",
        ).forEach { (value, text) -> assertEquals(text, formatDecimal(BigDecimal(value)), value) }
    }

    @Test
    fun `only a number that loses digits when shown is rounded`() {
        listOf("12", "12.50", "2.75", "0", "0.000").forEach {
            assertFalse(isRounded(BigDecimal(it)), it)
        }
        listOf("3.333", "0.125", "1.005", "0.001").forEach {
            assertTrue(isRounded(BigDecimal(it)), it)
        }
    }

    @Test
    fun `printing a sum or its result reveals no numbers`() {
        val sum = Sum(BigDecimal("987654"), SumOperator.PLUS, BigDecimal("4321"))
        val result = calculate(sum)
        listOf(sum.toString(), result.toString()).forEach { text ->
            assertFalse("987654" in text || "4321" in text || "991975" in text, text)
        }
    }
}
