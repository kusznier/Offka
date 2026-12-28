package app.kusz.offka.core.interpret

import app.kusz.offka.core.time.SpokenDuration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CalendarRulesTest {
    private fun event(phrase: String) = assertIs<Command.AddEvent>(interpret(phrase), phrase)

    @Test
    fun `the name is what is left, as spoken, in any order`() {
        mapOf(
            "Dodaj spotkanie jutro o dziesiątej z Karolą" to "Spotkanie z Karolą",
            "Dodaj dentystę jutro" to "Dentystę",
            "Dodaj mi do kalendarza urodziny na dziś na dwunastą" to "Urodziny",
            "Hej, proszę, zapisz mi jutro o 10:30 fryzjera, dziękuję." to "Fryzjera",
            "WPISZ W KALENDARZU KINO" to "KINO",
            "wstaw wydarzenie: zebranie w szkole, 3 stycznia od siedemnastej do osiemnastej" to "Zebranie w szkole",
            "Dodaj nowe wydarzenie koncert w piątek" to "Koncert",
            "Dodaj ważne wydarzenie w szkole jutro" to "Ważne wydarzenie w szkole",
            "Dodaj jutro kolację, wino i kwiaty wieczorem o ósmej" to "Kolację, wino i kwiaty",
            "Dodaj żużel jutro" to "Żużel",
            "Dodaj dentystę jutro o dziesiątej i przypomnij dwie godziny wcześniej" to "Dentystę",
            "Dodaj rezerwację na 3 osoby jutro o ósmej" to "Rezerwację na 3 osoby",
            "Dodaj wydarzenie na jutro" to null,
            "Dodaj wydarzenie" to null,
            "Dodaj do kalendarza, proszę" to null,
            "Zapisz jutro o ósmej" to null,
        ).forEach { (phrase, name) -> assertEquals(name, event(phrase).name, phrase) }
    }

    @Test
    fun `without a word for the calendar, a day or an hour it is another command`() {
        listOf(
            "Dodaj", "Dodaj mleko", "Zapisz to", "Dodaj mleko do listy", "Nie dodawaj dentysty jutro",
            "Dentysta jutro o dziesiątej", "Usuń wydarzenie jutro",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `the wish for an alert`() {
        fun before(minutes: Int = 0, days: Int = 0) = AlertWish.Before(SpokenDuration(days, minutes))
        mapOf(
            "" to AlertWish.Usual,
            ", przypomnij pół godziny wcześniej" to before(30),
            " i przypomnij mi dzień wcześniej" to before(days = 1),
            " z przypomnieniem na godzinę przed" to before(60),
            " bez przypomnienia" to AlertWish.Unwanted,
            " i przypomnij mi, proszę" to AlertWish.Wanted,
            " z przypomnieniem" to AlertWish.Wanted,
        ).forEach { (wish, expected) ->
            val command = event("Dodaj dentystę jutro o dziesiątej$wish")
            assertEquals(expected, command.alert, wish)
            assertEquals("Dentystę", command.name, wish)
            assertEquals(1, command.time.hours.size, wish)
        }
        // Its time must not become that of the event.
        listOf("przypomnij o dziewiątej", "przypomnij dzień wcześniej o dwudziestej", "przypomnij rano")
            .forEach { assertEquals(NotUnderstood, interpret("Dodaj dentystę jutro i $it"), it) }
    }

    @Test
    fun `whatever else is said about an alert is not understood as a whole`() {
        listOf(
            "z przypomnieniem o dziewiątej", "i przypomnij dzień wcześniej wieczorem",
            "i przypomnij godzinę przed wizytą", "z przypomnieniem wieczorem", "przypomnienie godzinę wcześniej",
            "i przypomnij godzinę wcześniej o dwudziestej", "i przypomnij dzień wcześniej dzisiaj o dwudziestej",
            "z przypomnieniem pojutrze", "i powiadom mnie godzinę wcześniej", "i przypomnij mi jutro",
        ).forEach { assertEquals(NotUnderstood, interpret("Dodaj dentystę jutro o dziesiątej $it"), it) }
        val command = event("Dodaj dentystę i przypomnij godzinę wcześniej jutro o dziesiątej")
        assertEquals("Dentystę", command.name)
        assertEquals(1, command.time.hours.size)
        assertEquals(1, event("Dodaj dentystę jutro bez przypomnienia o dziesiątej").time.hours.size)
    }

    @Test
    fun `another target than the calendar is no event, also with a day`() {
        listOf(
            "Dodaj mleko do listy na jutro", "Dodaj mleko do listy zakupów jutro", "Zapisz to w notatkach jutro",
            "Dodaj Kult do mojej playlisty na piątek", "Dodaj chleb do koszyka jutro o ósmej",
            "Wpisz mleko na listę jutro", "Zapisz do notatek dentysta jutro",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
        assertEquals("Dopisać mleko do listy", event("Dodaj do kalendarza dopisać mleko do listy jutro").name)
        assertEquals("Oddać książki do biblioteki", event("Dodaj oddać książki do biblioteki jutro").name)
    }

    @Test
    fun `words about time leave the name alone`() {
        mapOf(
            "Dodaj szkolenie o pierwszej pomocy jutro o ósmej" to "Szkolenie o pierwszej pomocy",
            "Dodaj zebranie jutro w godzinach od 10 do 12" to "Zebranie",
            "Dodaj zebranie jutro 10:00-12:00" to "Zebranie",
            "Dodaj telefon do 3 klientów jutro o 10" to "Telefon do 3 klientów",
            "Dodaj telefon do mamy za dwie godziny" to "Telefon do mamy",
            "Dodaj urlop jutro na cały dzień" to "Urlop",
            "Dodaj jutro o dziesiątej spotkanie z Karolą" to "Spotkanie z Karolą",
        ).forEach { (phrase, name) -> assertEquals(name, event(phrase).name, phrase) }
    }

    @Test
    fun `only the anniversary itself comes every year`() {
        listOf("Urodziny Karoli", "Imieniny", "Rocznicę ślubu", "Trzydzieste urodziny", "Rocznica", "Osiemnaste urodziny Karoli")
            .forEach { assertTrue(isAnniversary(it), it) }
        listOf(
            "Prezent na urodziny", "Dentystę", "Kwiaty na rocznicę", "", "Prezent na osiemnaste urodziny",
            "Tort na Karoli urodziny",
        ).forEach { assertFalse(isAnniversary(it), it) }
    }

    @Test
    fun `the plan of a day is asked for without anything else`() {
        listOf(
            "Co mam dziś w kalendarzu?", "Co mam jutro?", "Jaki mam plan na piątek?", "co mam w kalendarzu",
            "Jaki mam plan na jutro, proszę?", "Co mam w kalendarzu 3 stycznia",
            "Co mam w planie jutro?", "Co mam zaplanowane na jutro?", "Jakie mam plany na piątek?",
            "Jaki jest plan na jutro?",
        ).forEach { assertIs<Command.ReadPlan>(interpret(it), it) }
        listOf(
            "Co mam", "Co mam kupić jutro?", "Kiedy mam dentystę?", "Co mam jutro o dziesiątej?", "Mam plan",
            "Co mam zrobić?", "Co mam co piątek?", "Co mam za dwie godziny?",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `verbs of other commands win, whatever day follows`() {
        assertIs<Command.PlayMusic>(interpret("Zagraj Jutro o ósmej"))
        assertIs<Command.Call>(interpret("Zadzwoń do Karoli jutro"))
        assertIs<Command.OpenApp>(interpret("Otwórz Kalendarz"))
        assertIs<Command.Navigate>(interpret("Prowadź na 3 Maja"))
    }

    @Test
    fun `printing reveals nothing`() {
        assertEquals("AddEvent", interpret("Dodaj dentystę jutro").toString())
        assertEquals("ReadPlan", interpret("Co mam jutro?").toString())
    }
}
