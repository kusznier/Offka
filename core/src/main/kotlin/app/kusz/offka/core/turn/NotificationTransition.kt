package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.notificationWords
import app.kusz.offka.core.options.Feature
import app.kusz.offka.core.options.lockRefusal
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.RecognitionResult

internal class ReadFirst(val first: Conversation, val summary: String, val apps: Set<String>) : Question

internal fun TurnState.InSession.notificationBlock(locked: () -> Boolean): Answer? {
    val apps = when (val current = answer) {
        is Answer.Notification -> current.apps
        is Answer.Ask -> (current.question as? ReadFirst)?.apps
        else -> null
    }
    if (apps.isNullOrEmpty()) return null
    return readRefusal(locked()) ?: notReading.takeUnless { options.notificationApps.containsAll(apps) }
}

internal val notReading = Answer.Notification("Nie czytam.")

private fun TurnState.InSession.readRefusal(locked: Boolean): Answer? =
    options.lockRefusal(locked, fromCarButton, personal = true, optionsUnreadable = optionsUnreadable)?.answer() ?: when {
        !options.messages -> Answer.FunctionOff(Feature.MESSAGES)
        options.notificationApps.isEmpty() ->
            Answer.Notification("Nie wybrano aplikacji do czytania powiadomień. Wybierz je w Opcjach.", problem = true)
        else -> null
    }

internal fun queryNotifications(state: TurnState.InSession, read: Boolean, locked: Boolean, first: Conversation? = null): Transition {
    val acting = state.copy(phase = Phase.ACTING, question = null, answer = null)
    state.readRefusal(locked)?.let { return say(acting, it) }
    return Transition(acting, listOf(TurnEffect.ReadNotifications(state.id, state.options.notificationApps, read, first)))
}

internal fun answerReadFirst(
    state: TurnState.InSession,
    open: OpenQuestion,
    question: ReadFirst,
    heard: RecognitionResult.Recognized,
    locked: Boolean,
): Transition {
    state.readRefusal(locked)?.let { return say(state, it) }
    if (!state.options.notificationApps.containsAll(question.apps)) return say(state, notReading)
    return when (notificationWords(heard.text)) {
        "tak", "pierwsza", "przeczytaj" -> queryNotifications(state, true, locked, question.first)
        "nie", "anuluj" -> say(state, notReading)
        else -> askAgain(state, open, null)
    }
}

internal fun notificationsRead(state: TurnState.InSession, event: AdapterEvent.NotificationsRead): Transition {
    state.readRefusal(event.locked)?.let { return say(state, it) }
    fun tell(text: String) = say(state, Answer.Notification(text, problem = true))
    val result = event.result ?: return tell("Nie mogę odczytać powiadomień, bo OFFKA nie ma dostępu do powiadomień.")
    val active = result.chosen.filter { it.packageName in state.options.notificationApps }
        .sortedByDescending { it.conversation.time }
    val first = event.request.first
    val conversations = active.distinctBy { it.conversation.key }
    val newest = if (first != null) {
        active.firstOrNull { it.conversation.copy(time = first.time) == first }
            ?: return tell("Tej wiadomości nie ma już w powiadomieniach.")
    } else conversations.firstOrNull() ?: return tell(
        if (result.hasMessaging) "Nie ma powiadomień z wybranych aplikacji." else "Nie ma powiadomień z wiadomościami.",
    )
    val target = newest.conversation
    if (event.request.read) {
        val sender = if (target.group && newest.sender != null) "${newest.sender}: " else ""
        val body = newest.text ?: "Treść jest ukryta."
        return say(state, Answer.Notification("${target.name}, ${target.app}: $sender$body", setOf(newest.packageName)))
    }
    val count = conversations.size
    val noun = when {
        count == 1 -> "powiadomienie"
        isFew(count) -> "powiadomienia"
        else -> "powiadomień"
    }
    val labels = conversations.joinToString("; ") { "${it.conversation.name}, ${it.conversation.app}" }
    val apps = conversations.mapTo(mutableSetOf()) { it.packageName }
    return ask(state, ReadFirst(target, "Masz $count $noun: $labels. Przeczytać pierwszą?", apps))
}
