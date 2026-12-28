package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class DataStoreAppNamesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "settings.preferences_pb") }
    private val names = listOf(
        AppName("audiobooki", "org.shelf/org.shelf.Main"),
        AppName("Żółta\nłódź", "a/b"),
    )

    @Test
    fun `names outlast a restart, next to those of contacts`() = runBlocking {
        val ofContact = RememberedName("do", "Karoli", ContactReference(12, "key"))
        val settings = openSettings { file }
        val store = DataStoreAppNames(settings)
        assertEquals(emptyList(), store.read())
        assertEquals(SaveResult.SAVED, DataStoreContactNames(settings).update { it + ofContact })
        assertEquals(SaveResult.SAVED, store.update { it + names })
        // The file itself, as after a restart of the app.
        val copy = File(folder.root, "copy.preferences_pb")
        file.copyTo(copy)
        val restarted = openSettings { copy }
        assertEquals(names.toSet(), DataStoreAppNames(restarted).read()?.toSet())
        assertEquals(listOf(ofContact), DataStoreContactNames(restarted).read())
        assertEquals(SaveResult.SAVED, store.update { it - names.first() })
        assertEquals(names.drop(1), store.read())
    }

    /** The stored texts must not change, or an update of OFFKA would lose the names. */
    @Test
    fun `the format stays, and what cannot be read is counted in the log and kept`() = runBlocking {
        val settings = openSettings { file }
        val ofApps = stringSetPreferencesKey("app_names")
        val ofContacts = stringSetPreferencesKey("contact_names")
        settings.edit {
            it[ofApps] = setOf("org.shelf/org.shelf.Main\naudiobooki", "secret")
            it[ofContacts] = setOf("12\nkey\ndo\nKaroli", "secret\nkey\ndo\nKaro")
        }
        val apps = DataStoreAppNames(settings)
        val contacts = DataStoreContactNames(settings)
        assertEquals(names.take(1), apps.read())
        val karoli = RememberedName("do", "Karoli", ContactReference(12, "key"))
        assertEquals(listOf(karoli), contacts.read())
        val warnings = ShadowLog.getLogs().filter { "Unreadable" in it.msg }
        assertEquals(listOf("AppNames", "ContactNames"), warnings.map { it.tag })
        assertEquals(setOf("Unreadable names: 1"), warnings.map { it.msg }.toSet())
        apps.update { listOf(AppName("książki", "a/b")) }
        contacts.update { listOf(RememberedName(null, "Ala", ContactReference(1, "x"))) }
        val stored = settings.data.first()
        assertEquals(setOf("a/b\nksiążki", "secret"), stored[ofApps])
        assertEquals(setOf("1\nx\n\nAla", "secret\nkey\ndo\nKaro"), stored[ofContacts])
    }

    @Test
    fun `a failing or silent storage is reported`() = runTest {
        listOf<suspend () -> Nothing>({ throw IOException() }, { awaitCancellation() }).forEach { fail ->
            val store = DataStoreAppNames(BrokenStore(fail))
            assertNull(store.read())
            assertEquals(SaveResult.FAILED, store.update { it })
        }
    }

    private class BrokenStore(private val fail: suspend () -> Nothing) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { fail() }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = fail()
    }
}
