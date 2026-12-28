package app.kusz.offka.surface

import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult

/** Contacts and names in memory. Each address is the ID of a contact. */
class FakeContacts(private val contacts: List<Contact> = emptyList()) : Contacts, ContactNames {
    var names = emptyList<RememberedName>()
    var allowed = true

    override suspend fun read(references: Collection<ContactReference>): ContactsResult {
        if (!allowed) return ContactsResult.PermissionMissing
        val found = references.mapNotNull { key -> contacts.find { it.reference == key }?.let { key to it } }
        return ContactsResult.Read(contacts, found.toMap())
    }

    override suspend fun reference(address: String): ContactReference? =
        contacts.map { it.reference }.find { address.endsWith("/${it.id}") }

    override suspend fun read(): List<RememberedName> = names

    override suspend fun update(change: (List<RememberedName>) -> List<RememberedName>): SaveResult {
        names = change(names)
        return SaveResult.SAVED
    }
}
