package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DataStoreContactNamesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "settings.preferences_pb") }
    private val names = listOf(
        RememberedName("do", "Karoli", ContactReference(12, "0r3-2A4C.1234i5")),
        RememberedName(null, "Żółta\nłódź", ContactReference(-1, "")),
    )

    @Test
    fun `names outlast a restart, next to home`() = runBlocking {
        val home = checkNotNull(Coordinates.of(50.0614, 19.9366))
        val settings = openSettings { file }
        val store = DataStoreContactNames(settings)
        assertEquals(emptyList(), store.read())
        assertEquals(SaveResult.SAVED, DataStoreHomeStore(settings).save(home))
        assertEquals(SaveResult.SAVED, store.update { it + names })
        // The file itself, as after a restart of the app.
        val copy = File(folder.root, "copy.preferences_pb")
        file.copyTo(copy)
        val restarted = openSettings { copy }
        assertEquals(names.toSet(), DataStoreContactNames(restarted).read()?.toSet())
        assertEquals(HomeResult.Saved(home), DataStoreHomeStore(restarted).read())
        assertEquals(SaveResult.SAVED, store.update { it - names.first() })
        assertEquals(names.drop(1), store.read())
    }

    @Test
    fun `a failing or silent storage is reported`() = runTest {
        listOf<suspend () -> Nothing>({ throw IOException() }, { awaitCancellation() }).forEach { fail ->
            val store = DataStoreContactNames(BrokenStore(fail))
            assertNull(store.read())
            assertEquals(SaveResult.FAILED, store.update { it })
        }
    }

    private class BrokenStore(private val fail: suspend () -> Nothing) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { fail() }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = fail()
    }
}
