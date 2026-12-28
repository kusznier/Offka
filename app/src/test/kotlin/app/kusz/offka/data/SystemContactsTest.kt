package app.kusz.offka.data

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts as ContactsTable
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.NumberKind
import app.kusz.offka.core.port.PhoneNumber
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class SystemContactsTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val provider = Robolectric.buildContentProvider(FakeProvider::class.java)
        .create(ContactsContract.AUTHORITY).get()
    private val contacts = SystemContacts(application)

    @AfterTest
    fun tearDown() = provider.hanging.countDown()

    private fun contact(id: Long, key: String, name: String?): Map<String, Any?> = mapOf(
        ContactsTable._ID to id, ContactsTable.LOOKUP_KEY to key, ContactsTable.DISPLAY_NAME_PRIMARY to name,
    )

    /** Of the contact 1. Each number is the first of its account, which does not make it the user's default. */
    private fun number(
        number: String?,
        type: Int,
        label: String? = null,
        isDefault: Boolean = false,
    ): Map<String, Any?> = mapOf(
        Phone.CONTACT_ID to 1L, Phone.NUMBER to number, Phone.TYPE to type, Phone.LABEL to label,
        Phone.IS_PRIMARY to 1, Phone.IS_SUPER_PRIMARY to if (isDefault) 1 else 0,
    )

    private fun allow() = shadowOf(application).grantPermissions(Manifest.permission.READ_CONTACTS)

    @Test
    fun `contacts are read with all their numbers, kinds and the default`() = runBlocking {
        allow()
        provider.contacts += contact(1, "a", "Karola Nowak")
        provider.contacts += contact(2, "b", "Bez Numeru")
        provider.contacts += contact(3, "c", null)
        provider.numbers += number("600 100 200", Phone.TYPE_MOBILE)
        provider.numbers += number("2", Phone.TYPE_HOME, isDefault = true)
        provider.numbers += number("3", Phone.TYPE_WORK)
        provider.numbers += number("4", Phone.TYPE_CUSTOM, "Działka")
        provider.numbers += number("5", Phone.TYPE_CUSTOM)
        provider.numbers += number("6", Phone.TYPE_OTHER)
        provider.numbers += number(null, Phone.TYPE_MOBILE)
        assertEquals(
            listOf(
                Contact(
                    ContactReference(1, "a"), "Karola Nowak",
                    listOf(
                        PhoneNumber("600 100 200", NumberKind.Mobile),
                        PhoneNumber("2", NumberKind.Home, isDefault = true),
                        PhoneNumber("3", NumberKind.Work),
                        PhoneNumber("4", NumberKind.Custom("Działka")),
                        PhoneNumber("5", NumberKind.Other),
                        PhoneNumber("6", NumberKind.Other),
                    ),
                ),
                Contact(ContactReference(2, "b"), "Bez Numeru", emptyList()),
            ),
            assertIs<ContactsResult.Read>(contacts.read()).contacts,
        )
        val logged = ShadowLog.getLogs().filter { it.tag == "SystemContacts" }
        assertTrue(logged.isNotEmpty())
        listOf("Karola", "600", "Dzia").forEach { secret -> assertFalse(logged.any { secret in it.msg }) }
    }

    @Test
    fun `a renamed contact is found through Android, and a deleted one is not`() = runBlocking {
        allow()
        provider.contacts += contact(7, "new", "Karola Lis")
        provider.current["old/1"] = 7
        val renamed = ContactReference(1, "old")
        val result = assertIs<ContactsResult.Read>(contacts.read(listOf(renamed, ContactReference(5, "gone"))))
        assertEquals(mapOf(renamed to "Karola Lis"), result.referenced.mapValues { it.value.name })
    }

    @Test
    fun `the chosen contact gives its reference`() = runBlocking {
        allow()
        provider.contacts += contact(7, "key", "Karola Lis")
        provider.current["key/7"] = 7
        val address = "content://com.android.contacts/contacts/lookup/key/7"
        assertEquals(ContactReference(7, "key"), contacts.reference(address))
        assertNull(contacts.reference("content://com.android.contacts/contacts/lookup/none/8"))
        assertNull(contacts.reference("content://nowhere/1"))
    }

    @Test
    fun `without the permission nothing is asked for`() = runBlocking {
        assertEquals(ContactsResult.PermissionMissing, contacts.read())
        assertEquals(0, provider.queries)
    }

    /** In real time, so that the answer cannot come from the time limit. */
    @Test
    fun `a failing provider is unreadable, and only the kind of failure is logged`() = runBlocking {
        allow()
        provider.failure = IllegalStateException("secret")
        assertEquals(ContactsResult.Unreadable, contacts.read())
        withTimeout(5.seconds) {
            while (ShadowLog.getLogs().none { "could not be read" in it.msg }) delay(10.milliseconds)
        }
        assertFalse(ShadowLog.getLogs().any { "secret" in it.msg || "secret" in it.throwable?.message.orEmpty() })
    }

    @Test
    fun `a silent provider is given up on`() = runTest {
        allow()
        provider.hangs = true
        assertEquals(ContactsResult.Unreadable, contacts.read())
    }

    class FakeProvider : ContentProvider() {
        /** Rows by the names of their columns. */
        val contacts = mutableListOf<Map<String, Any?>>()
        val numbers = mutableListOf<Map<String, Any?>>()

        /** The present ID for a lookup key and an earlier ID. */
        val current = mutableMapOf<String, Long>()
        var failure: RuntimeException? = null
        var hangs = false
        val hanging = CountDownLatch(1)
        var queries = 0

        override fun query(
            uri: Uri, columns: Array<String>?, selection: String?, arguments: Array<String>?, order: String?,
        ): Cursor {
            queries++
            if (hangs) hanging.await()
            failure?.let { throw it }
            val path = uri.path.orEmpty()
            val rows = when {
                path.startsWith("/contacts/lookup/") -> {
                    val id = current[path.removePrefix("/contacts/lookup/")]
                    contacts.filter { it[ContactsTable._ID] == id }
                }
                path == "/contacts" -> contacts
                path == "/data/phones" -> numbers
                else -> error("Unexpected query")
            }
            val cursor = MatrixCursor(checkNotNull(columns))
            rows.forEach { row -> cursor.addRow(columns.map(row::getValue)) }
            return cursor
        }

        override fun onCreate() = true

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri = error("OFFKA changes no contacts")

        override fun delete(uri: Uri, selection: String?, arguments: Array<String>?): Int =
            error("OFFKA changes no contacts")

        override fun update(uri: Uri, values: ContentValues?, selection: String?, arguments: Array<String>?): Int =
            error("OFFKA changes no contacts")
    }
}
