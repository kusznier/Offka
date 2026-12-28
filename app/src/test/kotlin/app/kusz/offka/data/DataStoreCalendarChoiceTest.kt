package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.kusz.offka.core.port.CalendarReference
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.SaveResult
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DataStoreCalendarChoiceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val chosen = CalendarReference(7, "mark")
    private val file by lazy { File(folder.root, "settings.preferences_pb") }

    @Test
    fun `the choice outlasts a restart`() = runBlocking {
        val store = DataStoreCalendarChoice(openSettings { file })
        assertEquals(ChoiceResult.NotChosen, store.read())
        assertEquals(SaveResult.SAVED, store.save(chosen))
        val copy = File(folder.root, "copy.preferences_pb")
        file.copyTo(copy)
        assertEquals(ChoiceResult.Chosen(chosen), DataStoreCalendarChoice(openSettings { copy }).read())
    }

    @Test
    fun `a choice lost with a damaged file is not taken for none`() = runBlocking {
        file.writeText("damaged")
        val store = DataStoreCalendarChoice(openSettings { file })
        assertEquals(ChoiceResult.Unreadable, store.read())
        assertEquals(SaveResult.SAVED, store.save(chosen))
        assertEquals(ChoiceResult.Chosen(chosen), store.read())
    }

    @Test
    fun `an ID without its mark is not trusted`() = runBlocking {
        val settings = openSettings { file }
        settings.edit { it[longPreferencesKey("calendar")] = 7 }
        assertEquals(ChoiceResult.Unreadable, DataStoreCalendarChoice(settings).read())
    }

    @Test
    fun `a failing or silent storage is reported`() = runTest {
        listOf<suspend () -> Nothing>({ throw IOException() }, { awaitCancellation() }).forEach { fail ->
            val store = DataStoreCalendarChoice(BrokenStore(fail))
            assertEquals(ChoiceResult.Unreadable, store.read())
            assertEquals(SaveResult.FAILED, store.save(chosen))
        }
    }

    private class BrokenStore(private val fail: suspend () -> Nothing) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { fail() }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = fail()
    }
}
