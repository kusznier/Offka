package app.kusz.offka.core.turn

import app.kusz.offka.core.options.Options

/** A kind of Commands, as named aloud and with one example for the screen. */
enum class Capability(val spoken: String, val example: String) {
    NAVIGATION("prowadzić do domu", "Nawigacja: „Prowadź do domu”"),
    MUSIC("puszczać muzykę", "Muzyka: „Zagraj muzykę Dawida Podsiadło”"),
    CALLS("dzwonić", "Połączenia: „Zadzwoń do Karoli”"),
    CALLS_AND_CALLBACK("dzwonić i oddzwaniać", "Połączenia: „Zadzwoń do Karoli”, „Oddzwoń”"),
    CALLBACK("oddzwaniać", "Oddzwanianie: „Oddzwoń”"),
    CLOCK_AND_REMINDERS(
        "ustawiać minutniki, budziki i przypomnienia",
        "Minutniki, budziki, przypomnienia: „Przypomnij mi jutro o 8 o lekach”",
    ),
    CLOCK("ustawiać minutniki i budziki", "Minutniki i budziki: „Ustaw minutnik na 10 minut”"),
    MESSAGES("wysyłać wiadomości", "Wiadomości: „Napisz SMS do Karoli”"),
    APPS("otwierać aplikacje", "Aplikacje: „Otwórz Spotify”"),
    QUICK_QUESTIONS(
        "odpowiadać na pytania o godzinę, datę i baterię",
        "Pytania: „Która godzina?”, „Ile mam baterii?”",
    ),
}

/** At most this many kinds are said aloud. The rest are only on the screen. */
private const val MOST_SPOKEN = 5

/** The kinds that the Opcje leave on. Quick questions have no switch, so they are always there and said last. */
internal fun capabilities(options: Options): List<Capability> = listOfNotNull(
    Capability.NAVIGATION,
    Capability.MUSIC.takeIf { options.musicAndPlayback },
    when {
        options.calls && options.callback -> Capability.CALLS_AND_CALLBACK
        options.calls -> Capability.CALLS
        options.callback -> Capability.CALLBACK
        else -> null
    },
    // Timers and alarms have no switch. Only reminders and the calendar go with it.
    if (options.calendarAndReminders) Capability.CLOCK_AND_REMINDERS else Capability.CLOCK,
    Capability.MESSAGES.takeIf { options.messages },
    Capability.APPS.takeIf { options.apps },
    Capability.QUICK_QUESTIONS,
)

/** The short spoken list: the first kinds and always the quick questions, joined as Polish joins them. */
internal fun capabilitiesText(kinds: List<Capability>): String {
    val others = kinds.filter { it != Capability.QUICK_QUESTIONS }
    val quick = kinds.filter { it == Capability.QUICK_QUESTIONS }
    val spoken = (others.take(MOST_SPOKEN - quick.size) + quick).map { it.spoken }
    val list = if (spoken.size <= 1) spoken.joinToString() else
        spoken.dropLast(1).joinToString(", ") + " oraz " + spoken.last()
    return "Mogę $list. Więcej przykładów jest na ekranie."
}

/** One line with an example for each kind, shown under the answer. */
internal val Answer?.examples: List<String>
    get() = (this as? Answer.Capabilities)?.kinds?.map { it.example }.orEmpty()
