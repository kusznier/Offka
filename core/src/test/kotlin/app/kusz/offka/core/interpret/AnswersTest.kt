package app.kusz.offka.core.interpret

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnswersTest {
    @Test
    fun `no, none and cancel refuse, whatever follows`() {
        listOf("Nie", "nie, dziękuję", "Proszę, nie", "Żaden", "Żadna z nich", "ANULUJ!", "Nie, nie dzwoń")
            .forEach { assertTrue(isRefusal(it), it) }
        listOf("Tak", "Karola", "Nina", "", "Do Karoli").forEach { assertFalse(isRefusal(it), it) }
    }

    @Test
    fun `only a clear yes consents`() {
        listOf("Tak", "tak, tak", "Tak, proszę", "Tak, zadzwoń.").forEach { assertTrue(isConsent(it), it) }
        listOf("", "Proszę", "Zadzwoń", "Tak, ale do Karoli", "Tak, nie", "Nie", "Karola", "Taki")
            .forEach { assertFalse(isConsent(it), it) }
    }

    @Test
    fun `calling back also takes its own verbs as a yes, with polite words`() {
        listOf(
            "Tak", "tak, proszę", "Oddzwoń", "oddzwoń, proszę", "Zadzwoń", "Zadzwoń, proszę cię",
            "Tak, oddzwoń", "tak, zadzwoń, dziękuję", "Odzwoń", "Ogdzwoń!", "Tak, od dzwoń",
        ).forEach { assertTrue(isCallbackConsent(it), it) }
        listOf(
            "", "Proszę", "Nie", "tak, nie", "Tak, ale do Karoli", "Karola", "Oddzwonię", "Nie odzwoń", "Odzwoń do Karoli",
            "zadzwoń do Karoli", "Taki", "Zadzwoń teraz do niej",
        ).forEach { assertFalse(isCallbackConsent(it), it) }
        // Calls themselves keep their own yes.
        assertFalse(isConsent("Oddzwoń"))
        assertFalse(isConsent("Zadzwoń"))
        assertTrue(isConsent("Tak, zadzwoń."))
    }

    @Test
    fun `an answer about apps has words of its own around it`() {
        listOf(
            "Tak", "Tak, otwórz", "Tak, włącz, proszę", "Tak, tę aplikację", "Tak, otwórz mi",
            "Tak, otwórz tę aplikację", "Tak, o tę apkę chodzi",
        ).forEach { assertTrue(isConsent(it, Topic.APP), it) }
        listOf("Tak, zadzwoń", "Otwórz", "Tę aplikację", "Tak, ale inną", "Tak, nie").forEach { assertFalse(isConsent(it, Topic.APP), it) }
        // Calls keep their own words.
        listOf("Tak", "Tak, dodaj", "tak, zapisz, proszę").forEach { assertTrue(isConsent(it, Topic.EVENT), it) }
        listOf("Dodaj", "Tak, ale jutro", "Tak, nie").forEach { assertFalse(isConsent(it, Topic.EVENT), it) }
        listOf("Tak, otwórz", "Tak, ten kontakt", "Tak, do niej").forEach { assertFalse(isConsent(it), it) }
        assertEquals("Mi Home", spokenChoice("Otwórz Mi Home", Topic.APP).nameWithMi)
        assertNull(spokenChoice("Otwórz mi aplikację Home", Topic.APP).nameWithMi)
        mapOf("Tę drugą, proszę" to 1, "Pierwszą aplikację" to 0, "Otwórz mi trzecią" to 2)
            .forEach { (phrase, position) -> assertEquals(position, spokenPosition(phrase, Topic.APP), phrase) }
        mapOf(
            "Otwórz Mapy offline" to "Mapy offline",
            "Chodzi o aplikację Mapy" to "Mapy",
            // Only words around other answers.
            "Numer" to "Numer",
            "aplikacje" to "aplikacje",
        ).forEach { (phrase, name) -> assertEquals(name, spokenChoice(phrase, Topic.APP).name, phrase) }
    }

    @Test
    fun `positions are understood in every form`() {
        mapOf(
            "pierwszy" to 0, "Do pierwszej" to 0, "ten pierwszy, proszę" to 0, "Pierwszą" to 0,
            "drugi" to 1, "Drugi numer" to 1, "do drugiego" to 1, "numer drugi" to 1,
            "trzecia" to 2, "Na trzeci" to 2,
        ).forEach { (phrase, position) -> assertEquals(position, spokenPosition(phrase), phrase) }
        listOf("", "czwarty", "pierwszy drugi", "Karola", "jeden").forEach { assertNull(spokenPosition(it), it) }
    }

    @Test
    fun `a choice is cut out of the words around it and knows whether it is inflected`() {
        mapOf(
            "Karola Nowak" to ("Karola Nowak" to false),
            "Do Karoli Nowak, proszę." to ("Karoli Nowak" to true),
            "Zadzwoń do Karoli" to ("Karoli" to true),
            "Połącz mnie z Karolą" to ("Karolą" to true),
            "Chodzi o Karolę" to ("Karolę" to true),
            "Numer komórka" to ("komórka" to false),
            "Na komórkę" to ("komórkę" to true),
            "do" to ("do" to false),
        ).forEach { (phrase, expected) ->
            val choice = spokenChoice(phrase)
            assertEquals(expected, choice.name to choice.inflected, phrase)
        }
    }
}
