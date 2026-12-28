package app.kusz.offka.core.turn

import app.kusz.offka.core.callback.CallBackGroup
import app.kusz.offka.core.callback.CallBackSelection
import app.kusz.offka.core.callback.eligibleCallBackGroups
import app.kusz.offka.core.callback.selectCallBack
import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.isCallbackConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.normalize
import app.kusz.offka.core.interpret.wordsOf
import app.kusz.offka.core.names.recall
import app.kusz.offka.core.options.Feature
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.CallLogResult
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.resolve.Resolution
import app.kusz.offka.core.resolve.displayNumber
import app.kusz.offka.core.resolve.isWholeName
import app.kusz.offka.core.resolve.resolve
import app.kusz.offka.core.resolve.sameNumber
import java.time.Duration

// The part of [transition] that calls back, from the Command until Android has taken the call over.

internal fun callBackPrepared(state: TurnState.InSession, event: AdapterEvent.CallBackPrepared): Transition {
    val request = state.callBack ?: return Transition(state)
    val name = request.command.name
    return when {
        !state.options.calls -> say(state, Answer.FunctionOff(Feature.CALLS), state.heard)
        !event.logAllowed ->
            if (name == null) say(state, Answer.CallBackNoLog, state.heard) else ordinaryCall(state)
        else -> {
            val remembered = name?.let { event.names.recall("do", it)?.contact }
            Transition(
                state.copy(callBack = request.copy(callsAllowed = event.callsAllowed, remembered = remembered)),
                listOf(
                    TurnEffect.ReadCallBackData(
                        state.id,
                        request.now.minus(SEVEN_DAYS).toInstant(),
                        remembered,
                    ),
                ),
            )
        }
    }
}

/** As if calling back had been off from the beginning. */
internal fun callBackSwitchedOff(state: TurnState.InSession): Transition {
    val request = state.callBack ?: return Transition(state)
    return when {
        !state.options.calls -> say(state, Answer.FunctionOff(Feature.CALLS), state.heard)
        request.command.name == null -> say(state, Answer.CallBackOff, state.heard)
        else -> ordinaryCall(state)
    }
}

internal fun callBackDataRead(state: TurnState.InSession, event: AdapterEvent.CallBackDataRead): Transition {
    val request = state.callBack ?: return Transition(state)
    val name = request.command.name
    return if (name == null) {
        unnamedCallBack(state, request, event)
    } else {
        namedCallBack(state, request, name, event)
    }
}

private fun unnamedCallBack(
    state: TurnState.InSession,
    request: CallBackRequest,
    event: AdapterEvent.CallBackDataRead,
): Transition = when (val log = event.log) {
    CallLogResult.PermissionMissing -> say(state, Answer.CallBackNoLog, state.heard)
    CallLogResult.Unreadable -> say(state, Answer.CallBackUnreadable, state.heard)
    is CallLogResult.Read -> {
        val since = request.now.minus(SEVEN_DAYS).toInstant()
        when (val selection = selectCallBack(log.entries, since, request.now.toInstant())) {
            CallBackSelection.None -> say(state, Answer.NoCallBacks, state.heard)
            is CallBackSelection.HiddenOnly ->
                say(state, Answer.CallBackHidden(selection.latest, request.now), state.heard)
            is CallBackSelection.Caller -> {
                val group = selection.group
                val caller = callerLabel(group.number, event.contacts)
                val news = CallBackNews(group.kind, group.count, group.latest, request.now, caller)
                if (!request.callsAllowed) {
                    say(state, Answer.CallBackNoPhone(news), state.heard)
                } else {
                    ask(
                        state.copy(callBack = request.copy(target = CallBackTarget(group.number, caller))),
                        CallBackQuestion.Confirm(news),
                    )
                }
            }
        }
    }
}

private fun namedCallBack(
    state: TurnState.InSession,
    request: CallBackRequest,
    name: String,
    event: AdapterEvent.CallBackDataRead,
): Transition {
    if (event.log == CallLogResult.Unreadable && event.contacts == ContactsResult.Unreadable) {
        return say(state, Answer.CallBackUnreadable, state.heard)
    }
    val contacts = event.contacts as? ContactsResult.Read ?: return ordinaryCall(state)
    val groups = eligibleCallBackGroups(
        (event.log as? CallLogResult.Read)?.entries.orEmpty(),
        request.now.minus(SEVEN_DAYS).toInstant(),
        request.now.toInstant(),
    )
    val called = matchCallBack(name, request, contacts, groups)
    if (called == null || state.heard?.cutOff == true) {
        if (!request.callsAllowed) return ordinaryCall(state)
        // Let Story 2.3 ask and remember as usual, using this snapshot through every follow-up.
        fun withSource(contact: Contact): Contact {
            val source = newestSource(contact, groups) ?: return contact
            val number = contact.numbers.first { sameNumber(it.number, source.number) }
            return contact.copy(numbers = listOf(number.copy(number = source.number)))
        }
        val choices = ContactsResult.Read(
            contacts.contacts.map(::withSource),
            contacts.referenced.mapValues { withSource(it.value) },
        )
        return searchContacts(
            ordinaryCallState(state, name),
            AdapterEvent.ContactsRead(state.id, choices, needsUnlock = false),
        )
    }
    val news = CallBackNews(
        called.group.kind,
        called.group.count,
        called.group.latest,
        request.now,
        called.contact.name,
    )
    if (!request.callsAllowed) return say(state, Answer.CallBackNoPhone(news), state.heard)
    val target = CallBackTarget(called.group.number, called.contact.name)
    return ask(state.copy(callBack = request.copy(target = target)), CallBackQuestion.Confirm(news))
}

