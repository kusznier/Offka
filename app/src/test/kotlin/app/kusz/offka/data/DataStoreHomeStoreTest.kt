package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.HomeResult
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

class DataStoreHomeStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val home = checkNotNull(Coordinates.of(50.0614, 19.9366))
    private val other = checkNotNull(Coordinates.of(-33.5, -70.25))
    private val file by lazy { File(folder.root, "settings.preferences_pb") }

    @Test
    fun `home is kept exactly and replaced by the next one`() = runBlocking {
        val store = DataStoreHomeStore(openSettings { file })
        assertEquals(HomeResult.NotSaved, store.read())
        listOf(home, other).forEach {
            assertEquals(SaveResult.SAVED, store.save(it))
            assertEquals(HomeResult.Saved(it), store.read())
        }
        // The file itself, as after a restart of the app.
        val copy = File(folder.root, "copy.preferences_pb")
        file.copyTo(copy)
        assertEquals(HomeResult.Saved(other), DataStoreHomeStore(openSettings { copy }).read())
    }

    @Test
    fun `a damaged file is reported, also later, until home is saved again`() = runBlocking {
        file.writeBytes(ByteArray(64) { 0x7F })
        val store = DataStoreHomeStore(openSettings { file })
        repeat(2) { assertEquals(HomeResult.Unreadable, store.read()) }
        assertEquals(SaveResult.SAVED, store.save(home))
        assertEquals(HomeResult.Saved(home), store.read())
    }

    @Test
    fun `a failing storage is reported`() = runTest {
        val store = DataStoreHomeStore(BrokenStore { throw IOException() })
        assertEquals(HomeResult.Unreadable, store.read())
        assertEquals(SaveResult.FAILED, store.save(home))
    }

    @Test
    fun `a storage that never answers is given up`() = runTest {
        val store = DataStoreHomeStore(BrokenStore { awaitCancellation() })
        assertEquals(HomeResult.Unreadable, store.read())
        assertEquals(SaveResult.FAILED, store.save(home))
    }

    private class BrokenStore(private val fail: suspend () -> Nothing) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { fail() }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = fail()
    }
}
