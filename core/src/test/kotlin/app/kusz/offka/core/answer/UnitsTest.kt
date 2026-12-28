package app.kusz.offka.core.answer

import app.kusz.offka.core.interpret.wordsOf
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnitsTest {
    private fun value(conversion: Conversion): BigDecimal =
        assertIs<ConversionOutcome.Value>(convert(conversion), "$conversion").value

    private fun assertNumber(expected: String, amount: String, from: MeasureUnit, to: MeasureUnit) {
        val result = value(Conversion(BigDecimal(amount), from, to))
        assertEquals(0, result.compareTo(BigDecimal(expected)), "$amount $from -> $to")
    }

    @Test
    fun `each kind converts within itself`() {
        assertNumber("8.04672", "5", MeasureUnit.MILE, MeasureUnit.KILOMETER)
        assertNumber("1", "100", MeasureUnit.CENTIMETER, MeasureUnit.METER)
        assertNumber("12", "1", MeasureUnit.FOOT, MeasureUnit.INCH)
        assertNumber("2.54", "1", MeasureUnit.INCH, MeasureUnit.CENTIMETER)
        assertNumber("500", "5", MeasureUnit.METER, MeasureUnit.CENTIMETER)
        assertNumber("1", "10", MeasureUnit.MILLIMETER, MeasureUnit.CENTIMETER)
        assertNumber("0.9144", "1", MeasureUnit.YARD, MeasureUnit.METER)
        assertNumber("1", "1000", MeasureUnit.MILLIGRAM, MeasureUnit.GRAM)
        assertNumber("10", "1", MeasureUnit.DEKAGRAM, MeasureUnit.GRAM)
        assertNumber("1000", "1", MeasureUnit.TONNE, MeasureUnit.KILOGRAM)
        assertNumber("4.5359237", "10", MeasureUnit.POUND, MeasureUnit.KILOGRAM)
        assertNumber("28.349523125", "1", MeasureUnit.OUNCE, MeasureUnit.GRAM)
        assertNumber("1000", "1", MeasureUnit.KILOGRAM, MeasureUnit.GRAM)
        assertNumber("2000", "2", MeasureUnit.LITER, MeasureUnit.MILLILITER)
        assertNumber("1", "100", MeasureUnit.CENTILITER, MeasureUnit.LITER)
        assertNumber("1", "10", MeasureUnit.DECILITER, MeasureUnit.LITER)
        assertNumber("3.785411784", "1", MeasureUnit.GALLON, MeasureUnit.LITER)
        assertNumber("0.946352946", "1", MeasureUnit.QUART, MeasureUnit.LITER)
        assertNumber("0.473176473", "1", MeasureUnit.PINT, MeasureUnit.LITER)
        assertNumber("0.5", "500", MeasureUnit.MILLILITER, MeasureUnit.LITER)
    }

    @Test
    fun `temperatures convert between their scales`() {
        assertNumber("68", "20", MeasureUnit.CELSIUS, MeasureUnit.FAHRENHEIT)
        assertNumber("212", "100", MeasureUnit.CELSIUS, MeasureUnit.FAHRENHEIT)
        assertNumber("32", "0", MeasureUnit.CELSIUS, MeasureUnit.FAHRENHEIT)
        assertNumber("20", "68", MeasureUnit.FAHRENHEIT, MeasureUnit.CELSIUS)
        assertNumber("273.15", "0", MeasureUnit.CELSIUS, MeasureUnit.KELVIN)
        assertNumber("0", "273.15", MeasureUnit.KELVIN, MeasureUnit.CELSIUS)
        assertNumber("273.15", "32", MeasureUnit.FAHRENHEIT, MeasureUnit.KELVIN)
        assertNumber("32", "273.15", MeasureUnit.KELVIN, MeasureUnit.FAHRENHEIT)
        assertNumber("20", "20", MeasureUnit.CELSIUS, MeasureUnit.CELSIUS)
    }

    @Test
    fun `repeating temperatures have more digits than they are shown with`() {
        val zeroF = value(Conversion(BigDecimal("0"), MeasureUnit.FAHRENHEIT, MeasureUnit.CELSIUS))
        assertEquals("-17,78", formatDecimal(zeroF))
        assertTrue(isRounded(zeroF))
    }

    @Test
    fun `different kinds are never converted`() {
        listOf(
            Conversion(BigDecimal("5"), MeasureUnit.KILOGRAM, MeasureUnit.METER),
            Conversion(BigDecimal("5"), MeasureUnit.LITER, MeasureUnit.KILOGRAM),
            Conversion(BigDecimal("20"), MeasureUnit.CELSIUS, MeasureUnit.METER),
            Conversion(BigDecimal("5"), MeasureUnit.METER, MeasureUnit.CELSIUS),
        ).forEach { assertEquals(ConversionOutcome.Incompatible, convert(it), "$it") }
    }

    @Test
    fun `units are recognized in their phrases`() {
        fun at(text: String, index: Int = 0) = assertNotNull(unitAt(wordsOf(text), index), text)
        assertEquals(MeasureUnit.MILE, at("5 mil w kilometrach", 1).value)
        assertEquals(MeasureUnit.KILOGRAM, at("kilogramów to 10 funtów").value)
        assertEquals(MeasureUnit.MILLIMETER, at("10 milimetrów", 1).value)
        assertEquals(MeasureUnit.YARD, at("5 jardów", 1).value)
        assertEquals(MeasureUnit.TONNE, at("1 tona", 1).value)
        assertEquals(MeasureUnit.OUNCE, at("2 uncje", 1).value)
        assertEquals(MeasureUnit.MILLIGRAM, at("500 miligramów", 1).value)
        assertEquals(MeasureUnit.DEKAGRAM, at("2 dekagramy", 1).value)
        assertEquals(MeasureUnit.CENTILITER, at("20 centylitrów", 1).value)
        assertEquals(MeasureUnit.DECILITER, at("2 decylitry", 1).value)
        assertEquals(MeasureUnit.QUART, at("2 kwarty", 1).value)
        assertEquals(MeasureUnit.PINT, at("2 pinty", 1).value)
        assertEquals(MeasureUnit.CELSIUS to 2, at("stopni celsjusza").let { it.value to it.length })
        assertEquals(MeasureUnit.FAHRENHEIT to 2, at("stopniach fahrenheita").let { it.value to it.length })
        assertEquals(MeasureUnit.CELSIUS, at("c").value)
        assertNull(unitAt(wordsOf("stopni"), 0))
        assertNull(unitAt(wordsOf("cebuli"), 0))
        assertTrue(isUnitWord("mil"))
        assertTrue(isUnitWord("celsjusza"))
        assertTrue(isUnitWord("stopni"))
        assertFalse(isUnitWord("cebula"))
    }

    @Test
    fun `printing a conversion or its result reveals no numbers`() {
        val conversion = Conversion(BigDecimal("987654"), MeasureUnit.METER, MeasureUnit.KILOMETER)
        val result = convert(conversion)
        listOf(conversion.toString(), result.toString()).forEach { text ->
            assertFalse("987654" in text || "987,654" in text, text)
        }
    }
}
