package app.kusz.offka.core.names

import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.RememberedName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NamesTest {
    private val first = ContactReference(1, "first")
    private val second = ContactReference(2, "second")
    private fun name(preposition: String?, name: String, contact: ContactReference = first) =
        RememberedName(preposition, name, contact)

    @Test
    fun `a name is recalled in every form, if it is all that was said`() {
        listOf(
            name("do", "Karo") to listOf("do" to "Karo", "do" to "karo", "z" to "Karo"),
            name(null, "Karo") to listOf("do" to "Karo", "z" to "Karo"),
            name("do", "Karoli") to listOf("do" to "karoli", "z" to "Karolą"),
            name("z", "Karolą") to listOf("do" to "Karoli", "z" to "Karola"),
            name(null, "Karola") to listOf("do" to "Karoli", "z" to "Karolą"),
            name("do", "Tomka") to listOf("do" to "Tomka", "z" to "Tomkiem"),
            name("z", "Tomkiem") to listOf("do" to "Tomka"),
            name(null, "Szef") to listOf("do" to "szefa", "z" to "szefem"),
            name("do", "mamy") to listOf("z" to "mamą", "do" to "MAMY"),
            name("do", "Jana Kowalskiego") to listOf("z" to "Janem Kowalskim", "do" to "Kowalskiego Jana"),
        ).forEach { (stored, spoken) ->
            spoken.forEach { (preposition, words) ->
                assertNotNull(listOf(stored).recall(preposition, words), "$preposition $words")
            }
        }
    }

    @Test
    fun `another person's name is not recalled, although the words look alike`() {
        listOf(
            // Karol, and then Karola.
            name("do", "Karola") to listOf("do" to "Karoli", "z" to "Karolą"),
            name(null, "Karola") to listOf("do" to "Karola", "z" to "Karolem"),
            name("do", "Karoli") to listOf("do" to "Karola", "do" to "Karoliny"),
            name("do", "mamy") to listOf("do" to "mamy Tomka", "do" to "taty"),
            name("do", "mamy Tomka") to listOf("do" to "mamy"),
        ).forEach { (stored, spoken) ->
            spoken.forEach { (preposition, words) ->
                assertNull(listOf(stored).recall(preposition, words), "$preposition $words")
            }
        }
    }

    @Test
    fun `a name that fits different contacts is not recalled`() {
        val franek = name(null, "Franek")
        assertNull(listOf(franek, name(null, "Frank", second)).recall("do", "Franka"))
        assertEquals(franek, listOf(franek, name(null, "Frank")).recall("do", "Franka"))
    }

    @Test
    fun `the latest choice replaces an earlier one of the same name only`() {
        val mum = name("do", "mamy")
        val names = listOf(mum, name("do", "Karoli")).remember(name("z", "Karolą", second))
        assertEquals(listOf(mum, name("z", "Karolą", second)), names)
        assertEquals(listOf(mum, name(null, "Karola")), names.remember(name(null, "Karola")))
    }

    @Test
    fun `printing reveals nothing`() {
        assertFalse("Karo" in name("do", "Karo").toString())
        assertFalse("first" in name("do", "Karo").toString())
    }
}
