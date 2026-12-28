package app.kusz.offka.core.resolve

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class MatchingTest {
    private fun find(spoken: String, vararg names: String) = resolve(spoken, names.toList()) { it }

    private fun answer(spoken: String, vararg names: String, inflected: Boolean = false) =
        resolveAnswer(spoken, inflected, names.toList()) { it }

    private fun certain(vararg names: String) = Resolution.Ambiguous(names.toList(), similar = false)
    private fun similar(vararg names: String) = Resolution.Ambiguous(names.toList(), similar = true)

    @Test
    fun `inflected Polish names find the right contact among all the others`() {
        // After "do", and after "z".
        val names = mapOf(
            "Marek" to ("Marka" to "Markiem"),
            "Paweł" to ("Pawła" to "Pawłem"),
            "Jacek" to ("Jacka" to "Jackiem"),
            "Maciek" to ("Maćka" to "Maćkiem"),
            "Krzysiek" to ("Krzyśka" to "Krzyśkiem"),
            "Aleksander" to ("Aleksandra" to "Aleksandrem"),
            "Adam" to ("Adama" to "Adamem"),
            "Michał" to ("Michała" to "Michałem"),
            "Andrzej" to ("Andrzeja" to "Andrzejem"),
            "Tadeusz" to ("Tadeusza" to "Tadeuszem"),
            "Henryk" to ("Henryka" to "Henrykiem"),
            "Jaś" to ("Jasia" to "Jasiem"),
            "Jerzy" to ("Jerzego" to "Jerzym"),
            "Antoni" to ("Antoniego" to "Antonim"),
            "Kuba" to ("Kuby" to "Kubą"),
            "Hugo" to ("Hugona" to "Hugonem"),
            "Kasia" to ("Kasi" to "Kasią"),
            "Ania" to ("Ani" to "Anią"),
            "Anna" to ("Anny" to "Anną"),
            "Maria" to ("Marii" to "Marią"),
            "Maja" to ("Mai" to "Mają"),
            "Alicja" to ("Alicji" to "Alicją"),
            "Monika" to ("Moniki" to "Moniką"),
            "Laska" to ("Laski" to "Laską"),
            "Ewa" to ("Ewy" to "Ewą"),
            "Zofia" to ("Zofii" to "Zofią"),
            "Kowalski" to ("Kowalskiego" to "Kowalskim"),
            "Kowalska" to ("Kowalskiej" to "Kowalską"),
            "Zielińska" to ("Zielińskiej" to "Zielińską"),
            "Wysocka" to ("Wysockiej" to "Wysocką"),
            "Zamoyska" to ("Zamoyskiej" to "Zamoyską"),
            "Małgośka" to ("Małgośki" to "Małgośką"),
            "Maryśka" to ("Maryśki" to "Maryśką"),
            "Nowak" to ("Nowaka" to "Nowakiem"),
            "Wróbel" to ("Wróbla" to "Wróblem"),
            "Kupiec" to ("Kupca" to "Kupcem"),
            "Kozioł" to ("Kozła" to "Kozłem"),
            "Stępień" to ("Stępnia" to "Stępniem"),
            "Biały" to ("Białego" to "Białym"),
            "Zaręba" to ("Zaręby" to "Zarębą"),
            "Matejko" to ("Matejki" to "Matejką"),
            "Gołąb" to ("Gołębia" to "Gołębiem"),
            "Mama" to ("mamy" to "mamą"),
            "Tata" to ("taty" to "tatą"),
            "Ojciec" to ("ojca" to "ojcem"),
            "Mąż" to ("męża" to "mężem"),
            "Teściowa" to ("teściowej" to "teściową"),
            "Dom" to ("domu" to "domem"),
        )
        val all = names.keys.toList()
        names.forEach { (name, forms) ->
            (listOf(name) + forms.toList()).flatMap { listOf(it, it.uppercase(), withoutDiacritics(it)) }.forEach {
                assertEquals(Resolution.Unique(name), resolve(it, all) { it }, it)
            }
        }
    }

    private fun withoutDiacritics(text: String) =
        text.map { "acelnoszzACELNOSZZ".getOrElse("ąćęłńóśźżĄĆĘŁŃÓŚŹŻ".indexOf(it)) { _ -> it } }.joinToString("")

    @Test
    fun `full names are matched word by word in any order`() {
        val contacts = arrayOf("Karola Nowak", "Karol Kowalski", "Anna Nowak-Kowalska", "Jan O'Neil", "Mama ❤️")
        mapOf(
            "Karoli Nowak" to "Karola Nowak",
            "Nowak Karoli" to "Karola Nowak",
            "Karola Kowalskiego" to "Karol Kowalski",
            "Karolem Kowalskim" to "Karol Kowalski",
            "Anny Kowalskiej" to "Anna Nowak-Kowalska",
            "Anną Nowak-Kowalską" to "Anna Nowak-Kowalska",
            "Jana O'Neila" to "Jan O'Neil",
            "mamy" to "Mama ❤️",
        ).forEach { (spoken, name) -> assertEquals(Resolution.Unique(name), find(spoken, *contacts), spoken) }
    }

    @Test
    fun `every contact that fits is an option, also in another grammatical form`() {
        assertEquals(certain("Karol", "Karola"), find("Karola", "Karol", "Karola"))
        assertEquals(Resolution.Unique("Karola"), find("Karoli", "Karol", "Karola"))
        assertEquals(certain("Mama", "Mama Tomka"), find("mamy", "Mama", "Mama Tomka", "Tomek"))
    }

    @Test
    fun `each spoken word needs a word of its own`() {
        assertEquals(Resolution.None, find("Jana Jana", "Jan Kot"))
        assertEquals(Resolution.Unique("Jan Jan"), find("Jana Jana", "Jan Kot", "Jan Jan"))
        assertEquals(Resolution.None, find("Karoli Lis", "Karola"))
    }

    @Test
    fun `a similar name is never certain`() {
        assertEquals(similar("Karola Nowak"), find("Karoliny", "Karola Nowak", "Tomek"))
        assertEquals(similar("Karola Nowak"), find("Karoli Nowag", "Karola Nowak", "Karola Lis"))
        assertEquals(similar("Karola Nowak", "Karola Lis"), find("Karoliny", "Karola Nowak", "Karola Lis"))
        assertEquals(Resolution.Unique("Karolina"), find("Karoliny", "Karola Nowak", "Karolina"))
    }

    @Test
    fun `near misses fit nobody`() {
        listOf("Karo", "Ani", "Jan", "Kowalczyka", "", "...").forEach {
            assertEquals(Resolution.None, find(it, "Karola Nowak", "Anna Lis", "Jaś", "Kowalski"), it)
        }
    }

    @Test
    fun `in an answer the whole name wins over a part, and the name as written over its forms`() {
        assertEquals(Resolution.Unique("Mama"), answer("Mama", "Mama Tomka", "Mama"))
        assertEquals(Resolution.Unique("Mama"), answer("mamy", "Mama Tomka", "Mama", inflected = true))
        assertEquals(Resolution.Unique("Mama Tomka"), answer("Mama Tomka", "Mama Tomka", "Mama"))
        assertEquals(Resolution.Unique("Karola"), answer("Karola", "Karol", "Karola"))
        // "Do Karola" more likely means Karol, but that is not certain.
        assertEquals(certain("Karol", "Karola"), answer("Karola", "Karol", "Karola", inflected = true))
        assertEquals(Resolution.Unique("Karola Lis"), answer("Lis", "Karola Nowak", "Karola Lis"))
    }

    @Test
    fun `without similar names only those that fit are found, with few comparisons`() {
        fun fitting(spoken: String, vararg names: String) = resolveFitting(spoken, names.toList()) { it }
        assertEquals(Resolution.Unique("Karola Nowak"), fitting("Karoli", "Karola Nowak", "Tomek"))
        assertEquals(certain("Karola Nowak", "Karola Lis"), fitting("Karoli", "Karola Nowak", "Karola Lis"))
        listOf("Karoliny", "", "...").forEach { assertEquals(Resolution.None, fitting(it, "Karola Nowak"), it) }

        // The same first letters, so that no name is passed over early.
        val contacts = List(1_100) { "Karol${'a' + it % 26} Lasek${'a' + it % 23} Zagórze$it" }
        mapOf("Kasi" to 3 * 1_100, "lasu za górami" to 9 * 1_100, "a b c d" to 0).forEach { (spoken, most) ->
            var count = 0
            assertEquals(Resolution.None, resolveFitting(spoken, contacts, { count++ }) { it })
            assertTrue(count <= most, "$spoken: $count")
        }
    }

    @Test
    fun `a search among many contacts is quick`() {
        val contacts = List(1_100) { "Imię${'a' + it % 26} Nazwisko${'a' + it % 23} Firma$it" } + "Karola Nowak"
        val time = measureTime { assertIs<Resolution.Ambiguous<*>>(find("Karoliny Nowag", *contacts.toTypedArray())) }
        assert(time < 1.seconds) { time.toString() }
    }
}
