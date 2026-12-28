package app.kusz.offka.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts as ContactsTable
import app.kusz.offka.Log
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.NumberKind
import app.kusz.offka.core.port.PhoneNumber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** Android's contacts, of all accounts. Only reads them. */
class SystemContacts(private val context: Context, private val timeLimit: Duration = 5.seconds) : Contacts {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Not the caller's, because a query cannot be interrupted, and the caller must not wait for its end. */
    private val queries = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun read(references: Collection<ContactReference>): ContactsResult {
        val started = TimeSource.Monotonic.markNow()
        val result = inTime { readAll(references.toSet()) } ?: ContactsResult.Unreadable
        val count = (result as? ContactsResult.Read)?.let {
            ", ${it.contacts.size} contacts, ${it.referenced.size} of ${references.size} remembered"
        }
        Log.i(TAG, "Contacts: $result${count.orEmpty()} in ${started.elapsedNow().inWholeMilliseconds} ms")
        return result
    }

    override suspend fun reference(address: String): ContactReference? = inTime {
        attempt {
            query(Uri.parse(address), arrayOf(ContactsTable._ID, ContactsTable.LOOKUP_KEY)) {
                ContactReference(getLong(0), getString(1))
            }.firstOrNull()
        }
    }.also { Log.i(TAG, "Chosen contact: ${if (it == null) "unreadable" else "read"}") }

    private suspend fun <T> inTime(access: () -> T): T? {
        val query = queries.async { access() }
        return try {
            withTimeoutOrNull(timeLimit) { query.await() }
        } finally {
            // Only keeps a query that has not begun from being made.
            query.cancel()
        }
    }

    private fun readAll(references: Set<ContactReference>): ContactsResult {
        val allowed = context.checkSelfPermission(Manifest.permission.READ_CONTACTS)
        if (allowed != PackageManager.PERMISSION_GRANTED) return ContactsResult.PermissionMissing
        return attempt {
            val numbers = readNumbers()
            val contacts = query(ContactsTable.CONTENT_URI, CONTACT_COLUMNS) {
                val id = getLong(0)
                val name = getString(2)
                // Without a name there is nothing to match or to say.
                if (name.isNullOrBlank()) {
                    null
                } else {
                    Contact(ContactReference(id, getString(1).orEmpty()), name, numbers[id].orEmpty())
                }
            }.filterNotNull()
            val byId = contacts.associateBy { it.reference.id }
            val referenced = references.mapNotNull { reference ->
                currentId(reference)?.let(byId::get)?.let { reference to it }
            }
            ContactsResult.Read(contacts, referenced.toMap())
        } ?: ContactsResult.Unreadable
    }

    /** All numbers in one query, by the ID of their contact. */
    private fun readNumbers(): Map<Long, List<PhoneNumber>> = query(Phone.CONTENT_URI, NUMBER_COLUMNS) {
        val number = getString(1)
        if (number.isNullOrBlank()) {
            null
        } else {
            getLong(0) to PhoneNumber(number, kind(getInt(2), getString(3)), isDefault = getInt(4) != 0)
        }
    }.filterNotNull().groupBy({ it.first }, { it.second })

    private fun kind(type: Int, label: String?): NumberKind = when (type) {
        Phone.TYPE_MOBILE -> NumberKind.Mobile
        Phone.TYPE_HOME -> NumberKind.Home
        Phone.TYPE_WORK -> NumberKind.Work
        Phone.TYPE_CUSTOM -> if (label.isNullOrBlank()) NumberKind.Other else NumberKind.Custom(label)
        else -> NumberKind.Other
    }

    /** Both the ID and the key may be outdated, and Android finds the contact by whichever is not. */
    private fun currentId(reference: ContactReference): Long? {
        val address = ContactsTable.getLookupUri(reference.id, reference.lookupKey) ?: return null
        return query(address, arrayOf(ContactsTable._ID)) { getLong(0) }.firstOrNull()
    }

    private fun <T> query(address: Uri, columns: Array<String>, read: Cursor.() -> T): List<T> {
        val cursor = resolver.query(address, columns, null, null, null) ?: throw IllegalStateException("No answer")
        return cursor.use { buildList { while (it.moveToNext()) add(it.read()) } }
    }

    /** Null on a failure. Names only its kind: the message can hold a name. */
    private fun <T : Any> attempt(access: () -> T?): T? = try {
        access()
    } catch (e: RuntimeException) {
        Log.w(TAG, "Contacts could not be read: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "SystemContacts"
        val CONTACT_COLUMNS = arrayOf(ContactsTable._ID, ContactsTable.LOOKUP_KEY, ContactsTable.DISPLAY_NAME_PRIMARY)
        val NUMBER_COLUMNS =
            arrayOf(Phone.CONTACT_ID, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.IS_SUPER_PRIMARY)
    }
}
