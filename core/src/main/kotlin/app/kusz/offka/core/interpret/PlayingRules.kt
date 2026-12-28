package app.kusz.offka.core.interpret

/** Questions about what the noted player plays. They are whole phrases, with polite words anywhere. */
internal fun askPlaying(phrase: String): Command.AskPlaying? {
    val words = wordsOf(phrase).map { it.normalized }.filter { it !in COURTESIES }
    return when {
        asksArtist(words) -> Command.AskPlaying(artistOnly = true)
        words in SONG_QUESTIONS -> Command.AskPlaying()
        words.size == 4 && words[0] == "co" && words[1] == "to" && words[2] == "za" && words[3] in SONGS ->
            Command.AskPlaying()
        words.size == 3 && words[0] in ASKING_OPENINGS && words[1] == "to" && words[2] in SONGS ->
            Command.AskPlaying()
        else -> null
    }
}

private val SONG_QUESTIONS = setOf(
    listOf("co", "gra"),
    listOf("czego", "slucham"),
)

private val ASKING_OPENINGS = setOf("jaki", "jaka", "jakie")

private val PERFORMER_WORDS = setOf(
    "wykonawca", "wykonawcy", "wykonawce", "wykonawco", "wykonawcow", "wykonawcom", "wykonawcami", "wykonawcach",
)

private fun asksArtist(words: List<String>): Boolean = when {
    words == listOf("kto", "to", "spiewa") || words == listOf("kto", "to", "gra") -> true
    words.size == 4 && words[0] == "kto" && words[1] == "to" && words[2] == "jest" && words[3] in PERFORMER_WORDS ->
        true
    words.size == 5 && words[0] == "kto" && words[1] == "to" && words[2] == "jest" && words[3] == "za" &&
        words[4] in PERFORMER_WORDS -> true
    else -> false
}
