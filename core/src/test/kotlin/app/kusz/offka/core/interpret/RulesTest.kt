package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.PlaybackAction
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RulesTest {
    private fun place(preposition: String, name: String) = Command.Navigate(Destination.Place(preposition, name))
    private val home = Command.Navigate(Destination.Home)

    @Test
    fun `navigation phrases`() {
        mapOf(
            // Reference phrases.
            "Prowadź do domu" to home,
            "Nawiguj do Krakowa" to place("do", "Krakowa"),
            // Case, diacritics, punctuation and polite forms.
            "prowadz do domu" to home,
            "PROWADŹ DO DOMU!" to home,
            "Proszę, nawiguj mnie do domu" to home,
            "Jedź do domu." to home,
            "Jedź, proszę cię, do domu, dziękuję." to home,
            "Hej, zawieź nas teraz do domu, proszę" to home,
            "Zawieź mnie pod dom" to home,
            "  Prowadź   do   domu  " to home,
            "nawiguj do krakowa" to place("do", "krakowa"),
            "Poprowadź na lotnisko" to place("na", "lotnisko"),
            "Jedźmy nad morze" to place("nad", "morze"),
            // The destination stays as spoken.
            "Nawiguj do Bielska-Białej, proszę." to place("do", "Bielska-Białej"),
            "Prowadź Do Świętej Lipki." to place("do", "Świętej Lipki"),
            "Prowadź na ulicę 3 Maja 5/7" to place("na", "ulicę 3 Maja 5/7"),
            "Prowadź na ul. Długą 5" to place("na", "ul. Długą 5"),
            // Home only when it is the whole destination.
            "Prowadź do domu Karoli" to place("do", "domu Karoli"),
            "Prowadź do domu kultury" to place("do", "domu kultury"),
            "Nawiguj do Domu Towarowego" to place("do", "Domu Towarowego"),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
    }

    @Test
    fun `letters followed by separate marks count as the same letters`() {
        assertEquals(home, interpret(Normalizer.normalize("Prowadź do domu", Normalizer.Form.NFD)))
        val name = Normalizer.normalize("Łodzi Widzewó", Normalizer.Form.NFD)
        assertEquals(place("do", name), interpret("Nawiguj do $name."))
    }

    @Test
    fun `playback phrases, with or without polite words and a word for what is playing`() {
        val phrases = mapOf(
            PlaybackAction.PAUSE to listOf(
                "pauza", "Pausa.", "zapauzuj", "wstrzymaj", "zatrzymaj", "stop", "Stop!", "Zatrzymaj muzykę.",
                "Hej, zapauzuj, proszę cię", "Proszę, wstrzymaj teraz utwór, dziękuję", "Muzyka stop",
                "Zatrzymaj odtwarzanie", "wstrzymaj odtwarzanie",
            ),
            PlaybackAction.RESUME to listOf(
                "wznów", "WZNOW", "graj dalej", "odtwarzaj dalej",
                "Graj dalej muzykę", "Graj muzykę dalej", "Wznów rozdział, proszę",
                "Wznów odtwarzanie",
            ),
            PlaybackAction.NEXT to listOf(
                "następny", "następna", "następne", "Następny utwór", "Następną piosenkę proszę", "Następny rozdział",
            ),
            PlaybackAction.PREVIOUS to listOf(
                "poprzedni", "poprzednia", "poprzednie", "Poprzedni rozdział", "Poprzednią piosenkę", "poprzednie utwory",
            ),
        )
        phrases.forEach { (action, spoken) ->
            spoken.forEach { assertEquals(Command.Playback(action), interpret(it), it) }
        }
    }

    @Test
    fun `any other word keeps a playback phrase from being understood`() {
        listOf(
            "muzyka", "proszę muzykę", "graj", "dalej", "dalej graj", "nie zatrzymuj",
            "zatrzymaj się", "zatrzymaj nawigację", "nie wstrzymaj", "stop stop", "następny proszę przystanek",
            "następny album", "następny utwór piosenka", "poprzedni następny", "pauza na chwilę", "wznów nawigację",
            "zatrzymaj muzykę za godzinę", "następnego",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `requested music keeps the name as spoken`() {
        mapOf(
            // Reference phrases.
            "Uruchom muzykę: Robbie Williams" to "Robbie Williams",
            "Zagraj Kuba Badach, Jazzy Christmas" to "Kuba Badach, Jazzy Christmas",
            // Every verb, music words, case, diacritics, punctuation and polite words.
            "Graj Dawida Podsiadłę." to "Dawida Podsiadłę",
            "PUŚĆ zespół Kult!" to "Kult",
            "pusc plyte Nowy Świat" to "Nowy Świat",
            "Odtwórz utwór „Małomiasteczkowy”" to "Małomiasteczkowy",
            "Włącz piosenki zespołu Myslovitz" to "Myslovitz",
            "Hej, proszę, zagraj teraz album, proszę cię, Kid A, dziękuję." to "Kid A",
            // Such words inside the name belong to it.
            "Zagraj Kult album Tata" to "Kult album Tata",
            "Zagraj AC/DC, T.N.T." to "AC/DC, T.N.T",
            "Zagraj zespół Hej" to "Hej",
            "Zagraj następny album" to "następny album",
            // "mi" and "nam" only right after the verb.
            "Puść mi Queen" to "Queen",
            "Zagraj nam, proszę, zespół Kult" to "Kult",
            "Puść, proszę, mi Queen" to "Queen",
            "Włącz mi piosenkę Mi Gente" to "Mi Gente",
            "Zagraj utwór Mi Gente" to "Mi Gente",
        ).forEach { (phrase, name) -> assertEquals(Command.PlayMusic(name), interpret(phrase), phrase) }
    }

    @Test
    fun `every other verb for music means the same as zagraj`() {
        listOf(
            "odtwarzaj", "odtwórz", "puszczaj", "puść", "zapuść", "posłuchajmy", "posłucham", "posłuchałbym",
            "posłuchałabym", "chcę posłuchać", "chciałbym posłuchać", "chciałabym posłuchać",
            "Hej, chciałbym teraz, proszę, posłuchać",
        ).forEach {
            assertEquals(Command.PlayMusic("GTA 6"), interpret("$it album GTA 6"), it)
            assertEquals(Command.PlayMusic("Kult"), interpret("$it Kult, proszę"), it)
            assertEquals(Command.Playback(PlaybackAction.RESUME), interpret("$it muzykę"), it)
            assertEquals(Command.Playback(PlaybackAction.RESUME), interpret("$it dalej"), it)
            assertEquals(Command.Playback(PlaybackAction.NEXT), interpret("$it następny utwór"), it)
        }
        listOf("Puszczaj", "Zapuść", "Posłuchajmy", "Chcę posłuchać", "Chcę Kult", "Chciałbym", "Posłuchać Kultu")
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
        listOf("Odtwarzaj", "odtwarzaj, proszę", "Odtwarzaj rozdział")
            .forEach { assertEquals(Command.Playback(PlaybackAction.RESUME), interpret(it), it) }
    }

    @Test
    fun `odpal and włączaj are about music only with a music word`() {
        listOf("Odpal", "Włączaj").forEach {
            assertEquals(Command.PlayMusic("GTA 6"), interpret("$it album GTA 6"), it)
            assertEquals(Command.Playback(PlaybackAction.RESUME), interpret("$it muzykę"), it)
            assertEquals(Command.OpenApp("Spotify"), interpret("$it Spotify"), it)
            assertEquals(NotUnderstood, interpret(it), it)
            assertEquals(NotUnderstood, interpret("$it następny"), it)
        }
    }

    @Test
    fun `a verb with a music word but without a name resumes`() {
        listOf(
            "Puść mi muzykę", "Włącz nam muzykę",
            "Zagraj muzykę", "Włącz muzykę", "uruchom muzykę", "Puść, proszę, piosenkę", "graj muzykę",
            "odtwórz album", "Zagraj utwory zespołu, dziękuję",
        ).forEach { assertEquals(Command.Playback(PlaybackAction.RESUME), interpret(it), it) }
    }

    @Test
    fun `a verb with dalej or only words for what is playing resumes`() {
        listOf(
            "Zagraj dalej", "Puść dalej", "Odtwórz dalej", "Puść muzykę dalej", "Zagraj dalej rozdział, proszę",
            "Włącz muzykę dalej", "Uruchom dalej muzykę",
            "Odtwórz rozdział", "Puść odtwarzanie", "Zagraj, proszę, rozdział, dziękuję",
        ).forEach { assertEquals(Command.Playback(PlaybackAction.RESUME), interpret(it), it) }
        mapOf(
            "Zagraj Dalej niż na wyspy" to "Dalej niż na wyspy",
            "Odtwórz rozdział piąty" to "rozdział piąty",
        ).forEach { (phrase, name) -> assertEquals(Command.PlayMusic(name), interpret(phrase), phrase) }
    }

    @Test
    fun `a verb asking for the next or previous one skips`() {
        listOf("Zagraj następny utwór", "puść następną", "Włącz następną piosenkę, proszę")
            .forEach { assertEquals(Command.Playback(PlaybackAction.NEXT), interpret(it), it) }
        assertEquals(Command.Playback(PlaybackAction.PREVIOUS), interpret("Zagraj poprzednią piosenkę"))
    }

    @Test
    fun `music needs a verb, and one that also opens apps needs a music word`() {
        listOf(
            "Zagraj", "Puść, proszę", "Zagraj proszę teraz", "Włącz",
            "Włącz następny", "Puść mi", "Włącz dalej", "Włącz rozdział", "Uruchom odtwarzanie", "Włącz mi, proszę", "Włącz Spotify muzykę", "Robbie Williams", "muzyka Robbie Williams",
            "Nie graj Robbie Williams", "zagraj!!!",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `calls keep the name as spoken`() {
        mapOf(
            "Zadzwoń do Karoli" to Command.Call("do", "Karoli"),
            "dzwoń do karoli" to Command.Call("do", "karoli"),
            "ZATELEFONUJ DO MAMY!" to Command.Call("do", "MAMY"),
            "Połącz mnie z Karolą Nowak." to Command.Call("z", "Karolą Nowak"),
            "Polacz nas ze Stefanem" to Command.Call("ze", "Stefanem"),
            "Hej, proszę, zadzwoń teraz do Jana Nowaka-Kowalskiego, dziękuję" to
                Command.Call("do", "Jana Nowaka-Kowalskiego"),
            "Połącz mnie, proszę, z mamą" to Command.Call("z", "mamą"),
            "Zadzwoń do domu" to Command.Call("do", "domu"),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
        listOf(
            "Zadzwoń", "Zadzwoń do", "Zadzwoń, proszę", "Zadzwoń do, proszę", "Zadzwoń Karola", "Zadzwoń na 112",
            "Połącz mnie", "Połącz mnie do Karoli", "Połącz z Karolą", "Zadzwoń z Karolą", "Nie dzwoń do Karoli",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
        assertFalse("Karoli" in interpret("Zadzwoń do Karoli").toString())
    }

    @Test
    fun `calling back and asking who called keep the name as spoken`() {
        mapOf(
            "Oddzwoń" to Command.CallBack(),
            "oddzwon" to Command.CallBack(),
            "Proszę, oddzwoń!" to Command.CallBack(),
            "Hej, oddzwoń teraz, dziękuję" to Command.CallBack(),
            // As the Pixel writes it down.
            "Odzwoń." to Command.CallBack(),
            "Ogdzwoń!" to Command.CallBack(),
            "Od dzwoń" to Command.CallBack(),
            "Oddwoń." to Command.CallBack(),
            "Oddzwój do niego." to Command.CallBack(),
            "Oddzwonię do Karoli" to Command.CallBack("Karoli"),
            "Otdzwoń, proszę" to Command.CallBack(),
            "Oddzwonię" to Command.CallBack(),
            "Odzwonić" to Command.CallBack(),
            "Odzwoń do niego." to Command.CallBack(),
            "Oddzwoń do niej, proszę" to Command.CallBack(),
            "Odzwoń do Karoli" to Command.CallBack("Karoli"),
            "Od dzwoń do Karoli" to Command.CallBack("Karoli"),
            "Kto dzwonił" to Command.CallBack(),
            "Kto dzwonił?" to Command.CallBack(),
            "Kto do mnie dzwonił?" to Command.CallBack(),
            "Proszę, kto teraz dzwonił do mnie, dziękuję?" to Command.CallBack(),
            "Oddzwoń do Karoli" to Command.CallBack("Karoli"),
            "Proszę, oddzwoń do Karoli Nowak, dziękuję" to Command.CallBack("Karoli Nowak"),
            "Oddzwoń proszę do Jana Nowaka-Kowalskiego" to Command.CallBack("Jana Nowaka-Kowalskiego"),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
        listOf(
            "Oddzwoń do", "Oddzwoń do, proszę", "Oddzwoń Karola", "Oddzwoń na 112", "Oddzwoń z Karolą",
            "Nie oddzwoń", "Nie odzwoń", "Dzwoń", "Dzwon", "Osłoń", "Odsłoń", "Odwołaj", "Odnów", "Kto", "Kto dzwonił do", "Kto do mnie", "Kto telefonował",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
        assertFalse("Karoli" in interpret("Oddzwoń do Karoli").toString())
    }

    @Test
    fun `a beginning that is almost that of a call is told from any other`() {
        listOf(
            "Zadzwonię do Kasi", "Za dzwon do Kasi", "Zadzwonił do Kasi", "za dzwoń do Kasi", "Zadzwonić do Kasi",
            "Zadzwoni do Kasi", "Zadz won do Kasi", "Zadwoń do Kasi", "Dzwonię do Kasi", "Zatelefonuję do Kasi",
            "Hej, zadzwonię teraz do Kasi, proszę.", "Za dzwonię, proszę, do Kasi",
            "Zadzwoniła do Kasi", "Dzwoniła do Kasi", "Zadzwońcie do Kasi", "Zadzwonisz do Kasi", "Zadzwonimy do Kasi",
            "Dzwonisz do Kasi", "Dzwonił do Kasi", "Dzwonią do Kasi", "Zadzwoniłem do Kasi", "Zadzwoniłabym do Kasi",
            "Zadzwonicie do Kasi", "Zadzwońmy do Kasi", "Zatelefonował do Kasi", "Zatelefonowała do Kasi",
            "Zatelefonować do Kasi", "Zatelefonujcie do Kasi", "Telefonuję do Kasi", "Za dzwoniła do Kasi",
        ).forEach {
            assertEquals(NotUnderstood, interpret(it), it)
            assertEquals(Command.Call("do", "Kasi"), almostCall(it), it)
        }
        listOf(
            "", "Dzwonek do drzwi", "Dzwony do nieba", "Zadzwonię", "Zadzwonię do", "Zadzwonię do, proszę",
            "Zadzwonię Kasi", "Zadzwonię z Kasią", "Nie dzwoń do Kasi", "Nie dzwonię do Kasi", "Nie zadzwonię do Kasi",
            "Nie zadzwoniła do Kasi", "Nie za dzwon do Kasi", "Dzwonki do drzwi", "Dzwonnik do wieży", "Telefon do Kasi",
            "Do Kasi", "Zanim do Kasi", "Za drzwi do Kasi", "Zadanie do Kasi", "Zaproszenie do tańca", "Schody do nieba",
            "Zawiozę do Kasi", "Napisz do Kasi", "Jadę do Kasi", "Zdążyć do domu", "Dodaj do listy", "Zagrać do Kasi",
        ).forEach { assertEquals(null, almostCall(it), it) }
    }

    @Test
    fun `apps are asked for by name, as spoken`() {
        mapOf(
            "Otwórz Audiobookshelf" to "Audiobookshelf",
            "otworz audiobookshelf" to "audiobookshelf",
            "Włącz Audiobookshelf" to "Audiobookshelf",
            "URUCHOM SPOTIFY!" to "SPOTIFY",
            "Otwórz aplikację Mapy offline." to "Mapy offline",
            "Hej, proszę, otwórz mi teraz aplikację, proszę cię, Archive Tune, dziękuję" to "Archive Tune",
            // Words for music in a name: "otwórz" is never about music, nor is "aplikację".
            "Otwórz Muzykę" to "Muzykę",
            "Włącz aplikację Muzyka" to "Muzyka",
            "Uruchom YouTube Music" to "YouTube Music",
            "Otwórz OFFKA" to "OFFKA",
            // Every word for an app.
            "Otwórz aplikacja Zegar" to "Zegar",
            "Uruchom apkę Zegar" to "Zegar",
            "Otwórz apka Zegar" to "Zegar",
            "Włącz aplikacji Muzyka" to "Muzyka",
            // "Mi" that is not right before the name is no part of it.
            "Otwórz mi aplikację Home" to "Home",
            "Otwórz mi, proszę, Home" to "Home",
            "Otwórz aplikację Mi Home" to "Mi Home",
        ).forEach { (phrase, name) -> assertEquals(Command.OpenApp(name), interpret(phrase), phrase) }
        mapOf(
            "Włącz mi Spotify" to Command.OpenApp("Spotify", "mi Spotify"),
            "Otwórz Mi Home, proszę" to Command.OpenApp("Home", "Mi Home"),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
        listOf(
            "Otwórz apkę", "Otwórz", "Otwórz, proszę", "Otwórz mi", "Otwórz aplikację", "Włącz aplikację, proszę", "aplikacja Spotify",
            "Nie otwieraj Spotify", "Nie, otwórz Spotify", "Zamknij Spotify",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
        assertFalse("Spotify" in interpret("Otwórz Spotify").toString())
    }

    @Test
    fun `everything else is not understood`() {
        listOf(
            "", "...", "Proszę", "Nawiguj", "Prowadź do", "Prowadź do, proszę", "Prowadź mnie", "do domu", "dom",
            "Nie prowadź do domu", "Jedź w prawo", "Jedź prosto", "Prowadź Karolę do domu",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `questions about what is playing and who sings`() {
        mapOf(
            "Co gra?" to Command.AskPlaying(),
            "co teraz gra?" to Command.AskPlaying(),
            "Co to za utwór?" to Command.AskPlaying(),
            "co to za piosenka?" to Command.AskPlaying(),
            "co to za muzyka?" to Command.AskPlaying(),
            "Jaki to utwór?" to Command.AskPlaying(),
            "Jaka to piosenka?" to Command.AskPlaying(),
            "Czego słucham?" to Command.AskPlaying(),
            // Polite words, case, punctuation and missing diacritics.
            "Proszę, co gra, teraz?" to Command.AskPlaying(),
            "HEJ, KTO TO ŚPIEWA?!" to Command.AskPlaying(artistOnly = true),
            "Kto to gra?" to Command.AskPlaying(artistOnly = true),
            "Kto to jest za wykonawcą?" to Command.AskPlaying(artistOnly = true),
            "Kto to jest wykonawca?" to Command.AskPlaying(artistOnly = true),
            "czego slucham" to Command.AskPlaying(),
            "prosze co to za piosenke" to Command.AskPlaying(),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
        listOf(
            "Co grało?", "Co to za album?", "Co to za?", "Jaki to album?", "Kto to?", "Kto śpiewa?",
            "Kto to jest?", "Kto telefonował", "Co słychać", "Co gra na gitarze?", "Kto to gra na gitarze?",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `questions about what is playing keep the phrases of playback and requested music`() {
        mapOf(
            "Graj dalej" to Command.Playback(PlaybackAction.RESUME),
            "Zagraj Co mi panie dasz" to Command.PlayMusic("Co mi panie dasz"),
            "Zagraj utwór" to Command.Playback(PlaybackAction.RESUME),
            "Następny utwór" to Command.Playback(PlaybackAction.NEXT),
            "Zatrzymaj muzykę" to Command.Playback(PlaybackAction.PAUSE),
            "Kto dzwonił?" to Command.CallBack(),
        ).forEach { (phrase, expected) -> assertEquals(expected, interpret(phrase), phrase) }
    }

    @Test
    fun `printing a Command does not reveal the destination or the music`() {
        assertFalse("Krakowa" in interpret("Nawiguj do Krakowa").toString())
        assertFalse("Kult" in interpret("Zagraj Kult").toString())
    }
}
