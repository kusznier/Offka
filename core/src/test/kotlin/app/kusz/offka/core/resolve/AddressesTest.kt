package app.kusz.offka.core.resolve

import app.kusz.offka.core.interpret.SpokenAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AddressesTest {
    private val contacts = listOf("Karola Nowak", "Karol Kowalski", "Mama")

    private fun split(words: String, names: List<String> = contacts) = splitAddress(words, names) { it }

    @Test
    fun `the most words that fit a contact are the name, and the rest is the text`() {
        assertEquals(SpokenAddress.Split("Karoli Nowak", "Będę później"), split("Karoli Nowak będę później"))
        assertEquals(SpokenAddress.Split("Mamie", "Kup chleb, proszę."), split("Mamie kup chleb, proszę."))
        assertEquals(SpokenAddress.Split("Karoli", "Będę za 5 minut"), split("Karoli będę za 5 minut"))
    }

    @Test
    fun `without words after the name there is no text`() {
        assertEquals(SpokenAddress.Split("Karoli", null), split("Karoli"))
        assertEquals(SpokenAddress.Split("Karoli Nowak", null), split("Karoli Nowak"))
    }

    @Test
    fun `a name that is merely similar is taken only if none fits`() {
        assertEquals(SpokenAddress.Split("Karolini", "Będę później"), split("Karolini będę później", listOf("Karolina")))
        assertEquals(
            SpokenAddress.Split("Karolinie", "Nowak przyjdzie"),
            split("Karolinie Nowak przyjdzie", listOf("Karolina", "Karolini Nowakowska")),
        )
    }

    @Test
    fun `if no contact fits, all of it is the name`() {
        assertEquals(SpokenAddress.Split("Zenkowi będę później", null), split("Zenkowi będę później"))
        assertEquals(SpokenAddress.Split("Karoli tekst", null), split("Karoli tekst", emptyList()))
    }

    @Test
    fun `what a colon split stays as it is`() {
        val address = SpokenAddress.Split("Karoli", "Nowak przyjdzie")
        assertSame(address, address.split(contacts) { it })
        assertEquals(
            SpokenAddress.Split("Karoli Nowak", "Przyjdzie"),
            SpokenAddress.Unsplit("Karoli Nowak przyjdzie").split(contacts) { it },
        )
    }
}
