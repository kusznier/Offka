package app.kusz.offka.core.answer

import java.time.DayOfWeek

/**
 * [text] as a voice should get it: times, dates and abbreviations in words. A voice reads "19:13" as two plain
 * numbers, gives the year a wrong ending and spells "SMS-a" letter by letter. What the screen shows keeps its digits.
 */
fun readAloud(text: String): String = quantitiesInWords(abbreviationsInWords(appNamesInWords(
    TIME.replace(DATE.replace(text) { it.dateInWords(text) ?: it.value }) { it.timeInWords() },
)))

/** Foreign app names said as Poles say them; the screen and messages keep their official spelling. */
private fun appNamesInWords(text: String): String {
    val named = KNOWN_APP.replace(text) { APP_PRONUNCIATIONS.getValue(it.value) }
    return WHATSAPP.replace(named) {
        val preposition = it.groupValues[1]
        when (preposition.lowercase()) {
            "do" -> "$preposition Łatsapa"
            "na", "w" -> "$preposition Łatsapie"
            else -> "Łatsap"
        }
    }
}

private val KNOWN_APP = Regex(
    """(?<![\p{L}\d_])(?:${APP_PRONUNCIATION_KEYS.joinToString("|") { Regex.escape(it) }})(?![\p{L}\d_])""",
)

private val WHATSAPP =
    Regex("""(?<![\p{L}\d_])(?:(do|na|w) )?WhatsApp(?:ie)?(?![\p{L}\d_])""", RegexOption.IGNORE_CASE)

/** "SMS-a" as "esemesa": the abbreviation as it is said, with the ending of its form after the hyphen. */
private fun abbreviationsInWords(text: String): String = ABBREVIATION.replace(text) {
    val key = it.groupValues[1]
    val tail = text.substring(it.range.last + 1).trimStart()
    val stop = key.endsWith('.') && (tail.isEmpty() || tail.first().isUpperCase())
    SAID_ABBREVIATIONS.getValue(key) + it.groupValues[2] + if (stop) "." else ""
}

private val SAID_ABBREVIATIONS = mapOf(
    "SMS" to "esemes", "SIM" to "sim", "STT" to "es te te", "GPS" to "gie pe es",
    "USB" to "u es be", "Wi-Fi" to "łaj faj", "OK" to "okej", "np." to "na przykład",
    "m.in." to "między innymi", "godz." to "godzina",
)
private val ABBREVIATION = Regex(
    """(?<![\p{L}\d_])(${SAID_ABBREVIATIONS.keys.joinToString("|", transform = Regex::escape)})""" +
        """(?:-(\p{Ll}+))?(?![\p{L}\d_])""",
)

private val TIME = Regex(
    """(?:(?<![\p{L}\d])(o|od|do|po|na) )?(?<![\d:.,])([01]?\d|2[0-3]):([0-5]\d)(?!\d|:\d)""",
    RegexOption.IGNORE_CASE,
)
private val DATE = Regex("""(?<![\d:.,])(\d{1,2}) (${MONTH_NAMES.joinToString("|")})(?!\p{L})(?: (20\d\d)(?!\d))?""")

/** "Dziewiętnasta trzynaście", "o dziewiętnastej trzynaście", "na dziewiętnastą". */
private fun MatchResult.timeInWords(): String {
    val preposition = groupValues[1]
    val hour = groupValues[2].toInt()
    val minute = groupValues[3].toInt()
    val after = preposition.lowercase()
    val words = when {
        hour == 0 && minute == 0 -> if (after == "" || after == "na") "północ" else "północy"
        else -> {
            val named = if (hour == 0) "zero" else ordinal(hour).joinToString(" ") { hourForm(it, after) }
            when (minute) {
                0 -> named
                in 1..9 -> "$named zero ${cardinal(minute)}"
                else -> "$named ${cardinal(minute)}"
            }
        }
    }
    return if (preposition.isEmpty()) words else "$preposition $words"
}

/** [masculine] is "dziewiętnasty". Hours are feminine. */
private fun hourForm(masculine: String, preposition: String): String {
    // "Drugi" becomes "druga", but "trzeci" "trzecia".
    val stem = if (masculine == "drugi") "drug" else masculine.removeSuffix("y")
    return when (preposition) {
        "" -> stem + "a"
        "na" -> stem + "ą"
        else -> if (masculine == "drugi") "drugiej" else stem + "ej"
    }
}

/** "Dwudziesty ósmy grudnia dwa tysiące dwudziestego szóstego". Null if there is no such day. */
private fun MatchResult.dateInWords(text: String): String? {
    val day = groupValues[1].toInt().takeIf { it in 1..31 } ?: return null
    val before = text.substring(0, range.first).lowercase().split(' ', ',').filter { it.isNotEmpty() }.takeLast(2)
    // "Poniedziałek, dwudziesty ósmy grudnia", but "w poniedziałek dwudziestego ósmego grudnia".
    val named = before.lastOrNull() in WEEKDAY_NAMES && before.first() !in setOf("w", "we")
    val dayWords = ordinal(day).joinToString(" ") { if (named) it else genitive(it) }
    val year = groupValues[3].toIntOrNull()?.let { " " + yearInWords(it) }.orEmpty()
    return "$dayWords ${groupValues[2]}$year"
}

/** Of 2000 to 2099, in the genitive. */
private fun yearInWords(year: Int): String {
    val rest = year - 2000
    return if (rest == 0) "dwutysięcznego" else "dwa tysiące " + ordinal(rest).joinToString(" ", transform = ::genitive)
}

