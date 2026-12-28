package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.SpokenAddress
import app.kusz.offka.core.interpret.capitalized
import app.kusz.offka.core.interpret.isCancelling
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.wordsOf
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.resolve.Resolution
import app.kusz.offka.core.resolve.allForms
import app.kusz.offka.core.resolve.isWholeName
import app.kusz.offka.core.resolve.nameWords
import app.kusz.offka.core.resolve.resolveContact
import app.kusz.offka.core.resolve.split

internal const val NO_REPLY_ACCESS = "Odpisywanie jest wyłączone, bo OFFKA nie ma dostępu do powiadomień."

internal val Conversation.label get() = if (group) "grupa $name, $app" else "$name, $app"

internal fun choiceText(options: List<Conversation>): String {
    if (options.size == 1) return "Czy chodzi o ${options.single().label}?"
    val labels = if (options.map { it.name }.distinct().size == 1) options.map { it.app } else options.map { it.label }
    return "${alternatives(labels)}?"
}

internal fun requestReply(state: TurnState.InSession, event: AdapterEvent.Conversations): Transition {
    fun fail(problem: MessageProblem) = say(state, Answer.MessageFailed(problem), state.heard)
    val all = event.options ?: return fail(MessageProblem.NO_ACCESS)
    if (all.isEmpty()) return fail(MessageProblem.EMPTY)
    val command = event.command
    val missing = if (command.group) MessageProblem.NO_GROUP else MessageProblem.NO_MATCH
    val candidates = all.filter { it.group == command.group }
    val address = command.address.split(candidates, Conversation::name)
    val words = wordsOf(address.name)
    val on = words.indexOfLast { it.normalized == "na" }
    // With no colon the address splitter may have put "na WhatsApp" at the start of the text.
    val inText = command.address is SpokenAddress.Unsplit && wordsOf(address.text.orEmpty()).firstOrNull()?.normalized == "na"
    val tail = when {
        inText -> address.text.orEmpty()
        on >= 0 -> address.name.substring(words[on].range.first)
        else -> ""
    }
    val parts = wordsOf(tail)
    val app = all.map { it.app }.distinct().filter {
        val label = nameWords(it)
        label.isNotEmpty() && label.indices.all { i ->
            val spoken = parts.getOrNull(i + 1)?.normalized ?: return@all false
            spoken in allForms(label[i]) || spoken == label[i] + "ie"
        }
    }.maxByOrNull { nameWords(it).size }
    val name = if (app == null || inText) address.name else address.name.take(words[on].range.first).trim()
    val options: List<Conversation>
    val text: String?
    if (app != null) {
        val rest = tail.substring(parts[nameWords(app).size].range.last + 1).trim()
        if (command.address is SpokenAddress.Split && rest.isNotEmpty()) return fail(missing)
        text = if (on >= 0 && command.address is SpokenAddress.Split) address.text
        else rest.takeIf { it.isNotEmpty() }?.let(::capitalized)
        options = candidates.filter { it.app == app }
    } else {
        options = candidates
        text = address.text
    }
    val message = MessageRequest(text = text)
    if (name.isBlank()) {
        if (command.group) return fail(MessageProblem.GROUP_NAME)
        val latest = options.maxByOrNull { it.time }
            ?: return fail(if (candidates.isEmpty()) MessageProblem.ONLY_GROUPS else MessageProblem.EMPTY)
        return read(state, message.copy(conversation = latest))
    }
    val whole = options.filter { isWholeName(name, it.name) }
    return when (val found = resolveContact(name, whole.ifEmpty { options }, Conversation::name)) {
        Resolution.None -> fail(missing)
        is Resolution.Unique -> read(state, message.copy(conversation = found.option))
        is Resolution.Ambiguous -> ask(state.copy(message = message), MessageQuestion.Which(found.options))
    }
}

internal fun chooseConversation(
    state: TurnState.InSession,
    message: MessageRequest,
    open: OpenQuestion,
    options: List<Conversation>,
    heard: RecognitionResult.Recognized,
): Transition {
    val answer = heard.text
    if (isCancelling(answer) || isRefusal(answer)) return say(state, Answer.NotSending, heard)
    val selected = if (isConsent(answer)) options.singleOrNull() else options.singleOrNull {
        isWholeName(answer, it.app) || isWholeName(answer, it.name) || isWholeName(answer, it.label)
    }
    return if (selected == null) askAgain(state, open, heard) else read(state, message.copy(conversation = selected))
}
