package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.PlaybackAction
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BareMusicTest {
    @Test
    fun `a phrase that may be a bare name of music keeps it as spoken`() {
        mapOf(
            "Kuba Badach Jazzy Christmas" to "Kuba Badach Jazzy Christmas",
            "Kuba Badach, Jazzy Christmas." to "Kuba Badach, Jazzy Christmas",
            "Hej sokoły" to "Hej sokoły",
            "Nie pytaj mnie" to "Nie pytaj mnie",
            "Dalej niż na wyspy" to "Dalej niż na wyspy",
            "Mi Gente" to "Mi Gente",
            "Trochę słońca" to "Trochę słońca",
            "Dużo miłości" to "Dużo miłości",
            "Odrobinę szczęścia" to "Odrobinę szczęścia",
            "Nieco dalej" to "Nieco dalej",
            "Daj mi tę noc" to "Daj mi tę noc",
            "Mów do mnie jeszcze" to "Mów do mnie jeszcze",
            "Zrób to" to "Zrób to",
            "Do Ani" to "Do Ani",
            "Jeden dwa trzy cztery pięć sześć siedem osiem" to "Jeden dwa trzy cztery pięć sześć siedem osiem",
            // Only whole words count.
            "Jakub" to "Jakub",
            // Words for a title are dropped, others may belong to the name.
            "Proszę, album GTA 6, dziękuję" to "GTA 6",
            "Płyta Nowy Świat" to "Nowy Świat",
            "piosenka Małomiasteczkowy" to "Małomiasteczkowy",
            "utwór Hej" to null,
            "Muzyka Końca Lata" to "Muzyka Końca Lata",
            "zespół Kult" to "zespół Kult",
        ).forEach { (phrase, name) ->
            assertEquals(NotUnderstood, interpret(phrase), phrase)
            assertEquals(name, bareMusicName(phrase), phrase)
        }
    }

    @Test
    fun `an infinitive is no part of the name`() {
        mapOf(
            "posłuchać Kultu" to "Kultu",
            "możesz puścić Kult" to "Kult",
            "Możesz mi puścić zespół Kult, proszę?" to "Kult",
            "proszę mi zagrać Kult" to "Kult",
            "Chciałbym odtworzyć album GTA 6" to "GTA 6",
            "włączyć płytę Nowy Świat" to "Nowy Świat",
        ).forEach { (phrase, name) ->
            assertEquals(NotUnderstood, interpret(phrase), phrase)
            assertEquals(name, bareMusicName(phrase), phrase)
        }
        listOf(
            "zagrać", "posłuchać muzyki", "nie puścić Kultu", "włączyć Spotify", "zadzwonić do Karoli",
            "oddzwonić do Karoli",
            "możesz zadzwonić do Karoli", "proszę mnie połączyć z Karolą", "otworzyć Spotify", "dodać mleko",
            "ustawić minutnik", "nastawić zegar", "odliczyć kwadrans", "obudzić mnie", "budzić mnie", "wyłączyć światło",
            "usunąć zadanie", "skasować wiadomość", "odwołać wizytę", "anulować zamówienie",
        ).forEach { assertNull(bareMusicName(it), it) }
    }

    @Test
    fun `new phone-control openings and infinitives are no bare name`() {
        (VOLUME_VERBS + FLASHLIGHT_VERBS + DO_NOT_DISTURB_VERBS).forEach {
            val leadsIn = it in setOf("duzo", "troche", "odrobine", "nieco", "daj", "zrob", "mow", "mowcie", "mowisz")
            val phrase = if (leadsIn) "$it ciszej" else "$it coś"
            assertNull(bareMusicName(phrase), phrase)
        }
        listOf("przestawić", "obniżyć", "podnieść", "mówić", "wyłączać", "zdjąć", "zdejmować").forEach {
            assertNull(bareMusicName(it), it)
            assertNull(bareMusicName("możesz $it coś"), it)
        }
        listOf(
            "Możesz usunąć tryb nie przeszkadzać?",
            "Możesz skasować nie przeszkadzać?",
            "Możesz odwołać tryb nie przeszkadzać?",
            "Możesz anulować nie przeszkadzać?",
            "Możesz zdjąć tryb nie przeszkadzać?",
        ).forEach { assertNull(bareMusicName(it), it) }
    }

    @Test
    fun `question openings after a music word are no bare name`() {
        listOf("co", "czego", "jaki", "jaka", "jakie").forEach { opening ->
            assertNull(bareMusicName("Muzyka $opening Kult"), opening)
        }
    }

    @Test
    fun `what begins like a command or a question, is too long or holds no name is no bare name`() {
        listOf(
            "", "...", "Proszę", "Hej", "Nie", "muzyka", "proszę muzykę", "rozdział", "zespół", "Anuluj", "Anuluj to",
            "Jeden dwa trzy cztery pięć sześć siedem osiem dziewięć",
            "Zadzwoń", "Hej, zadzwoń Karola", "Połącz z Karolą", "Otwórz", "Uruchom", "Odpal", "Nawiguj", "Jedź prosto",
            "Oddzwoń", "Kto dzwonił", "Kto do mnie dzwonił",
            "Dodaj mleko", "Zapisz to", "Przypomnij mi jutro o lekach", "przypominać o lekach", "Zagraj", "Posłuchajmy", "Chcę Kult",
            "Zatrzymaj nawigację", "Następny przystanek", "Pauza na chwilę", "Nie graj Robbie Williams",
            "Dużo ciszej", "Trochę ciszej", "Trochę głośniej",
            "Daj radio głośniej", "Zrób muzykę na pół", "Mów do mnie ciszej", "Daj głośność na połowę",
            "Zmien głośność na 50 procent", "Zgaś latarkę", "Zdejmij tryb nie przeszkadzać",
            "muzykę włącz", "Album proszę puść", "halo, zadzwoń Karola", "dalej graj",
            "Co słychać", "Jak zapomnieć", "Kiedy mam dentystę?", "Ile to kosztuje", "Czy pada", "Gdzie jestem",
            "Kto to", "Dlaczego", "Hej, jaka jest stolica Australii",
            "Co gra?", "Co teraz gra?", "Co to za utwór?", "Co to za piosenka?", "Co to za muzyka?",
            "Jaki to utwór?", "Czego słucham?", "Kto to śpiewa?", "Kto to gra?", "Kto to jest za wykonawca?",
            "O której zachodzi słońce", "Nie, jaka jest pogoda", "Do kiedy otwarte", "nie, o której zachodzi słońce",
            "tak", "dalej", "żaden", "halo", "koniec", "cicho", "dobra", "no tak, dobrze", "Halo halo", "zgadza się",
        ).forEach { assertNull(bareMusicName(it), it) }
    }

    /** A new Story that forgets [COMMAND_OPENINGS] fails here, if its verbs are in a set called "..._VERBS". */
    @Test
    fun `every set of verbs that begins a command is known`() {
        val packageName = Command::class.java.packageName
        val folder = File(Command::class.java.protectionDomain.codeSource.location.toURI())
            .resolve(packageName.replace('.', '/'))
        // What only follows or answers something else begins no command.
        val others = setOf("AGREEING_VERBS", "FORBIDDEN_VERBS", "BEFORE_VERBS")
        val verbs = folder.listFiles().orEmpty().filter { it.name.endsWith("Kt.class") }
            .flatMap { Class.forName("$packageName.${it.name.removeSuffix(".class")}").declaredFields.toList() }
            .filter { it.name.endsWith("_VERBS") && it.name !in others }
            .associate { field -> field.name to (field.apply { isAccessible = true }.get(null) as Set<*>) }
        val known = setOf(
            "NAVIGATION_VERBS", "CALLING_VERBS", "CALL_BACK_VERBS", "MUSIC_VERBS", "OPENING_VERBS", "APP_VERBS",
            "ADDING_VERBS", "MESSAGE_VERBS", "REPLY_VERBS",
            "TIMER_VERBS", "CANCELLING_VERBS", "WAKING_VERBS", "COUNTING_VERBS",
        )
        assertTrue(verbs.keys.containsAll(known), "found ${verbs.keys}")
        verbs.forEach { (name, words) -> assertEquals(emptySet(), words - COMMAND_OPENINGS, name) }
    }

    @Test
    fun `no kind of Command begins like a bare name`() {
        val examples = listOf(
            "Prowadź do domu", "Pauza", "Zagraj Kult", "Chcę posłuchać Kultu", "Zadzwoń do Karoli",
            "Co mam w powiadomieniach?", "Przeczytaj powiadomienie", "Przeczytaj ostatnią wiadomość",
            "Co przyszło?", "Jakie mam powiadomienia?", "Sprawdź powiadomienia", "Przeczytaj wiadomość",
            "Oddzwoń", "Wyślij SMS do Karoli", "Napisz do Karoli na WhatsAppie", "Odpisz Karoli",
            "Połącz mnie z Karolą", "Otwórz Spotify", "Dodaj dentystę jutro", "Co mam jutro",
            "Ustaw minutnik na 10 minut", "Minutnik 10 minut", "Odlicz 10 minut", "Obudź mnie o siódmej", "Budzik na 17",
            "Wyłącz budzik", "Przypomnij mi jutro o lekach", "Ustaw przypomnienie na jutro",
            "Która godzina", "Jaki dziś dzień", "Jaki dzień tygodnia będzie 3 stycznia", "Ile mam baterii",
            "Ile to 2 dodać 3", "Ile to 5 mil w kilometrach", "Ciszej", "Włącz latarkę", "Włącz nie przeszkadzać",
            "Co gra?", "Co potrafisz?", "Pomoc", "Pomóż mi", "W czym możesz pomóc?", "Co umiesz?",
        )
        // A new kind of Command needs an example.
        val kinds = Command::class.java.declaredClasses.filter { Command::class.java.isAssignableFrom(it) }.toSet()
        assertEquals(kinds, examples.map { interpret(it).javaClass }.toSet())
        PlaybackAction.entries.forEach { assertTrue(it in PLAYBACK_PHRASES.values) }
        // "W" alone often opens a title, so only "w czym" counts as the start of a Command.
        (examples + PLAYBACK_PHRASES.keys).filterNot { it.startsWith("W czym") }.forEach {
            assertNull(bareMusicName("${it.substringBefore(' ')} Kult"), it)
        }
        assertNull(bareMusicName("W czym Kult"))
        assertEquals("W stronę słońca", bareMusicName("W stronę słońca"))
    }

    private fun answer(phrase: String, name: String = "Kuba Badach Jazzy Christmas") = musicAnswer(phrase, name)

    @Test
    fun `yes in many words, a verb without a name, and the name itself agree`() {
        listOf(
            "Tak", "tak, tak", "Tak, proszę", "no tak", "Jasne", "dobrze", "No dobra", "OK", "pewnie", "Zgadza się.",
            "Zagraj", "zagraj to", "puść mi to", "włącz to", "Odpal", "Odtwarzaj", "Zagraj tę płytę", "Tak, zagraj",
            "Tak, włącz tę płytę", "Dobra, puść to, proszę", "Chcę tego posłuchać", "możesz zagrać",
            "Kuba Badach Jazzy Christmas", "tak, kuba badach, jazzy christmas.", "Kuba Badach Jazzy Christmas, tak",
            "Album Kuba Badach Jazzy Christmas",
        ).forEach { assertEquals(MusicAnswer.Yes, answer(it), it) }
        assertEquals(MusicAnswer.Yes, answer("Nie pytaj mnie", "Nie pytaj mnie"))
    }

    @Test
    fun `nothing else agrees`() {
        listOf(
            "", "Proszę", "to", "no", "muzykę", "Kuba Badach", "Tak, ale nie to", "Robbie Williams", "Tak, Robbie Williams",
            "Zadzwoń",
        ).forEach { assertEquals(MusicAnswer.Unclear, answer(it), it) }
    }

    @Test
    fun `a no plays nothing, and anuluj cancels`() {
        listOf(
            "Nie", "nie, dziękuję", "no nie", "Nie graj Niemena", "nie, nie graj", "Nie, nie graj Niemena",
            "nie puszczaj Kultu", "nie chcę posłuchać Kultu", "nie zagraj tego", "Nie, zagraj to", "Nie, włącz to",
            "nie, odtwarzaj", "nie zgadza się", "Nie, Robbie Williams", "Żaden",
        ).forEach { assertEquals(MusicAnswer.No, answer(it), it) }
        listOf("Anuluj", "anuluj to, proszę", "Nie, anuluj").forEach { assertEquals(MusicAnswer.Cancel, answer(it), it) }
    }

    @Test
    fun `an alarm that was refused is not set, and one that was not is`() {
        listOf(
            "Nie budź mnie o siódmej", "nie budź mnie o siódmej rano", "nie obudź mnie o siódmej",
            "Nie, nie budź mnie o siódmej", "Tak, nie budź mnie o siódmej", "nie możesz mnie obudzić o siódmej",
        ).forEach { assertEquals(MusicAnswer.No, answer(it), it) }
        listOf("Nie, obudź mnie o siedemnastej", "obudź mnie o siedemnastej", "Nie, możesz mnie obudzić o siedemnastej")
            .forEach { assertEquals(MusicAnswer.Instead(interpret("Budzik na siedemnastą") as Command), answer(it), it) }
    }

    @Test
    fun `an almost right call as the answer is told from a no and from a yes`() {
        val call = Command.Call("do", "Kasi")
        listOf("Zadzwonię do Kasi", "Tak, zadzwonię do Kasi", "za dzwon do Kasi").forEach {
            assertEquals(MusicAnswer.Perhaps(call, MusicAnswer.Unclear), answer(it), it)
        }
        listOf("Nie, zadzwonię do Kasi", "nie, nie, za dzwon do Kasi", "Nie, proszę, zadzwoniła do Kasi").forEach {
            assertEquals(MusicAnswer.Perhaps(call, MusicAnswer.No), answer(it), it)
        }
        listOf("Nie dzwonię do Kasi", "Nie, nie dzwonię do Kasi", "nie zadzwonię do Kasi", "nie dzwoń do Kasi")
            .forEach { assertEquals(MusicAnswer.No, answer(it), it) }
        // The name itself is a clear yes.
        assertEquals(MusicAnswer.Yes, answer("Zadzwonię do Kasi", "Zadzwonię do Kasi"))
        assertEquals(MusicAnswer.Instead(call), answer("Nie, zadzwoń do Kasi"))
    }

    @Test
    fun `another command is meant instead, also after yes or no`() {
        val niemen = Command.PlayMusic("Niemena")
        mapOf(
            "zagraj Niemena" to niemen,
            "Tak, zagraj Niemena" to niemen,
            "Nie, zagraj Niemena" to niemen,
            "nie zagraj Niemena" to niemen,
            "Nie, proszę, graj Niemena" to niemen,
            "Nie, nie, puść Niemena" to niemen,
            "Zagraj Hej" to Command.PlayMusic("Hej"),
            "nie, zadzwoń do Karoli" to Command.Call("do", "Karoli"),
            "Nie, pauza" to Command.Playback(PlaybackAction.PAUSE),
            "Zagraj dalej" to Command.Playback(PlaybackAction.RESUME),
            "Włącz Spotify" to Command.OpenApp("Spotify"),
        ).forEach { (phrase, command) -> assertEquals(MusicAnswer.Instead(command), answer(phrase), phrase) }
    }

    @Test
    fun `only a word or a verb for music mentions it`() {
        listOf(
            "Album GTA 6", "Zespół Kult", "Muzyka Końca Lata", "Możesz puścić Kult", "Chcę włączyć album GTA 6",
        ).forEach { assertTrue(mentionsMusic(it), it) }
        listOf(
            "", "Kult", "Kuba Badach Jazzy Christmas", "Wymiąć latarkę", "Daj mi tę noc", "Zadzwonię do lasu",
            "Zamknij Spotify", "Chcę włączyć latarkę",
        ).forEach { assertFalse(mentionsMusic(it), it) }
    }
}
