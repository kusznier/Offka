package app.kusz.offka.core.answer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ReadAloudTest {
    private fun check(vararg texts: Pair<String, String>) =
        texts.forEach { (text, spoken) -> assertEquals(spoken, readAloud(text), text) }

    @Test
    fun `times are said as hours, in the form the preposition needs`() = check(
        "Jest 19:13." to "Jest dziewiętnasta trzynaście.",
        "Jest 12:00." to "Jest dwunasta.",
        "Jest 2:05." to "Jest druga zero pięć.",
        "Jest 3:21." to "Jest trzecia dwadzieścia jeden.",
        "Jest 22:40." to "Jest dwudziesta druga czterdzieści.",
        "Jest 0:00." to "Jest północ.",
        "Jest 0:07." to "Jest zero zero siedem.",
        "Jutro: o 10:00 Kino, do 2:00 Impreza." to "Jutro: o dziesiątej Kino, do drugiej Impreza.",
        "od 23:30 do 0:00" to "od dwudziestej trzeciej trzydzieści do północy",
        "Budzik na 7:00" to "Budzik na siódmą",
        "Ustawiam budzik na jutro, 6:30." to "Ustawiam budzik na jutro, szósta trzydzieści.",
        "O 8:00" to "O ósmej",
    )

    @Test
    fun `dates are said with every part in its form`() = check(
        "Poniedziałek, 28 grudnia 2026." to
            "Poniedziałek, dwudziesty ósmy grudnia dwa tysiące dwudziestego szóstego.",
        "Dodane: Kino, środa 3 lutego, od 18:00 do 19:00." to
            "Dodane: Kino, środa trzeci lutego, od osiemnastej do dziewiętnastej.",
        "W piątek 1 stycznia nie masz nic w kalendarzu." to "W piątek pierwszego stycznia nie masz nic w kalendarzu.",
        "Nieodebrane od: Karola, we wtorek 22 grudnia o 14:20." to
            "Nieodebrane od: Karola, we wtorek dwudziestego drugiego grudnia o czternastej dwadzieścia.",
        "Przypomnę jutro, 2 maja, o 8:00: O lekach." to "Przypomnę jutro, drugiego maja, o ósmej: O lekach.",
        "3 marca 2030" to "trzeciego marca dwa tysiące trzydziestego",
        "1 maja 2000" to "pierwszego maja dwutysięcznego",
    )

    @Test
    fun `abbreviations are said as words, with the ending of their form`() = check(
        "SMS do: Karola Nowak. Treść: Będę o 17:30. Wysłać?" to
            "esemes do: Karola Nowak. Treść: Będę o siedemnastej trzydzieści. Wysłać?",
        "Nie udało się wysłać SMS-a." to "Nie udało się wysłać esemesa.",
        "Nie wiem, czy SMS wyszedł." to "Nie wiem, czy esemes wyszedł.",
        "bo OFFKA nie ma uprawnienia do SMS-ów." to "bo OFFKA nie ma uprawnienia do esemesów.",
        "Wybierz w ustawieniach telefonu kartę SIM do SMS-ów." to
            "Wybierz w ustawieniach telefonu kartę sim do esemesów.",
        "Zainstaluj ją w aplikacji Marmalade STT." to "Zainstaluj ją w aplikacji Marmalejd es te te.",
    )

    @Test
    fun `a word that only holds an abbreviation stays`() = listOf(
        "SMSY", "Sms", "ESMS", "SMS2", "SIMON", "Simka",
    ).forEach { assertEquals(it, readAloud(it)) }

    @Test
    fun `everything else stays as it is`() = listOf(
        "Około 3,33.", "78 procent.", "numer 600 100 200", "Nieodebrane 3 razy", "minutnik na 10 minut", "24:10", "7:5",
        "1:2:30", "40 maja", "2 majaki", "Zagrać: 1999?", "Muzyka na 40 procent.", "",
    ).forEach { assertEquals(it, readAloud(it)) }

    @Test
    fun `no digit is left of any time or date`() {
        for (hour in 0..23) for (minute in 0..59) {
            val time = "$hour:${minute.toString().padStart(2, '0')}"
            listOf("Jest $time.", "o $time", "na $time").forEach { text ->
                assertFalse(readAloud(text).any(Char::isDigit), text)
            }
        }
        for (day in 1..31) for (month in MONTH_NAMES) for (year in listOf("", " 2026", " 2099")) {
            assertFalse(readAloud("$day $month$year").any(Char::isDigit), "$day $month$year")
        }
    }
}
