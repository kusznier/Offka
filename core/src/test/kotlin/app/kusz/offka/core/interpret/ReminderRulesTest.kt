package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.EventRepetition
import app.kusz.offka.core.time.PartOfDay
import app.kusz.offka.core.time.SpokenClock
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.SpokenHours
import app.kusz.offka.core.time.SpokenReminderTime
import java.time.DayOfWeek
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ReminderRulesTest {
    private fun reminder(phrase: String) = assertIs<Command.Remind>(interpret(phrase), phrase)

    private fun at(hour: Int, part: PartOfDay? = null, minute: Int = 0) = listOf(SpokenHours(SpokenClock(hour, minute, part)))
    private val tomorrow = listOf(SpokenDay.FromToday(1))

    @Test
    fun `what and when come in any order, and what is kept as spoken`() {
        val milk = "Kupić mleko" to SpokenReminderTime(hours = at(17))
        val pills = "O lekach" to SpokenReminderTime(days = tomorrow, hours = at(8))
        mapOf(
            "Przypomnij mi o siedemnastej, żeby kupić mleko" to milk,
            "Przypomnij mi, żeby kupić mleko o siedemnastej" to milk,
            "Hej, proszę, przypomnij nam aby kupić mleko o siedemnastej, dziękuję" to milk,
            "przypomnij by kupić mleko o siedemnastej" to milk,
            "Przypomnij mi o siedemnastej kupić mleko" to milk,
            "Przypomnij mi o tym, żeby kupić mleko o siedemnastej" to milk,
            "Ustaw przypomnienie o siedemnastej: kupić mleko" to milk,
            "Ustaw mi, proszę, przypomnienie kupić mleko o siedemnastej" to milk,
            "Ustaw przypomnienie mi o siedemnastej, żeby kupić mleko" to milk,
            "Przypomnij mi jutro o ósmej o lekach" to pills,
            "Przypomnij mi o lekach jutro o ósmej" to pills,
            "Przypominaj mi o lekach o ósmej jutro" to pills,
            "Przypomnij mi, że mam dentystę jutro o ósmej" to ("Mam dentystę" to pills.second),
            "Przypomnij mi jutro o ósmej, żebym kupił mleko" to ("Żebym kupił mleko" to pills.second),
            "Przypomnij mi powiedzieć Karoli, żeby kupiła mleko, jutro o ósmej" to
                ("Powiedzieć Karoli, żeby kupiła mleko" to pills.second),
            "Przypomnij mi jutro o ósmej o spotkaniu ze Zbyszkiem" to ("O spotkaniu ze Zbyszkiem" to pills.second),
            "Przypomnij mi za pół godziny o praniu" to
                ("O praniu" to SpokenReminderTime(fromNow = listOf(Duration.ofMinutes(30)))),
            "Przypomnij mi o praniu za dwie godziny" to
                ("O praniu" to SpokenReminderTime(fromNow = listOf(Duration.ofHours(2)))),
            "Przypomnij mi za dziesięć minut o praniu" to
                ("O praniu" to SpokenReminderTime(fromNow = listOf(Duration.ofMinutes(10)))),
            "Przypomnij mi o lekach jutro wieczorem" to
                ("O lekach" to SpokenReminderTime(days = tomorrow, part = PartOfDay.EVENING)),
            "Przypomnij mi" to (null to SpokenReminderTime()),
            "Ustaw przypomnienie" to (null to SpokenReminderTime()),
            "Przypomnij mi o tym jutro o ósmej" to (null to pills.second),
        ).forEach { (phrase, expected) ->
            val command = reminder(phrase)
            assertEquals(expected.first, command.content, phrase)
            assertEquals(expected.second, command.time, phrase)
        }
    }

    @Test
    fun `times that belong to what to remind of stay in it`() {
        mapOf(
            "Przypomnij mi jutro o ósmej, żeby zadzwonić o dziesiątej do mechanika" to "Zadzwonić o dziesiątej do mechanika",
            "Przypomnij mi jutro o ósmej, żeby kupić bilety na piątek" to "Kupić bilety na piątek",
            "Przypomnij mi jutro o ósmej o oddaniu książki do piątku" to "O oddaniu książki do piątku",
            "Przypomnij mi jutro o ósmej o szkoleniu o pierwszej pomocy" to "O szkoleniu o pierwszej pomocy",
            "Przypomnij mi jutro o ósmej o rezerwacji na 3 osoby" to "O rezerwacji na 3 osoby",
            "Przypomnij mi jutro, żeby zadzwonić do mechanika o ósmej" to "Zadzwonić do mechanika",
            "Przypomnij mi o ósmej, żeby zadzwonić do mechanika jutro" to "Zadzwonić do mechanika",
            "Przypomnij mi jutro o ósmej zadzwonić jeszcze raz w sprawie kota" to "Zadzwonić jeszcze raz w sprawie kota",
        ).forEach { (phrase, content) ->
            val command = reminder(phrase)
            assertEquals(content, command.content, phrase)
            assertEquals(SpokenReminderTime(days = tomorrow, hours = at(8)), command.time, phrase)
        }
        // Whose day it is, only the user can tell.
        val dentist = reminder("Przypomnij mi o ósmej, żeby pójść do dentysty w piątek")
        assertEquals("Pójść do dentysty w piątek", dentist.content)
        assertEquals(listOf<SpokenDay>(SpokenDay.Vague), dentist.time.days)
        assertEquals("Kupić bilety na jutro", reminder("Przypomnij mi o ósmej, żeby kupić bilety na jutro").content)
        // When the user has to be there is not when to remind.
        val fact = reminder("Przypomnij mi jutro, że mam dentystę o dziesiątej")
        assertEquals("Mam dentystę o dziesiątej", fact.content)
        assertEquals(SpokenReminderTime(days = tomorrow), fact.time)
        // Without an hour nothing but an hour is asked for, so no number is taken for one.
        assertEquals("O telefonie do 3 klientów", reminder("Przypomnij mi jutro o telefonie do 3 klientów").content)
    }

    @Test
    fun `simple repetitions`() {
        fun time(repetition: EventRepetition, vararg days: SpokenDay, monthDays: List<Int> = emptyList()) =
            SpokenReminderTime(days.toList(), monthDays, at(8), repetition = repetition)

        val monday = SpokenDay.Weekday(DayOfWeek.MONDAY)
        val onMonday = time(EventRepetition.WEEKLY, monday)
        val onTenth = time(EventRepetition.MONTHLY, monthDays = listOf(10))
        mapOf(
            "codziennie o ósmej" to time(EventRepetition.DAILY),
            "każdego dnia o ósmej" to time(EventRepetition.DAILY),
            "raz dziennie o ósmej" to time(EventRepetition.DAILY),
            "co tydzień o ósmej" to time(EventRepetition.WEEKLY),
            "w każdy poniedziałek o ósmej" to onMonday,
            "co poniedziałek o ósmej" to onMonday,
            "w poniedziałki o ósmej" to onMonday,
            "co tydzień w poniedziałek o ósmej" to onMonday,
            "raz w tygodniu o ósmej w poniedziałek" to onMonday,
            "co miesiąc o ósmej" to time(EventRepetition.MONTHLY),
            "co miesiąc dziesiątego o ósmej" to onTenth,
            "dziesiątego dnia każdego miesiąca o ósmej" to onTenth,
            "co miesiąc 10 dnia miesiąca o ósmej" to onTenth,
            "co miesiąc 10 o ósmej" to onTenth,
            "o ósmej 10-tego co miesiąc" to onTenth,
            "co miesiąc trzydziestego pierwszego o ósmej" to time(EventRepetition.MONTHLY, monthDays = listOf(31)),
            "co miesiąc 10 stycznia o ósmej" to time(EventRepetition.MONTHLY, SpokenDay.Date(10, 1)),
            "co roku 3 stycznia o ósmej" to time(EventRepetition.YEARLY, SpokenDay.Date(3, 1)),
            "co roku o ósmej" to time(EventRepetition.YEARLY),
        ).forEach { (spoken, expected) ->
            listOf("Przypominaj mi $spoken o czynszu", "Przypominaj mi $spoken, żeby zapłacić czynsz").forEach {
                val command = reminder(it)
                assertEquals(expected, command.time, it)
                assertTrue(command.content in setOf("O czynszu", "Zapłacić czynsz"), "${command.content} of $it")
            }
        }
        assertEquals(EventRepetition.DAILY, reminder("Przypominaj mi o ósmej, żeby wziąć leki, codziennie").time.repetition)
        val tickets = reminder("Przypominaj mi co miesiąc o ósmej, żeby kupić 2 bilety")
        assertEquals("Kupić 2 bilety", tickets.content)
        assertEquals(emptyList(), tickets.time.monthDays)
    }

    @Test
    fun `other repetitions are noticed and never taken for a simple one`() {
        listOf(
            "co drugi dzień", "co dwa dni", "co drugi poniedziałek", "w poniedziałki i środy", "w dni robocze",
            "w weekendy", "od poniedziałku do piątku", "co osiem godzin", "co godzinę", "dwa razy dziennie",
            "raz na dwa tygodnie", "w każdy pierwszy poniedziałek miesiąca", "codziennie oprócz niedzieli",
            "codziennie przez tydzień", "codziennie do piątku", "codziennie i co tydzień", "codziennie w piątek",
            "w każdy poniedziałek i każdy czwartek", "co pół godziny",
            "co kwartał", "co pół roku", "co semestr", "kwartalnie", "co dwa kwartały", "każdego lata", "co dzień roboczy",
            "co wieczór", "co rano", "codziennie od jutra", "codziennie do odwołania", "codziennie do końca roku",
        ).forEach {
            "Przypominaj mi $it o ósmej o lekach".let { phrase -> assertTrue(reminder(phrase).time.cannotRepeat(), phrase) }
            "Przypominaj mi o lekach $it".let { phrase -> assertTrue(reminder(phrase).time.cannotRepeat(), phrase) }
        }
        assertTrue(reminder("Przypomnij mi o ósmej, żeby przez tydzień brać leki codziennie").time.cannotRepeat())
        assertTrue(reminder("Przypominaj mi codziennie o ósmej, żeby wziąć leki od jutra").time.cannotRepeat())
        listOf("co drugi dzień", "raz na dwa tygodnie", "dwa razy w tygodniu", "w poniedziałki i środy").forEach {
            assertTrue(reminder("Przypominaj mi o ósmej, żeby podlać kwiaty $it").time.cannotRepeat(), it)
            assertTrue(reminder("Przypominaj mi jutro, żeby podlać kwiaty $it").time.cannotRepeat(), it)
        }
    }

    @Test
    fun `what looks like a time but is none clear enough is asked for`() {
        assertEquals(listOf<SpokenDay>(SpokenDay.Vague), reminder("Przypomnij mi dziesiątego o ósmej o czynszu").time.days)
        assertTrue(reminder("Przypomnij mi za chwilę o praniu").time.hours.single().vague)
        assertTrue(reminder("Przypomnij mi około ósmej o praniu").time.hours.single().vague)
        assertEquals(2, reminder("Przypomnij mi jutro o ósmej o dziesiątej o praniu").time.hours.size)
        // Before what it is, nobody but the user knows when that is.
        assertEquals(NotUnderstood, interpret("Przypomnij mi jutro o ósmej o wizycie godzinę wcześniej"))
    }

    @Test
    fun `another command in it is only what to remind of, and another command stays one`() {
        mapOf(
            "Przypomnij mi o ósmej, żeby zadzwonić do mamy" to "Zadzwonić do mamy",
            "Przypomnij mi o ósmej zadzwoń do mamy" to "Zadzwoń do mamy",
            "Przypomnij mi o ósmej, żeby dodać dentystę do kalendarza" to "Dodać dentystę do kalendarza",
            "Przypomnij mi o ósmej, żeby ustawić budzik na siódmą" to "Ustawić budzik na siódmą",
            "Ustaw przypomnienie kupić budzik o ósmej" to "Kupić budzik",
        ).forEach { (phrase, content) -> assertEquals(content, reminder(phrase).content, phrase) }
        assertIs<Command.AddEvent>(interpret("Dodaj dentystę jutro o dziesiątej i przypomnij godzinę wcześniej"))
        assertIs<Command.SetAlarm>(interpret("Ustaw budzik na siódmą"))
        assertIs<Command.PlayMusic>(interpret("Zagraj Przypomnij mi"))
        listOf("Nie przypominaj mi o lekach", "Usuń przypomnienie", "Przypomnienie o lekach", "Przypomniało mi się")
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `an end or an exception of a repetition is refused wherever it stands`() {
        listOf("codziennie", "co tydzień", "co miesiąc").forEach { repetition ->
            listOf(
                "oprócz niedzieli", "oprócz weekendów", "z wyjątkiem soboty i niedzieli", "ale nie w piątek",
                "przez tydzień", "przez cały tydzień", "przez dwa miesiące", "do piątku", "do marca", "do 5 stycznia",
                "do odwołania", "do końca roku", "do końca marca", "do przyszłego piątku", "do świąt",
            ).forEach { limit ->
                listOf(
                    "Przypominaj mi $repetition o ósmej, żeby wziąć leki, $limit",
                    "Przypominaj mi $repetition o ósmej, że mam wziąć leki, $limit",
                    "Przypominaj mi $repetition $limit o ósmej, żeby wziąć leki",
                    "Przypominaj mi $repetition o ósmej o lekach $limit",
                    "Przypominaj mi o ósmej, żeby wziąć leki, $repetition $limit",
                ).forEach { assertTrue(reminder(it).time.cannotRepeat(), it) }
            }
        }
        mapOf(
            "Przypominaj mi codziennie o ósmej, żeby ćwiczyć przez godzinę" to "Ćwiczyć przez godzinę",
            "Przypominaj mi codziennie o ósmej, żeby pić wodę przez cały dzień" to "Pić wodę przez cały dzień",
            "Przypominaj mi codziennie o ósmej, żeby zadzwonić do mamy" to "Zadzwonić do mamy",
            "Przypominaj mi codziennie o ósmej, żeby zjeść obiad do końca" to "Zjeść obiad do końca",
            // A deadline of each month or year is no end of the repetition.
            "Przypominaj mi co miesiąc pierwszego o ósmej, żeby zapłacić czynsz do dziesiątego" to
                "Zapłacić czynsz do dziesiątego",
            "Przypominaj mi co roku 1 kwietnia o ósmej, żeby złożyć PIT do 30 kwietnia" to "Złożyć PIT do 30 kwietnia",
            // Without a repetition there is nothing to end.
            "Przypomnij mi jutro o ósmej, żeby oddać raport do piątku" to "Oddać raport do piątku",
        ).forEach { (phrase, content) ->
            val command = reminder(phrase)
            assertEquals(content, command.content, phrase)
            assertTrue(!command.time.cannotRepeat(), phrase)
        }
    }

    @Test
    fun `a weekday at the end of what comes every day belongs to it`() {
        mapOf(
            "Przypominaj mi codziennie o ósmej, żeby uczyć się na egzamin w piątek" to "Uczyć się na egzamin w piątek",
            "Przypominaj mi codziennie, żeby uczyć się do egzaminu w piątek o ósmej" to "Uczyć się do egzaminu w piątek",
            "Przypominaj mi codziennie o ósmej o egzaminie w piątek" to "O egzaminie w piątek",
        ).forEach { (phrase, content) ->
            val command = reminder(phrase)
            assertEquals(content, command.content, phrase)
            assertEquals(SpokenReminderTime(hours = at(8), repetition = EventRepetition.DAILY), command.time, phrase)
        }
        assertTrue(reminder("Przypominaj mi codziennie o ósmej w piątek o lekach").time.cannotRepeat())
    }

    @Test
    fun `dodaj przypomnienie sets a reminder too`() {
        val expected = Command.Remind("O lekach", SpokenReminderTime(days = tomorrow, hours = at(8)))
        ADDING_VERBS.forEach { verb ->
            assertEquals(expected, interpret("$verb przypomnienie jutro o ósmej o lekach"), verb)
        }
        assertEquals(expected, interpret("Dodaj mi, proszę, nowe przypomnienie jutro o ósmej o lekach"))
        assertEquals(expected, interpret("Dodaj do kalendarza przypomnienie jutro o ósmej o lekach"))
        assertEquals(expected, interpret("Dodaj przypomnienie do kalendarza jutro o ósmej o lekach"))
        assertIs<Command.AddEvent>(interpret("Dodaj wizytę jutro o ósmej z przypomnieniem"))
    }

    @Test
    fun `a repetition or a near day at the end counts also after a fact`() {
        val pills = reminder("Przypominaj mi o ósmej, że mam wziąć leki, codziennie")
        assertEquals("Mam wziąć leki", pills.content)
        assertEquals(SpokenReminderTime(hours = at(8), repetition = EventRepetition.DAILY), pills.time)
        val near = reminder("Przypomnij mi o ósmej, że mam wziąć leki jutro")
        assertEquals("Mam wziąć leki", near.content)
        assertEquals(SpokenReminderTime(days = tomorrow, hours = at(8)), near.time)
        listOf("co drugi dzień", "co kwartał", "codziennie oprócz niedzieli").forEach {
            assertTrue(reminder("Przypominaj mi o ósmej, że mam wziąć leki, $it").time.cannotRepeat(), it)
        }
    }

    @Test
    fun `sundays in the plural come every week, and one Sunday is once`() {
        val sunday = listOf<SpokenDay>(SpokenDay.Weekday(DayOfWeek.SUNDAY))
        val weekly = SpokenReminderTime(sunday, hours = at(8), repetition = EventRepetition.WEEKLY)
        assertEquals(weekly, reminder("Przypominaj mi w niedziele o ósmej o basenie").time)
        assertEquals(weekly, reminder("Przypominaj mi o ósmej, żeby pójść na basen w niedziele").time)
        assertEquals(weekly.copy(repetition = null), reminder("Przypomnij mi w niedzielę o ósmej o basenie").time)
        // With the mark as a character of its own.
        assertEquals(weekly.copy(repetition = null), reminder("Przypomnij mi w niedziele\u0328 o ósmej o basenie").time)
    }

    @Test
    fun `every synonym of a simple repetition`() {
        mapOf(
            EventRepetition.DAILY to listOf("codziennie", "co dzień", "każdego dnia", "raz dziennie"),
            EventRepetition.WEEKLY to
                listOf("co tydzień", "każdego tygodnia", "raz w tygodniu", "raz na tydzień", "cotygodniowo"),
            EventRepetition.MONTHLY to
                listOf("co miesiąc", "każdego miesiąca", "raz w miesiącu", "raz na miesiąc", "comiesięcznie"),
            EventRepetition.YEARLY to
                listOf("co roku", "co rok", "corocznie", "każdego roku", "raz w roku", "raz na rok"),
        ).forEach { (repetition, phrases) ->
            phrases.forEach {
                val command = reminder("Przypominaj mi $it o ósmej o lekach")
                assertEquals(SpokenReminderTime(hours = at(8), repetition = repetition), command.time, it)
                assertEquals("O lekach", command.content, it)
            }
        }
        val rent = reminder("Przypominaj mi co miesiąc o ósmej, żeby zapłacić czynsz dziesiątego")
        assertEquals("Zapłacić czynsz", rent.content)
        assertEquals(listOf(10), rent.time.monthDays)
    }

    @Test
    fun `bilety na piątek without a day said are for that day, and OFFKA does not ask`() {
        val command = reminder("Przypomnij mi o ósmej, żeby kupić bilety na piątek")
        assertEquals("Kupić bilety na piątek", command.content)
        assertEquals(SpokenReminderTime(hours = at(8)), command.time)
    }

    @Test
    fun `printing reveals nothing`() = assertEquals("Remind", reminder("Przypomnij mi o lekach").toString())
}