private class CalledBack(val contact: Contact, val group: CallBackGroup)

private fun newestSource(contact: Contact, groups: List<CallBackGroup>): CallBackGroup? = groups
    .filter { group -> contact.numbers.any { sameNumber(it.number, group.number) } }
    .maxByOrNull { it.latest }

/** The one fitting contact that called, and the newest number that did. Null when the ordinary call is to follow. */
private fun matchCallBack(
    name: String,
    request: CallBackRequest,
    result: ContactsResult.Read,
    groups: List<CallBackGroup>,
): CalledBack? {
    val remembered = request.remembered?.let(result.referenced::get)
    if (remembered != null) {
        return newestSource(remembered, groups)?.let { CalledBack(remembered, it) }
    }

    val (callable, others) = result.contacts.withoutCopies().partition { it.numbers.isNotEmpty() }
    val found = resolve(name, callable, Contact::name)
    val fits = found is Resolution.Unique || (found is Resolution.Ambiguous && !found.similar)
    // As in Story 2.3: a contact that fits is told from a similar one even if it cannot be called.
    val meansOther = others.any { isWholeName(name, it.name) } && callable.none { isWholeName(name, it.name) }
    val otherFits = resolve(name, others, Contact::name)
        .let { it is Resolution.Unique || (it is Resolution.Ambiguous && !it.similar) }
    if (meansOther || !fits && otherFits) return null

    return when (found) {
        is Resolution.Unique -> newestSource(found.option, groups)?.let { CalledBack(found.option, it) }
        is Resolution.Ambiguous -> {
            if (found.similar) {
                null
            } else {
                val calling = found.options.mapNotNull { contact -> newestSource(contact, groups)?.let { contact to it } }
                calling.singleOrNull()?.let { CalledBack(it.first, it.second) }
            }
        }
        Resolution.None -> null
    }
}

/** The contact name, all names of a shared number, or the whole number in groups. */
private fun callerLabel(number: String, contacts: ContactsResult?): String {
    val names = (contacts as? ContactsResult.Read)?.contacts.orEmpty()
        .filter { contact -> contact.numbers.any { sameNumber(it.number, number) } }
        .map { it.name }
        .distinctBy(::normalize)
    return when (names.size) {
        0 -> "numer ${displayNumber(number)}"
        1 -> names.single()
        else -> names.joinToString(" lub ")
    }
}

/** "Oddzwoń do Karoli" when she did not call, or while calling back has no usable log: just like "Zadzwoń do Karoli". */
private fun ordinaryCall(state: TurnState.InSession): Transition {
    val name = state.callBack?.command?.name ?: return Transition(state)
    if (!state.options.calls) {
        return say(state, Answer.FunctionOff(Feature.CALLS), state.heard)
    }
    return Transition(ordinaryCallState(state, name), listOf(TurnEffect.PrepareCall(state.id)))
}

private fun ordinaryCallState(state: TurnState.InSession, name: String) = state.copy(
    phase = Phase.ACTING,
    answer = null,
    question = null,
    callBack = null,
    call = CallRequest(Command.Call("do", name), cutOff = state.heard?.cutOff == true),
)

internal fun answerCallBackQuestion(
    state: TurnState.InSession,
    asked: CallBackRequest,
    open: OpenQuestion,
    heard: RecognitionResult.Recognized,
): Transition {
    val answered = state.copy(heard = heard)
    if (isRefusal(heard.text)) return say(answered, Answer.NotCalling, heard)
    if (!isCallbackConsent(heard.text)) return askAgain(answered, open, heard)
    if (heard.cutOff && wordsOf(heard.text).none { it.normalized == "tak" }) return askAgain(answered, open, heard)
    val target = asked.target ?: return say(answered, Answer.NotCalling, heard)
    return say(
        answered.copy(question = null, callBack = asked.copy(target = target)),
        Answer.Calling(target.caller),
        heard,
    )
}

internal fun callBackPlaced(state: TurnState.InSession, result: ActionResult): Transition {
    val request = state.callBack ?: return Transition(state)
    if (request.target == null) return Transition(state)
    return when (result) {
        ActionResult.Started -> Transition(
            state.copy(callBack = request.copy(placed = true)),
            listOf(TurnEffect.AwaitCallSound(state.id)),
        )
        ActionResult.NeedsUnlock -> say(state, Answer.NeedsUnlock, state.heard)
        is ActionResult.Failed -> say(state, Answer.CallFailed(result.reason), state.heard)
    }
}

private val SEVEN_DAYS: Duration = Duration.ofDays(7)