/** "Szóstego", "drugiego", "trzeciego". */
private fun genitive(masculine: String) =
    if (masculine.endsWith("i")) masculine + "ego" else masculine.removeSuffix("y") + "ego"

/** "Dwudziesty", "szósty" for 26. All parts are inflected. From 1 to 99. */
private fun ordinal(number: Int): List<String> =
    if (number < 20) {
        listOf(ORDINALS[number - 1])
    } else {
        listOfNotNull(ORDINAL_TENS[number / 10 - 2], (number % 10).takeIf { it > 0 }?.let { ORDINALS[it - 1] })
    }

/** From 0 to 999. */
private fun cardinal(number: Int): String =
    if (number >= 100) {
        HUNDREDS[number / 100 - 1] + if (number % 100 == 0) "" else " " + cardinal(number % 100)
    } else if (number == 0) {
        "zero"
    } else if (number < 20) {
        CARDINALS[number - 1]
    } else {
        listOfNotNull(CARDINAL_TENS[number / 10 - 2], (number % 10).takeIf { it > 0 }?.let { CARDINALS[it - 1] })
            .joinToString(" ")
    }

private val WEEKDAY_NAMES = DayOfWeek.entries.map(::weekdayName).toSet()

private val ORDINALS = listOf(
    "pierwszy", "drugi", "trzeci", "czwarty", "piąty", "szósty", "siódmy", "ósmy", "dziewiąty", "dziesiąty",
    "jedenasty", "dwunasty", "trzynasty", "czternasty", "piętnasty", "szesnasty", "siedemnasty", "osiemnasty",
    "dziewiętnasty",
)
private val ORDINAL_TENS = listOf(
    "dwudziesty", "trzydziesty", "czterdziesty", "pięćdziesiąty", "sześćdziesiąty", "siedemdziesiąty",
    "osiemdziesiąty", "dziewięćdziesiąty",
)
private val CARDINALS = listOf(
    "jeden", "dwa", "trzy", "cztery", "pięć", "sześć", "siedem", "osiem", "dziewięć", "dziesięć", "jedenaście",
    "dwanaście", "trzynaście", "czternaście", "piętnaście", "szesnaście", "siedemnaście", "osiemnaście",
    "dziewiętnaście",
)
private val CARDINAL_TENS = listOf(
    "dwadzieścia", "trzydzieści", "czterdzieści", "pięćdziesiąt", "sześćdziesiąt",
    "siedemdziesiąt", "osiemdziesiąt", "dziewięćdziesiąt",
)
private val HUNDREDS = listOf(
    "sto", "dwieście", "trzysta", "czterysta", "pięćset", "sześćset", "siedemset", "osiemset", "dziewięćset",
)

/** Up to 999, with a comma and two digits only for złoty: "5 min", "21°C", "12,50 zł", "50 km/h", "15%". */
private val QUANTITY = Regex(
    """(?<![\p{L}\d_.,:/+−-])(?<!\d )([1-9]\d{0,2}|0)(?:,(\d{2}))? *(min|°C|zł|km/h|%)(?![\p{L}\d_/])""",
)

private val PRECEDING_WORD = Regex("""(\p{L}+)\s+$""")

/** After these the number would need the genitive or the locative. */
private val CASE_PREPOSITIONS = setOf(
    "do", "od", "ponad", "około", "bez", "z", "ze", "u", "dla", "koło", "o", "przed", "obok", "podczas", "wokół",
)

/** In words, with the noun in the form the number needs. Anything else stays as written. */
private fun quantitiesInWords(text: String) = QUANTITY.replace(text) { match ->
    val (digits, fraction, unit) = match.destructured
    val n = digits.toInt()
    if (fraction.isNotEmpty() && unit != "zł") return@replace match.value
    // "Do pięciu minut" needs another case, which is not done here.
    val before = PRECEDING_WORD.find(text.substring(0, match.range.first))?.groupValues?.get(1)?.lowercase()
    if (before in CASE_PREPOSITIONS) return@replace match.value
    when (unit) {
        "min" -> counted(n, "minuta", "minuty", "minut", feminine = true)
        "°C" -> counted(n, "stopień", "stopnie", "stopni") + " Celsjusza"
        "km/h" -> counted(n, "kilometr", "kilometry", "kilometrów") + " na godzinę"
        "%" -> "${cardinal(n)} procent"
        else -> {
            val grosze = fraction.toIntOrNull() ?: 0
            val groszeWords = counted(grosze, "grosz", "grosze", "groszy")
            when {
                n == 0 && grosze > 0 -> groszeWords
                grosze == 0 -> counted(n, "złoty", "złote", "złotych")
                else -> counted(n, "złoty", "złote", "złotych") + " i " + groszeWords
            }
        }
    }
}

private fun counted(n: Int, one: String, few: String, many: String, feminine: Boolean = false): String {
    val noun = when {
        n == 1 -> one
        n % 10 in 2..4 && n % 100 !in 12..14 -> few
        else -> many
    }
    val number = when {
        !feminine -> cardinal(n)
        n == 1 -> "jedna"
        else -> cardinal(n).replaceSuffixDwa()
    }
    return "$number $noun"
}

private fun String.replaceSuffixDwa() = if (endsWith("dwa")) removeSuffix("dwa") + "dwie" else this
