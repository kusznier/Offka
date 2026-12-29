package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.options.WakeMode
import app.kusz.offka.core.port.SaveResult
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DataStoreOptionsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "settings.preferences_pb") }

    private val changed = Options(
        lockBehavior = LockBehavior.NO_PERSONAL,
        carBypassLock = false,
        calls = false,
        callback = true,
        calendarAndReminders = false,
        musicAndPlayback = false,
        apps = false,
        messages = true,
        notificationApps = setOf("org.example.one", "org.example.two"),
        closePanelAfterGlance = false,
        spokenAnswers = false,
        startSound = false,
        soundAfterAnswer = false,
    )

    @Test
    fun `an empty file gives the first values`() = runBlocking {
        val store = DataStoreOptions(openSettings { file })
        assertEquals(OptionsResult.Read(Options()), store.read())
        assertEquals(LockBehavior.ALL, Options().lockBehavior)
        assertEquals(true, Options().carBypassLock)
        assertEquals(true, Options().calls)
        assertEquals(false, Options().callback)
        assertEquals(true, Options().calendarAndReminders)
        assertEquals(true, Options().musicAndPlayback)
        assertEquals(true, Options().apps)
        assertEquals(false, Options().messages)
        assertEquals(true, Options().closePanelAfterGlance)
        assertEquals(true, Options().spokenAnswers)
        assertEquals(true, Options().startSound)
    }

    @Test
    fun `every option stays saved, and outlasts a restart`() = runBlocking {
        val store = DataStoreOptions(openSettings { file })
        assertEquals(SaveResult.SAVED, store.save(changed))
        assertEquals(OptionsResult.Read(changed), store.read())
        // The file itself, as after a restart of the app.
        val copy = File(folder.root, "copy.preferences_pb")
        file.copyTo(copy)
        assertEquals(OptionsResult.Read(changed), DataStoreOptions(openSettings { copy }).read())
        assertEquals(SaveResult.SAVED, store.save(Options()))
        assertEquals(OptionsResult.Read(Options()), store.read())
    }

    @Test
    fun `the former callback switch is the switch of calling back`() = runBlocking {
        val settings = openSettings { file }
        settings.edit { it[booleanPreferencesKey("callback_enabled")] = true }
        val store = DataStoreOptions(settings)
        assertEquals(OptionsResult.Read(Options(callback = true)), store.read())
        assertEquals(SaveResult.SAVED, store.save(Options(callback = false)))
        assertEquals(OptionsResult.Read(Options()), store.read())
    }

    @Test
    fun `each wake mode outlasts a restart`() = runBlocking {
        for (mode in listOf(WakeMode.CHARGING, WakeMode.ALWAYS)) {
            val file = File(folder.root, "$mode.preferences_pb")
            val store = DataStoreOptions(openSettings { file })
            assertEquals(SaveResult.SAVED, store.save(Options(wakeMode = mode)))
            val copy = File(folder.root, "copy-$mode.preferences_pb")
            file.copyTo(copy)
            assertEquals(OptionsResult.Read(Options(wakeMode = mode)), DataStoreOptions(openSettings { copy }).read())
        }
    }

    @Test
    fun `an unknown wake mode is off`() = runBlocking {
        val settings = openSettings { file }
        settings.edit { it[stringPreferencesKey("wake_mode")] = "SOMETHING_NEW" }
        assertEquals(OptionsResult.Read(Options()), DataStoreOptions(settings).read())
    }

    @Test
    fun `the former wake switch is ignored and removed on save`() = runBlocking {
        val settings = openSettings { file }
        val old = booleanPreferencesKey("wake_diagnostics")
        settings.edit { it[old] = true }
        val store = DataStoreOptions(settings)
        assertEquals(OptionsResult.Read(Options()), store.read())
        assertEquals(SaveResult.SAVED, store.save(Options()))
        assertEquals(null, settings.data.first()[old])
    }

    @Test
    fun `an unknown lock behavior is unreadable, not more open`() = runBlocking {
        val settings = openSettings { file }
        settings.edit { it[stringPreferencesKey("lock_behavior")] = "SOMETHING_NEW" }
        val store = DataStoreOptions(settings)
        repeat(2) { assertEquals(OptionsResult.Unreadable, store.read()) }
        assertEquals(SaveResult.SAVED, store.save(Options()))
        assertEquals(OptionsResult.Read(Options()), store.read())
    }

    @Test
    fun `a damaged file is reported, also later, until options are saved again`() = runBlocking {
        file.writeBytes(ByteArray(64) { 0x7F })
        val store = DataStoreOptions(openSettings { file })
        repeat(2) { assertEquals(OptionsResult.Unreadable, store.read()) }
        assertEquals(SaveResult.SAVED, store.save(changed))
        assertEquals(OptionsResult.Read(changed), store.read())
    }

    @Test
    fun `a failing storage is reported`() = runTest {
        val store = DataStoreOptions(BrokenStore { throw IOException() })
        assertEquals(OptionsResult.Unreadable, store.read())
        assertEquals(SaveResult.FAILED, store.save(changed))
    }

    @Test
    fun `a storage that never answers is given up`() = runTest {
        val store = DataStoreOptions(BrokenStore { awaitCancellation() })
        assertEquals(OptionsResult.Unreadable, store.read())
        assertEquals(SaveResult.FAILED, store.save(changed))
    }

    private class BrokenStore(private val fail: suspend () -> Nothing) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { fail() }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = fail()
    }
}
