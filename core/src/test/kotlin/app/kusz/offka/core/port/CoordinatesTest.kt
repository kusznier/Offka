package app.kusz.offka.core.port

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CoordinatesTest {
    private val krakow = Coordinates.of(50.0614, 19.9366)

    @Test
    fun `pasted and shared forms are read`() {
        listOf(
            "50.0614, 19.9366",
            "50.0614,19.9366",
            "50.0614 19.9366",
            "50.0614; 19.9366",
            "50,0614 19,9366",
            "50,0614, 19,9366",
            "\u00A050.0614,\u00A019.9366\n",
            "geo:50.0614,19.9366",
            "GEO:50.0614,19.9366,120;u=35",
            "geo:50.0614,19.9366?z=17",
            "geo:50.0614,19.9366?q=50.0614,19.9366(Dom)",
            "geo:0,0?q=50.0614,19.9366(Dom)",
            "geo:50.0614,19.9366?q=50.0614%2C19.9366%28Dom%29",
            "Dom\ngeo:50.0614,19.9366?q=50.0614,19.9366(Dom przy lesie)",
            "geo:1.0,1.0 to nazwa\ngeo:50.0614,19.9366",
        ).forEach { assertEquals(krakow, Coordinates.parse(it), it) }
        assertEquals(Coordinates.of(-33.5, -70.25), Coordinates.parse("-33.5, -70.25"))
    }

    @Test
    fun `other texts and points out of range are refused`() {
        listOf(
            "", "Dom", "ul. Długa 5", "50.0614", "50,061", "50, 61", "50.0614 i 19.9366", "50.0614, 19.9366, 3.5",
            "90.1, 19.9", "50.1, 180.1", "geo:91,0", "geo:", "geo:50.0614", "geo:0,0?q=Krak%C3%B3w",
            "geo:50.0614,19.9366?q=restauracja", "٥٠.٠٦, ١٩.٩٣", "https://maps.google.com/?q=50.0614,19.9366",
        ).forEach { assertNull(Coordinates.parse(it), it) }
        assertNull(Coordinates.of(Double.NaN, 0.0))
    }

    @Test
    fun `both numbers always have a decimal point, in any language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("pl-PL"))
            val point = checkNotNull(Coordinates.of(52.0, 0.00001))
            assertEquals("52.000000", point.latitudeText)
            assertEquals("0.000010", point.longitudeText)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `printing does not reveal the place`() {
        val point = checkNotNull(krakow)
        assertEquals("Coordinates", point.toString())
        assertEquals("Saved(home=Coordinates)", HomeResult.Saved(point).toString())
        assertEquals("Search", NavigationTarget.Search("Krakowa").toString())
    }
}
