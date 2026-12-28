package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.time.PartOfDay
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenAlarm
import app.kusz.offka.core.time.SpokenClock
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.SpokenHours
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ClockRulesTest {
    private fun length(phrase: String) = assertIs<Command.SetTimer>(interpret(phrase), phrase).length
    private fun alarm(phrase: String) = assertIs<Command.SetAlarm>(interpret(phrase), phrase).alarm

    @Test
    fun `every way to ask for a timer`() {
        listOf(
            "Ustaw minutnik na dziesięć minut", "włącz minutnik na 10 minut", "NASTAW MINUTNIK NA DZIESIĘĆ MINUT!",
            "Minutnik dziesięć minut", "minutnik na 10 min", "Odlicz dziesięć minut", "Odlicz mi, proszę, 10 minut",
            "Hej, proszę, ustaw mi teraz minutnik, proszę cię, na dziesięć minut, dziękuję", "ustaw na 10 minut minutnik",
        ).forEach { assertEquals(Said.Clear(Duration.ofMinutes(10)), length(it), it) }
    }

    @Test
    fun `every form of duration`() {
        mapOf(
            "sekundę" to 1L, "jedną sekundę" to 1L, "30 sekund" to 30L, "czterdzieści pięć sekund" to 45L,
            "minutę" to 60L, "jedna minuta" to 60L, "dwie minuty" to 120L, "pół minuty" to 30L, "półtorej minuty" to 90L,
            "dwie i pół minuty" to 150L, "sześćdziesiąt sekund" to 60L, "dziewięćdziesiąt minut" to 5400L,
            "sto dwadzieścia minut" to 7200L, "1440 minut" to 86400L, "86400 sekund" to 86400L,
            "kwadrans" to 900L, "trzy kwadranse" to 2700L, "pół godziny" to 1800L, "półgodziny" to 1800L,
            "godzinę" to 3600L, "półtorej godziny" to 5400L, "1,5 godziny" to 5400L, "0.5 godziny" to 1800L,
            "godzinę i pół" to 5400L, "dwie i pół godziny" to 9000L, "dwie godziny" to 7200L, "24 godziny" to 86400L,
            "dobę" to 86400L,
            "godzinę i 15 minut" to 4500L, "godzinę i kwadrans" to 4500L, "dwie godziny trzydzieści minut" to 9000L,
            "minutę i trzydzieści sekund" to 90L, "1 godzinę 5 minut i 10 sekund" to 3910L,
            "godzinę i dziesięć sekund" to 3610L,
            // Impossible, which is told once it is known.
            "zero minut" to 0L, "0 sekund" to 0L, "trzy dni" to 259200L, "tydzień" to 604800L, "25 godzin" to 90000L,
        ).forEach { (spoken, seconds) ->
            val expected = Said.Clear(Duration.ofSeconds(seconds))
            assertEquals(expected, length("Ustaw minutnik na $spoken"), spoken)
            assertEquals(expected, length("Odlicz $spoken"), spoken)
            assertEquals(expected.value, readTimerAnswer(spoken), spoken)
        }
    }

    @Test
    fun `a length that is missing or not clear stays unknown`() {
        listOf("Ustaw minutnik", "Minutnik", "Odlicz", "Włącz minutnik, proszę")
            .forEach { assertEquals(Said.Nothing, length(it), it) }
        listOf(
            "Ustaw minutnik na chwilę", "Ustaw minutnik na dziesięć", "Ustaw minutnik na 18:00",
            "Ustaw minutnik na około dziesięć minut", "Ustaw minutnik na dziesięć minut pięć minut",
            "Ustaw minutnik na 10 minut albo 15 minut", "Ustaw minutnik na godzinę ósmą",
            "Ustaw minutnik na jajka na sześć minut", "Ustaw minutnik na 10 minut 30",
        ).forEach { assertEquals(Said.Unclear, length(it), it) }
    }

    @Test
    fun `an answer about the length can repeat words of the command, but nothing else`() {
        listOf("dziesięć minut", "na 10 minut", "Na dziesięć minut, proszę", "Ustaw na 10 minut", "minutnik 10 minut")
            .forEach { assertEquals(Duration.ofMinutes(10), readTimerAnswer(it), it) }
        listOf("", "dziesięć", "krótko", "dziesięć minut albo kwadrans", "chyba dziesięć minut")
            .forEach { assertEquals(null, readTimerAnswer(it), it) }
    }

    private fun at(hour: Int, minute: Int = 0, part: PartOfDay? = null) =
        SpokenAlarm(hours = listOf(SpokenHours(SpokenClock(hour, minute, part))))

    @Test
    fun `every way to ask for an alarm`() {
        mapOf(
            "Obudź mnie o szóstej trzydzieści" to at(6, 30),
            "Ustaw budzik na siódmą" to at(7),
            "nastaw mi, proszę, budzik na 7:15" to at(7, 15),
            "Budzik na siedemnastą" to at(17),
            "Budzik siedemnasta" to at(17),
            "Obudź nas o piątej rano, proszę" to at(5, part = PartOfDay.MORNING),
            "Obudź mnie rano o piątej" to at(5, part = PartOfDay.MORNING),
            "Obudź mnie za piętnaście ósma" to at(7, 45),
            "Obudź mnie wpół do ósmej" to at(7, 30),
            "Ustaw na siódmą budzik" to at(7),
            "Obudź mnie za osiem godzin" to SpokenAlarm(fromNow = listOf(Duration.ofHours(8))),
            "Obudź mnie za dziewięćdziesiąt minut" to SpokenAlarm(fromNow = listOf(Duration.ofMinutes(90))),
            "Obudź mnie jutro o szóstej rano" to
                at(6, part = PartOfDay.MORNING).copy(days = listOf(SpokenDay.FromToday(1))),
            "Budzik na piątek na szóstą rano" to
                at(6, part = PartOfDay.MORNING).copy(days = listOf(SpokenDay.Weekday(FRIDAY))),
            "Obudź mnie jutro rano" to SpokenAlarm(listOf(SpokenDay.FromToday(1)), part = PartOfDay.MORNING),
            "Budź mnie o siódmej" to at(7),
            "Budzik na 7.10" to at(7, 10),
            "Budzik na 6.05" to at(6, 5),
            "Obudź mnie za kwadrans ósma" to at(7, 45),
            "Obudź mnie za trzy dni o siódmej" to at(7).copy(days = listOf(SpokenDay.FromToday(3))),
            "Obudź mnie" to SpokenAlarm(),
            "Ustaw budzik" to SpokenAlarm(),
        ).forEach { (phrase, expected) -> assertEquals(expected, alarm(phrase), phrase) }
    }

    @Test
    fun `an alarm repeats on days of the week`() {
        val every = DayOfWeek.entries.toSet()
        val working = every - SATURDAY - SUNDAY
        mapOf(
            "codziennie" to every, "każdego dnia" to every, "co dzień" to every,
            "w dni robocze" to working, "w dni powszednie" to working,
            "od poniedziałku do piątku" to working, "od poniedziałku do niedzieli" to every,
            "od piątku do poniedziałku" to setOf(FRIDAY, SATURDAY, SUNDAY, MONDAY),
            "w weekendy" to setOf(SATURDAY, SUNDAY), "w każdy weekend" to setOf(SATURDAY, SUNDAY),
            "w soboty" to setOf(SATURDAY), "we wtorki" to setOf(TUESDAY),
            "w poniedziałki i środy" to setOf(MONDAY, WEDNESDAY),
            "w poniedziałki, środy i w piątki" to setOf(MONDAY, WEDNESDAY, FRIDAY),
            "w soboty i niedziele" to setOf(SATURDAY, SUNDAY), "w niedziele i soboty" to setOf(SATURDAY, SUNDAY),
            "w każdą niedzielę" to setOf(SUNDAY), "co środę" to setOf(WEDNESDAY),
            "w każdy poniedziałek i środę" to setOf(MONDAY, WEDNESDAY),
            "w dni robocze i soboty" to every - SUNDAY,
        ).forEach { (days, expected) ->
            val wanted = at(6, 30, PartOfDay.MORNING).copy(repeated = expected)
            assertEquals(wanted, alarm("Obudź mnie $days o szóstej trzydzieści rano"), days)
            assertEquals(wanted, alarm("Ustaw budzik na szóstą trzydzieści rano $days"), days)
        }
        // These sound the same, so it is the one that rings only once.
        listOf("w niedzielę", "w niedziele").forEach {
            assertEquals(listOf<SpokenDay>(SpokenDay.Weekday(SUNDAY)), alarm("Obudź mnie $it o ósmej").days, it)
        }
    }

    @Test
    fun `anything else said about an alarm keeps it from being understood`() {
        listOf(
            "Obudź mnie codziennie oprócz niedzieli o szóstej rano", "Obudź mnie o szóstej albo o siódmej",
            "Obudź mnie co drugi dzień o szóstej", "Obudź mnie co dwa dni o szóstej", "Obudź mnie co roku o szóstej",
            "Obudź mnie codziennie od jutra o szóstej", "Obudź mnie jutro i w soboty o szóstej",
            "Obudź mnie w poniedziałek i środę o szóstej", "Obudź mnie do soboty o szóstej",
            "Obudź Karolę o szóstej", "Obudź mnie codziennie w dni robocze o szóstej", "Obudź mnie przez cały dzień",
            "Obudź mnie o szóstej na cały dzień", "Nie budź mnie o szóstej",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `nothing else about timers and alarms is understood`() {
        listOf(
            "Minutnik stop", "Budzik wyłącz", "Wyłącz światło", "Usuń przypomnienie o budziku", "Nie wyłącz budzika",
            "Ile zostało na minutniku", "Odlicz do dziesięciu", "Ustaw", "Ustaw na siódmą", "Ustaw głośność na dziesięć",
            "Anuluj",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `an alarm some time from now understands every length of a timer`() {
        mapOf(
            "1 godzinę" to 60L, "godzinę i 1 minutę" to 61L, "2 i pół godziny" to 150L, "10 min" to 10L,
            "godzinę i pół" to 90L, "półtorej godziny" to 90L, "1,5 godziny" to 90L, "trzy kwadranse" to 45L,
            "kwadrans" to 15L, "pół godziny" to 30L, "godzinę piętnaście minut" to 75L, "dobę" to 1440L,
        ).forEach { (spoken, minutes) ->
            assertEquals(SpokenAlarm(fromNow = listOf(Duration.ofMinutes(minutes))), alarm("Obudź mnie za $spoken"), spoken)
        }
        listOf("Obudź mnie za 8", "Obudź mnie za chwilę", "Obudź mnie za godzinę dziesięć")
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `what an alarm is for is left out, unless it could be about time or an exception`() {
        listOf(
            "Obudź mnie do pracy o szóstej", "Obudź mnie o szóstej do szkoły", "Ustaw budzik na trening na szóstą",
            "Budzik na pociąg na szóstą", "Obudź mnie na pociąg do Krakowa o szóstej",
        ).forEach { assertEquals(at(6), alarm(it), it) }
        assertEquals(at(6), readAlarmAnswer("o szóstej do pracy"))
        assertEquals(SpokenAlarm(), alarm("Obudź mnie do pracy"))
        listOf(
            "Obudź mnie do pracy o szóstej oprócz niedzieli", "Obudź mnie do pracy ale nie o szóstej",
            "Obudź mnie codziennie do pracy oprócz piątku o szóstej", "Obudź mnie na weekend o ósmej",
            "Obudź mnie na święta o ósmej", "Obudź mnie do odwołania o szóstej", "Obudź mnie na dziesięć minut o szóstej",
            "Obudź mnie na drugą zmianę o szóstej", "Obudź mnie na trening albo mecz o szóstej",
            "Obudź mnie do o szóstej", "Obudź mnie do soboty o szóstej", "Obudź mnie na ale o szóstej",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `polite requests with an infinitive work like the commands`() {
        mapOf(
            "Możesz ustawić minutnik na 10 minut" to "Ustaw minutnik na 10 minut",
            "Proszę nastawić minutnik na 10 minut" to "Ustaw minutnik na 10 minut",
            "Mógłbyś mi, proszę, włączyć minutnik na 10 minut?" to "Ustaw minutnik na 10 minut",
            "możesz odliczyć 10 minut" to "Odlicz 10 minut",
            "Możesz mnie obudzić o siódmej rano" to "Obudź mnie o siódmej rano",
            "Czy możesz obudzić mnie o siódmej rano?" to "Obudź mnie o siódmej rano",
            "Proszę mnie budzić codziennie o siódmej rano" to "Obudź mnie codziennie o siódmej rano",
            "Proszę ustawić budzik na siódmą rano" to "Obudź mnie o siódmej rano",
            "Możesz wyłączyć budzik?" to "Wyłącz budzik",
        ).forEach { (request, command) ->
            assertIs<Command>(interpret(command), command)
            assertEquals(interpret(command), interpret(request), request)
        }
        listOf(
            "Możesz mnie nie budzić o siódmej", "Nie możesz mnie obudzić o siódmej", "Ustawić minutnik na 10 minut",
            "Możesz włączyć Spotify", "Możesz ustawić głośność na dziesięć", "Możesz włączyć budzik",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `turning off is understood, whatever follows, though only to say that it is not done`() {
        listOf("Wyłącz", "Usuń", "Skasuj", "Odwołaj", "Anuluj", "Możesz wyłączyć", "Proszę usunąć", "Możesz skasować",
            "Możesz odwołać", "Proszę anulować").forEach { verb ->
            listOf("budzik", "minutnik", "budzik na siódmą", "mi, proszę, wszystkie budziki", "minutnik i zagraj Kult")
                .forEach { assertEquals(Command.CancelClock, interpret("$verb $it"), "$verb $it") }
        }
    }

    @Test
    fun `near phrases stay as they are`() {
        mapOf(
            "Włącz muzykę" to Command.Playback(PlaybackAction.RESUME),
            "Włącz Zegar" to Command.OpenApp("Zegar"),
            "Otwórz minutnik" to Command.OpenApp("minutnik"),
            "Włącz aplikację Minutnik" to Command.OpenApp("Minutnik"),
            // It would be one that the user has made.
            "Włącz budzik" to Command.OpenApp("budzik"),
            "Zagraj Minutnik" to Command.PlayMusic("Minutnik"),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
    }

    @Test
    fun `printing reveals nothing`() {
        assertEquals("SetTimer", interpret("Minutnik na 10 minut").toString())
        assertEquals("SetAlarm", interpret("Budzik na siódmą").toString())
    }
}
