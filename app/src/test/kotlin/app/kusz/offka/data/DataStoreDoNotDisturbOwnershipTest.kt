package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Rule
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreDoNotDisturbOwnershipTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "settings.preferences_pb") }

    @Test
    fun `ownership is off until claimed, and outlasts a restart`() = runBlocking {
        val ownership = DataStoreDoNotDisturbOwnership(openSettings { file })
        assertFalse(ownership.read())
        assertTrue(ownership.set(true))
        assertTrue(ownership.read())
        val copy = File(folder.root, "copy.preferences_pb")
        file.copyTo(copy)
        assertTrue(DataStoreDoNotDisturbOwnership(openSettings { copy }).read())
        assertTrue(ownership.set(false))
        assertFalse(ownership.read())
    }

    @Test
    fun `a damaged file claims nothing, and can be written again`() = runBlocking {
        file.writeText("damaged")
        val ownership = DataStoreDoNotDisturbOwnership(openSettings { file })
        assertFalse(ownership.read())
        assertTrue(ownership.set(true))
        assertTrue(ownership.read())
    }

    @Test
    fun `a failing or silent storage claims nothing and reports failure`() = runTest {
        listOf<suspend () -> Nothing>(
            { throw IOException() },
            { throw Exception("storage failed") },
            { awaitCancellation() },
        ).forEach { fail ->
            val ownership = DataStoreDoNotDisturbOwnership(BrokenStore(fail))
            assertFalse(ownership.read())
            assertFalse(ownership.set(true))
        }
    }

    @Test
    fun `outer cancellation is propagated from read and write`() = runTest {
        val ownership = DataStoreDoNotDisturbOwnership(BrokenStore { awaitCancellation() })
        listOf<suspend () -> Unit>(
            { ownership.read() },
            { ownership.set(true) },
        ).forEach { call ->
            var cancelled = false
            val job = launch {
                try {
                    call()
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                }
            }
            runCurrent()
            job.cancelAndJoin()
            assertTrue(cancelled)
        }
    }

    private class BrokenStore(private val fail: suspend () -> Nothing) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { fail() }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = fail()
    }
}
