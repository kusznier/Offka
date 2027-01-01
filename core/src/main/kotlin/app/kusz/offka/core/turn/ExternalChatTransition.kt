package app.kusz.offka.core.turn

import app.kusz.offka.core.port.ChatReply
import app.kusz.offka.core.options.lockRefusal
import app.kusz.offka.core.port.RecognitionResult

private val prefix = Regex("""(?i)^zapytaj\s+czata(?:[\s,.:;?!–—-]+|$)""")

internal fun TurnState.InSession.chatBlock(locked: Boolean) =
    options.lockRefusal(locked, fromCarButton, personal = true, optionsUnreadable = optionsUnreadable)?.answer()

internal val Answer?.isChat get() = this is Answer.Chat || this == Answer.ChatPrompt

internal fun chatRequest(
    state: TurnState.InSession, result: RecognitionResult.Recognized, enabled: Boolean, locked: Boolean,
): Transition? {
    val prompted = state.answer == Answer.ChatPrompt
    val phrase = result.text.trim()
    if (!prompted && (!enabled || !prefix.containsMatchIn(phrase))) return null
    val question = phrase.replaceFirst(prefix, "").trim()
    val normalized = question.trim { it.isWhitespace() || it in ".,:;!?…–—-„”\"()«»" }.lowercase()
    val refusal = state.chatBlock(locked)
    return when {
        !enabled -> finish(state, Answer.Cancelled)
        refusal != null -> say(state.copy(chatId = null, partial = null), refusal)
        result.cutOff -> finish(state, Answer.Cancelled)
        question.isEmpty() && !prompted -> say(state, Answer.ChatPrompt)
        normalized.isEmpty() || normalized in
            setOf("anuluj", "przerwij", "stop", "nieważne", "zrezygnuj") -> finish(state, Answer.Cancelled)
        else -> Transition(
            state.copy(phase = Phase.ACTING, awaitingChat = true, answer = null, heard = null, partial = null),
            listOf(TurnEffect.AskChat(state.id, question, state.chatId, state.inCar, state.fromHeadset)),
        )
    }.copy(redactPhrase = true)
}

internal fun chatAnswered(state: TurnState.InSession, reply: ChatReply?, words: Int): Transition {
    val plain = reply?.text.orEmpty().take(4000)
        .replace(Regex("""[\p{C}\p{Z}\s*#_`]+"""), " ").trim()
        .split(' ').take(words).joinToString(" ")
    val id = reply?.chatId?.takeIf { plain.isNotBlank() && it.isNotBlank() && it.length <= 256 && it == it.trim() }
    return say(
        state.copy(awaitingChat = false, chatId = id),
        if (plain.isBlank()) Answer.ChatFailed else Answer.Chat(plain),
    )
}
