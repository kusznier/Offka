package app.kusz.offka.core.interpret

import java.util.Locale

internal fun notificationWords(said: String) =
    wordsOf(said).filterNot { it.normalized in COURTESIES }.joinToString(" ") { it.normalized }

/**
 * Polite words, "wyślij SMS do", "napisz SMS do", "napisz wiadomość do", "napisz do", also just "SMS do" or
 * "wiadomość do", and what follows: the name, and perhaps a colon and
 * the text. With a word for WhatsApp before "do", or "na WhatsApp" after the name, it is never an SMS. In the text it
 * is only a word.
 */
internal fun message(said: String): Command? {
    when (notificationWords(said)) {
        "co mam w powiadomieniach", "jakie mam powiadomienia", "co przyszlo", "sprawdz powiadomienia" ->
            return Command.ReadNotifications(false)
        "przeczytaj wiadomosc", "przeczytaj powiadomienie", "przeczytaj ostatnia wiadomosc" ->
            return Command.ReadNotifications(true)
    }
    // The recognizer sometimes puts the whole phrase in quotes, which are not part of the text.
    val trimmed = said.trim()
    val closing = QUOTES[trimmed.firstOrNull()]
    val phrase = if (trimmed.length >= 2 && closing != null && trimmed.last() in closing) {
        trimmed.substring(1, trimmed.lastIndex)
    } else trimmed
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
    if (words.firstOrNull()?.normalized in REPLY_VERBS) {
        val from = words.first().range.last + 1
        val separator = separatingColon(phrase, from)
        val before = words.drop(1).takeWhile { it.range.last < (separator ?: phrase.length) }
        val group = before.take(2).map { it.normalized } == listOf("w", "grupie")
        val start = before.drop(if (group) 2 else 0).firstOrNull()?.range?.first
        val name = start?.let { phrase.substring(it, separator ?: phrase.length).trim() }.orEmpty()
        val text = separator?.let { phrase.substring(it + 1).trim().takeIf(String::isNotEmpty)?.let(::capitalized) }
        val address = if (separator == null) SpokenAddress.Unsplit(name) else SpokenAddress.Split(name, text)
        return Command.Reply(address, group)
    }
    val colon = words.firstOrNull { it.normalized == "do" }?.let { separatingColon(phrase, it.range.last + 1) }
    val to = words.indexOfFirst { it.normalized == "do" }
    if (to < 0) return null
    val header = words.takeWhile { colon == null || it.range.last < colon }
    val app = header.indices.firstOrNull { i ->
        WHATSAPP.matches(header[i].normalized) && (i < to || header[i - 1].normalized in VIA)
    }
    val via = app?.let { if (header.getOrNull(it - 1)?.normalized in VIA) it - 1 else it }
    // Without a colon, only the contact lookup can tell whether a later marker is inside the text.
    val marker = if (colon == null && via != null && via > to + 1) {
        val name = phrase.substring(header[to + 1].range.first, header[via - 1].range.last + 1)
        val body = phrase.substring(header[via + 1].range.last + 1).trimStart(' ', ',', '.', ':').trim()
        SpokenAddress.Split(name, body.takeIf(String::isNotEmpty)?.let(::capitalized))
    } else null
    val clean = if (via == null || marker != null) header else header.filterIndexed { i, _ -> i !in via..requireNotNull(app) }
    val prefixes = if (app == null) MESSAGE_PREFIXES else MESSAGE_PREFIXES + WHATSAPP_PREFIX
    val rest = prefixes.firstNotNullOfOrNull { it.slot(clean) }?.drop(1) ?: return null
    val address = if (colon == null) {
        SpokenAddress.Unsplit(phrase.substring(rest.first().range.first).trimEnd())
    } else {
        val text = phrase.substring(colon + 1).trim().takeIf(String::isNotEmpty)?.let(::capitalized)
        SpokenAddress.Split(phrase.substring(rest.first().range.first, rest.last().range.last + 1), text)
    }
    return if (app == null) Command.SendSms(address) else Command.SendWhatsApp(address, marker)
}

private val VIA = setOf("na", "przez")

/** The closing quotes that go with each opening one. */
private val QUOTES = mapOf('„' to "”“", '“' to "”", '"' to "\"", '«' to "»")

/** Where a colon ends the name: one followed by a space or by nothing, and so not one in "17:30". */
private fun separatingColon(phrase: String, from: Int): Int? =
    (from until phrase.length).firstOrNull { phrase[it] == ':' && phrase.getOrNull(it + 1)?.isWhitespace() != false }

/** [text] with a capital first letter, and nothing else changed. */
internal fun capitalized(text: String): String = text.replaceFirstChar { it.titlecase(POLISH) }

private val POLISH = Locale.forLanguageTag("pl")

/** Also "wyśli", as the recognizer writes "wyślij" said quickly. */
internal val MESSAGE_VERBS = setOf("wyslij", "wysli", "napisz")
internal val REPLY_VERBS = setOf("odpisz", "odpowiedz")

// Only "napisz" can stand without a message noun.
private fun requiredMessage(words: List<Word>) = messageNounLength(words).takeIf { it > 0 } ?: -1
private val WHATSAPP_PREFIX = CommandPrefix(MESSAGE_VERBS, setOf("mi"), setOf("do"))
private val MESSAGE_PREFIXES = listOf(
    CommandPrefix(setOf("napisz"), setOf("mi"), setOf("do"), ::messageNounLength),
    CommandPrefix(MESSAGE_VERBS - "napisz", setOf("mi"), setOf("do"), ::requiredMessage),
    CommandPrefix(emptySet(), emptySet(), setOf("do"), ::requiredMessage),
)

/** How many words at the start of [words] name a message, also "s m s" spelled out. Zero if none does. */
private fun messageNounLength(words: List<Word>): Int = when {
    words.isEmpty() -> 0
    isMessageNoun(words[0].normalized) -> 1
    words.size >= 3 && words.take(3).map { it.normalized } == listOf("s", "m", "s") -> 3
    else -> 0
}

/** "SMS", "esemes", "wiadomość", "eska" and how the recognizer may write them and their forms. */
internal fun isMessageNoun(word: String): Boolean =
    word in SMS_NOUNS || word.startsWith("sms") || word.startsWith("esem") || word.startsWith("wiadomosc")

/** The exact forms, also for an answer that names the message after "tak". */
internal val SMS_NOUNS = setOf(
    "sms", "sms-a", "smsa", "smsik", "smsika", "esemes", "esemesa", "eska", "eske", "eski",
    "wiadomosc", "wiadomosci",
)

/** "WhatsApp" in any form, also as it sounds: "whatsappie", "łatsapa", "wotsap". */
private val WHATSAPP = Regex("(wh?|l)[aeo]t?s+ap+.*")
