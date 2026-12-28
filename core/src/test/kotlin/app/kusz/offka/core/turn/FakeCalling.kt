package app.kusz.offka.core.turn

import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.Calls
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CompletableDeferred

/** Contacts, names and calls in memory. Everything but [sound] and [reading] answers at once. */
internal class FakeCalling(private val log: MutableList<String>) : Contacts, ContactNames, Calls {
    var contacts = listOf<Contact>()

    /** Instead of [contacts]. */
    var problem: ContactsResult? = null
    var names: List<RememberedName>? = emptyList()
    override var contactsAllowed = true
    override var allowed = true
    var placing: ActionResult = ActionResult.Started
    var sound = CompletableDeferred<Unit>()

    /** Reading the contacts waits for it. */
    var reading = CompletableDeferred(Unit)
    var reads = 0
    var readsCompleted = 0
    var namesReads = 0

    override suspend fun read(references: Collection<ContactReference>): ContactsResult {
        reads++
        log += "contacts"
        reading.await()
        readsCompleted++
        return problem ?: ContactsResult.Read(
            contacts,
            references.mapNotNull { key -> contacts.find { it.reference == key }?.let { key to it } }.toMap(),
        )
    }

    override suspend fun reference(address: String) = error("Only the screen asks for this")

    override suspend fun read(): List<RememberedName>? {
        namesReads++
        return names
    }

    override suspend fun update(change: (List<RememberedName>) -> List<RememberedName>): SaveResult {
        names = change(names.orEmpty())
        log += "remembered"
        return SaveResult.SAVED
    }

    override suspend fun place(number: String): ActionResult {
        log += "call $number"
        return placing
    }

    override suspend fun awaitSound() = sound.await()
}
