package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.wordsOf
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TimeWordsTest {
    /** A Sunday. */
    private val today = LocalDate.of(2026, 12, 27)

    private fun day(phrase: String, today: LocalDate = this.today) = dayOf(readTime(wordsOf(phrase)).time.days, today)

    private fun assertDays(vararg expected: Pair<String, String>, today: LocalDate = this.today) =
        expected.forEach { (phrase, day) ->
            assertEquals(Said.Clear(LocalDate.parse(day)), day(phrase, today), phrase)
            assertEquals(emptyList(), readTime(wordsOf(phrase)).others.map { it.normalized }, phrase)
        }

    @Test
    fun `days from today`() = assertDays(
        "dziś" to "2026-12-27", "na dzisiaj" to "2026-12-27", "Jutro" to "2026-12-28", "pojutrze" to "2026-12-29",
        "za trzy dni" to "2026-12-30", "za 3 dni" to "2026-12-30", "za tydzień" to "2027-01-03",
        "za dwa tygodnie" to "2027-01-10", "za dwadzieścia jeden dni" to "2027-01-17",
    )

    @Test
    fun `a weekday is the next one after today`() {
        assertDays(
            "w poniedziałek" to "2026-12-28", "we wtorek" to "2026-12-29", "w środę" to "2026-12-30",
            "w czwartek" to "2026-12-31", "na piątek" to "2027-01-01", "w sobotę" to "2027-01-02",
            "w niedzielę" to "2027-01-03", "w tę sobotę" to "2027-01-02",
            // Of the week that begins tomorrow.
            "w przyszły piątek" to "2027-01-01", "w przyszłą niedzielę" to "2027-01-03",
        )
        assertDays(
            "w piątek" to "2027-01-01", "w przyszły piątek" to "2027-01-08", "w przyszły poniedziałek" to "2027-01-04",
            "w poniedziałek" to "2027-01-04", "w piątek w przyszłym tygodniu" to "2027-01-08",
            "w przyszłym tygodniu w środę" to "2027-01-06",
            today = LocalDate.of(2026, 12, 28),
        )
    }

    @Test
    fun `dates without a year are the next such ones`() {
        assertDays(
            "3 stycznia" to "2027-01-03", "trzeciego stycznia" to "2027-01-03", "na 3. stycznia" to "2027-01-03",
            "dnia 27 grudnia" to "2026-12-27", "26 grudnia" to "2027-12-26",
            "trzydziestego pierwszego grudnia" to "2026-12-31", "dwudziestego drugiego lipca" to "2027-07-22",
            "3 stycznia 2028" to "2028-01-03", "3 stycznia 2028 roku" to "2028-01-03",
            "trzeciego maja dwa tysiące dwudziestego ósmego roku" to "2028-05-03",
            "3 maja przyszłego roku" to "2027-05-03",
            "w piątek 8 stycznia" to "2027-01-08",
            "29 lutego" to "2028-02-29", "29 lutego 2028" to "2028-02-29",
        )
        assertDays("29 lutego" to "2104-02-29", today = LocalDate.of(2096, 3, 1))
        assertDays("1 stycznia" to "2027-01-01", today = LocalDate.of(2026, 12, 31))
    }

    @Test
    fun `days that do not exist, have passed or differ are unclear`() {
        listOf(
            "30 lutego", "31 kwietnia", "45 maja", "29 lutego 2027", "3 stycznia 2025", "jutro pojutrze",
            "w piątek w sobotę", "w czwartek 8 stycznia", "od 3 do 5 stycznia", "od 3 stycznia do 5 stycznia", "do piątku",
        ).forEach { assertEquals(Said.Unclear, day(it), it) }
        listOf("", "kiedyś", "3", "za chwilę", "trzeciego")
            .forEach { assertEquals(Said.Nothing, day(it), it) }
    }

    private fun hours(phrase: String, bare: Boolean = false) = meantHours(readTime(wordsOf(phrase), bare).time.hours).let { said ->
        if (said is Said.Clear) said.value.times()?.let { Said.Clear(it) } ?: Said.Unclear else said
    }

    private fun assertHours(vararg expected: Pair<String, String>, bare: Boolean = false) =
        expected.forEach { (phrase, text) ->
            val (start, end) = (text.split("-") + null).take(2)
            assertEquals(
                Said.Clear(Hours(LocalTime.parse(start), end?.let(LocalTime::parse))), hours(phrase, bare), phrase,
            )
            assertEquals(emptyList(), readTime(wordsOf(phrase), bare).others.map { it.normalized }, phrase)
        }

    @Test
    fun `every form of an hour`() = assertHours(
        "o dziesiątej" to "10:00", "na dwunastą" to "12:00", "o 10:30" to "10:30", "o 10.30" to "10:30",
        "o 10" to "10:00", "na 12" to "12:00", "10:30" to "10:30", "o godzinie dziesiątej" to "10:00",
        "o dziesiątej trzydzieści" to "10:30", "o dziesiątej zero pięć" to "10:05",
        "o dwudziestej pierwszej czterdzieści pięć" to "21:45", "o zerowej trzydzieści" to "00:30",
        "wpół do ósmej" to "07:30", "o wpół do ósmej" to "07:30", "w pół do ósmej" to "07:30",
        "wpół do pierwszej" to "12:30", "za piętnaście ósma" to "07:45", "za 15 ósma" to "07:45",
        "za kwadrans ósma" to "07:45", "kwadrans po ósmej" to "08:15", "w południe" to "12:00",
        "o osiemnastej" to "18:00", "o dwudziestej trzeciej" to "23:00",
    )

    @Test
    fun `an hour without a part of the day is the likely one`() {
        val words = listOf(
            "pierwszej", "drugiej", "trzeciej", "czwartej", "piątej", "szóstej", "siódmej", "ósmej", "dziewiątej",
            "dziesiątej", "jedenastej", "dwunastej",
        )
        val likely = listOf(13, 14, 15, 16, 17, 18, 7, 8, 9, 10, 11, 12)
        words.zip(likely).forEach { (word, hour) -> assertHours("o $word" to LocalTime.of(hour, 0).toString()) }
        assertHours(
            "o szóstej rano" to "06:00", "o ósmej rano" to "08:00", "rano o szóstej" to "06:00",
            "o ósmej wieczorem" to "20:00", "wieczorem o ósmej" to "20:00", "o dziesiątej w nocy" to "22:00",
            "o drugiej w nocy" to "02:00", "o drugiej po południu" to "14:00", "o 8 po południu" to "20:00",
        )
    }

    @Test
    fun `an end is the next time its hour comes after the start`() = assertHours(
        "od dziesiątej do dwunastej" to "10:00-12:00", "od 10:30 do 12:15" to "10:30-12:15",
        "od ósmej do szesnastej" to "08:00-16:00", "od ósmej do czwartej" to "08:00-16:00",
        "od piątej do siódmej" to "17:00-19:00", "od szóstej do czternastej" to "06:00-14:00",
        "od dwudziestej drugiej do szóstej" to "22:00-06:00", "od dwudziestej do północy" to "20:00-00:00",
        // The word at the end is about the start too, where that makes sense.
        "od siódmej do dziewiątej wieczorem" to "19:00-21:00", "od pierwszej do trzeciej po południu" to "13:00-15:00",
        "od dziesiątej do drugiej po południu" to "10:00-14:00", "od ósmej do drugiej w nocy" to "20:00-02:00",
        "wieczorem od siódmej do dziewiątej" to "19:00-21:00", "od ósmej rano do szóstej wieczorem" to "08:00-18:00",
        "o dziesiątej do wpół do dwunastej" to "10:00-11:30",
    )

    @Test
    fun `hours that differ, do not fit the part of the day or could be of two days are unclear`() = listOf(
        "o ósmej o dziesiątej", "o czternastej rano", "o dwunastej w nocy", "o północy", "o dwudziestej czwartej",
        "o dwunastej wieczorem na dziesiątą",
    ).forEach { assertEquals(Said.Unclear, hours(it), it) }

    @Test
    fun `a bare hour counts only in an answer`() {
        assertHours("dziesiąta" to "10:00", "dziesiąta trzydzieści" to "10:30", "18" to "18:00", bare = true)
        assertHours("jedenasta wieczorem" to "23:00", "dziesiątej" to "10:00", bare = true)
        listOf(
            "dziesiąta", "18", "na 3 osoby", "na trzy osoby", "na 40 urodziny", "na osiemnastą rocznicę", "o 25",
            "na 2 godziny", "o dziewczynie",
        ).forEach { assertEquals(Said.Nothing, hours(it), it) }
    }

    @Test
    fun `a day next to an hour keeps its numbers`() {
        val time = readTime(wordsOf("o 10 30 stycznia")).time
        assertEquals(listOf(SpokenClock(10)), time.hours.map { it.start })
        assertEquals(listOf<SpokenDay>(SpokenDay.Date(30, 1)), time.days)
    }

    @Test
    fun `an hour that has passed today is the other one if that is still ahead`() {
        fun at(phrase: String, now: String) =
            readTime(wordsOf(phrase)).time.hours.single().times(LocalTime.parse(now))
        mapOf(
            ("o dziesiątej" to "20:00") to "22:00", ("o dziesiątej" to "09:00") to "10:00",
            ("o dziesiątej" to "10:00") to "10:00", ("o dziesiątej" to "22:00") to "22:00",
            // Both have passed, or it was said which one is meant.
            ("o dziesiątej" to "22:01") to "10:00", ("o dziesiątej rano" to "20:00") to "10:00",
            ("o dwunastej" to "13:00") to "12:00", ("o trzeciej" to "02:00") to "15:00",
            ("wpół do ósmej" to "12:00") to "19:30",
            // Not until sixteen the next day.
            ("od ósmej do szesnastej" to "12:00") to "08:00",
        ).forEach { (said, start) -> assertEquals(LocalTime.parse(start), at(said.first, said.second)?.start, "$said") }
        assertEquals(LocalTime.of(23, 0), at("od dziesiątej do jedenastej", "20:00")?.end)
    }

    @Test
    fun `an hour that is only a limit or about right is unclear, and leaves nothing behind`() = listOf(
        "około dziesiątej", "o około dziesiątej", "koło 10", "po dziesiątej", "przed dziesiątą",
        "między dziesiątą a dwunastą", "między 10 a 12", "do dziesiątej", "po 10", "mniej więcej o dziesiątej",
        "najpóźniej o 10:30", "po 10:30", "do południa", "przed północą", "za około dwie godziny", "za kilka minut",
    ).forEach {
        assertEquals(Said.Unclear, hours(it), it)
        assertEquals(emptyList(), readTime(wordsOf(it)).others.map { word -> word.normalized }, it)
    }

    @Test
    fun `hours from now`() {
        mapOf(
            "za dwie godziny" to 120, "za 2 godziny" to 120, "za pół godziny" to 30, "za godzinę" to 60,
            "za kwadrans" to 15, "za dziesięć minut" to 10, "za godzinę i piętnaście minut" to 75,
            "za dwie i pół godziny" to 150,
        ).forEach { (phrase, minutes) ->
            val read = readTime(wordsOf(phrase))
            assertEquals(SpokenTime(fromNow = listOf(SpokenDuration(minutes = minutes))), read.time, phrase)
            assertEquals(emptyList(), read.others, phrase)
        }
        assertEquals(emptyList(), readTime(wordsOf("na dwie godziny")).time.fromNow)
    }

    @Test
    fun `a weekday some weeks from now is that of the week then`() {
        assertDays(
            "za tydzień w piątek" to "2027-01-01", "za dwa tygodnie w piątek" to "2027-01-08",
            "za 2 tygodnie we wtorek" to "2027-01-05",
        )
        assertDays("za tydzień w piątek" to "2027-01-08", today = LocalDate.of(2026, 12, 30))
        assertEquals(Said.Unclear, day("za tydzień w przyszły piątek"))
    }

    @Test
    fun `a range or a limit of days is no single day`() = listOf(
        "od piątku do 5 stycznia", "od jutra do piątku", "od jutra", "od 3 stycznia", "do 5 stycznia", "po niedzieli",
        "przed piątkiem", "między piątkiem a niedzielą", "między 3 a 5 stycznia", "3-5 stycznia", "3 i 4 stycznia",
        "od trzeciego do piątego stycznia", "w dniach 3-5 stycznia", "w weekend", "w przyszłym tygodniu",
        "za miesiąc", "za dwa lata", "za kilka dni", "3 stycznia 1999",
    ).forEach { assertEquals(Said.Unclear, day(it), it) }

    @Test
    fun `hours and dates written with digits`() {
        assertHours(
            "10:00-12:00" to "10:00-12:00", "10-12" to "10:00-12:00", "o 10–12" to "10:00-12:00",
            "w godzinach 10-12" to "10:00-12:00", "w godzinach od 10 do 12" to "10:00-12:00",
            "w godzinach od dziesiątej do dwunastej" to "10:00-12:00", "7-9 wieczorem" to "19:00-21:00",
            "na 10.30" to "10:30", "o 15.01" to "15:01",
        )
        listOf("na 15.01", "15.01", "w 15.01", "10.01-12.01").forEach {
            assertEquals(Said.Unclear, day(it), it)
            assertEquals(Said.Nothing, hours(it), it)
        }
        assertDays("15.01.2027" to "2027-01-15")
        listOf("3-5 osób", "25-30").forEach { assertEquals(Said.Nothing, hours(it), it) }
    }

    @Test
    fun `noon and midnight as answers mean what they mean in a command`() {
        assertHours("południe" to "12:00", "w południe" to "12:00", bare = true)
        listOf("północ", "o północy").forEach { assertEquals(Said.Unclear, hours(it, bare = true), it) }
        listOf("na południe", "południe", "północ").forEach { assertEquals(Said.Nothing, hours(it), it) }
    }

    @Test
    fun `an ordinal that belongs to the next word is no hour`() {
        listOf(
            "o pierwszej pomocy", "na drugą dawkę", "od drugiej babci", "o drugiej wojnie", "do piątej klasy",
            "na pierwszą randkę", "przed pierwszą komunią", "na trzecią zmianę",
        ).forEach { assertEquals(Said.Nothing, hours(it), it) }
        mapOf(
            "o dziesiątej spotkanie z Karolą" to "10:00", "o ósmej dzieci do szkoły" to "08:00",
            "o drugiej zmianę opon" to "14:00", "na dwunastą urodziny" to "12:00", "o dziesiątej grupy" to "10:00",
        ).forEach { (phrase, start) ->
            assertEquals(Said.Clear(Hours(LocalTime.parse(start))), hours(phrase), phrase)
        }
        assertEquals(Said.Unclear, hours("o 3 osoby"))
    }

    @Test
    fun `repetitions are told from single days`() {
        listOf(
            "co piątek", "w każdy piątek", "co tydzień", "codziennie", "co dwa tygodnie", "co drugi dzień", "co środę",
            "każdego dnia", "raz w tygodniu", "w poniedziałki", "w każdą niedzielę", "co miesiąc",
        ).forEach { assertEquals(Repetition.OTHER, readTime(wordsOf(it)).time.repetition, it) }
        listOf("co roku", "corocznie").forEach {
            assertEquals(Repetition.YEARLY, readTime(wordsOf(it)).time.repetition, it)
        }
        listOf("w piątek", "co kupić", "w niedzielę").forEach {
            assertEquals(null, readTime(wordsOf(it)).time.repetition, it)
        }
    }

    @Test
    fun `number words above fifty`() {
        val tens = listOf("sześćdziesiąt" to 60, "siedemdziesiąt" to 70, "osiemdziesiąt" to 80, "dziewięćdziesiąt" to 90)
        val hundreds = listOf(
            "sto", "dwieście", "trzysta", "czterysta", "pięćset", "sześćset", "siedemset", "osiemset", "dziewięćset",
        ).mapIndexed { index, word -> word to 100 * (index + 1) }
        val more = listOf("sto dwadzieścia pięć" to 125, "dziewięćset dziewięćdziesiąt dziewięć" to 999, "sto jeden" to 101)
        (tens + hundreds + more).forEach { (word, number) ->
            assertEquals(number, cardinalAt(wordsOf(word), 0)?.value, word)
            // As the calendar reads them.
            val read = readTime(wordsOf("za $word minut"))
            assertEquals(listOf(SpokenDuration(minutes = number)), read.time.fromNow, word)
            assertEquals(emptyList(), read.others, word)
            assertEquals(Said.Clear(today.plusDays(number.toLong())), day("za $word dni"), word)
        }
    }

    @Test
    fun `durations`() {
        mapOf(
            "pół godziny" to SpokenDuration(minutes = 30), "kwadrans" to SpokenDuration(minutes = 15),
            "godzinę" to SpokenDuration(minutes = 60), "półtorej godziny" to SpokenDuration(minutes = 90),
            "dwie godziny" to SpokenDuration(minutes = 120), "15 minut" to SpokenDuration(minutes = 15),
            "czterdzieści pięć minut" to SpokenDuration(minutes = 45), "dzień" to SpokenDuration(days = 1),
            "trzy dni" to SpokenDuration(days = 3), "tydzień" to SpokenDuration(days = 7),
        ).forEach { (phrase, duration) -> assertEquals(duration, durationAt(wordsOf(phrase), 0)?.value, phrase) }
        listOf("", "zero minut", "dwie", "osoby").forEach { assertEquals(null, durationAt(wordsOf(it), 0), it) }
    }
}
