package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.normalize
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.NumberKind
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.resolve.sameNumber

/** How far a requested call has got. Printing it reveals nothing. */
data class CallRequest(
    val command: Command.Call,
    /** The end of [command] may be missing, so its name is not one to remember. */
    val cutOff: Boolean = false,
    /** A "tak" to the name of the contact. Nobody is called without it. */
    val confirmed: Boolean = false,
    /** OFFKA had to ask who is meant, so the name is remembered once the call has been placed. */
    val askedWho: Boolean = false,
    val target: CallTarget? = null,
    /** Android has taken the call over. */
    val placed: Boolean = false,
    /** Set if the phrase only almost began like a call. */
    val guess: CallGuess? = null,
)

/** What is needed to go on as if no call had been guessed, if the name fits no contact. */
data class CallGuess(
    val heard: RecognitionResult.Recognized,
    val musicAvailable: Boolean,
    /** Set if [heard] is the answer to the question about music, which is still open: whether it holds a "nie". */
    val refusesMusic: Boolean? = null,
)

data class CallTarget(val contact: Contact, val number: PhoneNumber)

/** What OFFKA has to know before it calls. */
sealed interface CallQuestion : Question {
    /** Two or three contacts, all of which are named. */
    data class WhichContact(val options: List<Contact>) : CallQuestion

    /** Only this contact has a name similar to the spoken one. */
    data class IsItContact(val contact: Contact) : CallQuestion

    /** Too many contacts to name. */
    data class WhichOfMany(val options: List<Contact>) : CallQuestion

    /** The name fits nobody. The answer is searched for among [contacts], which are all there are. */
    data class WhoIsIt(val contacts: List<Contact>) : CallQuestion {
        override fun toString() = "WhoIsIt"
    }

    data class WhichNumber(val contact: Contact, val options: List<PhoneNumber>) : CallQuestion

    /** Everything is known, and only the yes is missing. */
    data class ConfirmCall(val target: CallTarget) : CallQuestion
}

internal val CallQuestion.text: String
    get() = when (this) {
        is CallQuestion.WhichContact -> "Do kogo: ${alternatives(contactLabels(options))}?"
        is CallQuestion.IsItContact -> "Czy chodzi o kontakt ${contact.name}?"
        is CallQuestion.WhichOfMany -> "${fitting(options.size, few = "kontakty", many = "kontaktów")}. Powiedz imię i nazwisko."
        is CallQuestion.WhoIsIt -> "Nie wiem, kto to jest. Powiedz imię i nazwisko."
        is CallQuestion.ConfirmCall -> "Zadzwonić do: ${target.contact.name}?"
        is CallQuestion.WhichNumber -> {
            val named = "Na który numer: ${alternatives(labels(options).take(MOST_NAMED))}?"
            // Any of them can be the answer, so the user has to know that there are more.
            if (options.size > MOST_NAMED) "$named Wszystkich numerów jest ${options.size}." else named
        }
    }

/** What tells [numbers] of one contact apart: the kind, and where it repeats also the last three digits. */
internal fun labels(numbers: List<PhoneNumber>): List<String> {
    val kinds = numbers.map { it.kind.label }
    return withDigits(kinds, numbers)
}

/** What tells [contacts] apart: the name, and where it repeats also the last three digits of the number to call. */
internal fun contactLabels(contacts: List<Contact>): List<String> = withDigits(
    contacts.map { it.name },
    contacts.map { contact -> contact.numbers.firstOrNull { it.isDefault } ?: contact.numbers.firstOrNull() },
)

private fun withDigits(names: List<String>, numbers: List<PhoneNumber?>): List<String> {
    val repeated = names.groupingBy(::normalize).eachCount().filterValues { it > 1 }.keys
    return names.zip(numbers) { name, number ->
        if (number != null && normalize(name) in repeated) {
            "$name ${number.number.filter(Char::isDigit).takeLast(3)}"
        } else {
            name
        }
    }
}

private val NumberKind.label: String
    get() = when (this) {
        NumberKind.Mobile -> "komórka"
        NumberKind.Home -> "dom"
        NumberKind.Work -> "praca"
        NumberKind.Other -> "inny"
        is NumberKind.Custom -> label
    }

/** The numbers without repetitions. Of equal ones the default stays, or else the first. */
internal val Contact.differentNumbers: List<PhoneNumber>
    get() = numbers.sortedByDescending { it.isDefault }
        .fold(emptyList<PhoneNumber>()) { kept, new -> if (kept.any { it.isSameAs(new) }) kept else kept + new }
        .sortedBy(numbers::indexOf)

/** The same person stored twice cannot be told apart in a question, and need not be. */
internal fun List<Contact>.withoutCopies(): List<Contact> {
    val kept = mutableMapOf<String, MutableList<Contact>>()
    return filter { contact ->
        val namesakes = kept.getOrPut(contact.name) { mutableListOf() }
        namesakes.none { it.hasSameNumbers(contact) } && namesakes.add(contact)
    }
}

private fun Contact.hasSameNumbers(other: Contact): Boolean {
    val own = differentNumbers
    val others = other.differentNumbers
    return own.size == others.size && own.all { number -> others.any(number::isSameAs) }
}

/** "+48 600 100 200" and "600-100-200" are the same number. */
internal fun PhoneNumber.isSameAs(other: PhoneNumber): Boolean = sameNumber(number, other.number)
