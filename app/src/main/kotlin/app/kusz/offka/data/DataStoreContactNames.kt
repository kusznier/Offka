package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.data.StoredNames.Companion.SEPARATOR

/** The names of contacts in the app's settings. Of the contacts only the references are kept. */
class DataStoreContactNames(settings: DataStore<Preferences>) : ContactNames {
    private val stored = StoredNames(settings, "ContactNames", "contact_names", ::encode, ::decode)

    override suspend fun read(): List<RememberedName>? = stored.read()

    override suspend fun update(change: (List<RememberedName>) -> List<RememberedName>): SaveResult =
        stored.update(change)
}

/** An encoded lookup key cannot hold the separator. */
private fun encode(name: RememberedName) = with(name) {
    listOf(contact.id, contact.lookupKey, preposition.orEmpty(), this.name).joinToString(SEPARATOR)
}

private fun decode(text: String): RememberedName? {
    val parts = text.split(SEPARATOR, limit = 4)
    val id = parts.first().toLongOrNull()
    if (parts.size < 4 || id == null) return null
    return RememberedName(parts[2].ifEmpty { null }, parts[3], ContactReference(id, parts[1]))
}
