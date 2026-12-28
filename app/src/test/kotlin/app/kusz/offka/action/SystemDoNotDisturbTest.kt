package app.kusz.offka.action

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.DoNotDisturbOwnership
import app.kusz.offka.core.port.DoNotDisturbReading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class SystemDoNotDisturbTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val manager = application.getSystemService(NotificationManager::class.java)
    private val shadow = shadowOf(manager)
    private val ownership = RecordingOwnership()

    private class RecordingOwnership(var owned: Boolean = false) : DoNotDisturbOwnership {
        val writes = mutableListOf<Boolean>()
        var reads = 0
        var writeSucceeds = true

        override suspend fun read(): Boolean {
            reads++
            return owned
        }

        override suspend fun set(owned: Boolean): Boolean {
            writes += owned
            if (!writeSucceeds) return false
            this.owned = owned
            return true
        }
    }

    private fun dnd(context: Context = application) = SystemDoNotDisturb(context, ownership)

    private fun prepare(access: Boolean = true, filter: Int = NotificationManager.INTERRUPTION_FILTER_ALL) {
        shadow.setNotificationListenerAccessGranted(PlaybackAccessService.component(application), access)
        manager.setInterruptionFilter(filter)
    }

    @Test
    fun `without access to notifications Do Not Disturb stays unchanged`() = runBlocking {
        prepare(access = false)
        assertEquals(DoNotDisturbReading.NoAccess, dnd().read())
        assertEquals(DoNotDisturbOutcome.NO_ACCESS, dnd().set(true))
        assertEquals(DoNotDisturbOutcome.NO_ACCESS, dnd().set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertEquals(emptyList(), ownership.writes)
    }

    @Test
    fun `enabling uses priority and takes ownership only after the phone reports it`() = runBlocking {
        prepare()
        assertEquals(DoNotDisturbOutcome.ENABLED, dnd().set(true))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertEquals(DoNotDisturbReading.State(true), dnd().read())
        assertEquals(listOf(true), ownership.writes)
        assertTrue(ownership.owned)
    }

    @Test
    fun `disabling turns off only what OFFKA turned on`() = runBlocking {
        prepare()
        val control = dnd()
        assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
        ownership.writes.clear()
        assertEquals(DoNotDisturbOutcome.DISABLED, control.set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertEquals(listOf(false), ownership.writes)
        assertFalse(ownership.owned)
    }

    private fun changeFilter(filter: Int) {
        manager.setInterruptionFilter(filter)
        application.sendBroadcast(Intent(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `manual off then priority on between commands belongs to the user`() = runBlocking {
        prepare()
        val control = dnd()
        assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
        changeFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        changeFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        assertEquals(DoNotDisturbOutcome.USER_CONTROLLED, control.set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertFalse(ownership.owned)
    }

    @Test
    fun `the initial priority notification does not revoke our own activation`() = runBlocking {
        prepare()
        val control = dnd()
        assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
        application.sendBroadcast(Intent(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(DoNotDisturbOutcome.DISABLED, control.set(false))
    }

    @Test
    fun `a mode turned on before the process ended can still be turned off`() = runBlocking {
        prepare()
        assertEquals(DoNotDisturbOutcome.ENABLED, dnd().set(true))
        val afterRestart = dnd()
        // Asking for it again changes nothing about whose it is.
        assertEquals(DoNotDisturbOutcome.ENABLED, afterRestart.set(true))
        assertEquals(DoNotDisturbOutcome.DISABLED, afterRestart.set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertFalse(ownership.owned)
    }

    @Test
    fun `a failed disable after a restart can be tried again`() = runBlocking {
        prepare(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        ownership.owned = true
        var lookups = 0
        val vanishing = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.NOTIFICATION_SERVICE && ++lookups == 3) return null
                return super.getSystemService(name)
            }
        }
        val control = dnd(vanishing)
        assertEquals(DoNotDisturbOutcome.FAILED, control.set(false))
        assertTrue(ownership.owned)
        assertEquals(DoNotDisturbOutcome.DISABLED, control.set(false))
        assertFalse(ownership.owned)
    }

    @Test
    fun `a saved flag cannot authorize a disable once the claim was lost in this process`() = runBlocking {
        prepare()
        val control = dnd()
        assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
        changeFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        assertEquals(DoNotDisturbReading.State(false), control.read())
        changeFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        assertTrue(ownership.owned)
        assertEquals(DoNotDisturbOutcome.USER_CONTROLLED, control.set(false))
        assertFalse(ownership.owned)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
    }

    @Test
    fun `a change to alarms or silence invalidates even a live claim`() = runBlocking {
        for (filter in listOf(NotificationManager.INTERRUPTION_FILTER_ALARMS, NotificationManager.INTERRUPTION_FILTER_NONE)) {
            prepare()
            val control = dnd()
            assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
            manager.setInterruptionFilter(filter)
            assertEquals(DoNotDisturbOutcome.USER_CONTROLLED, control.set(false))
            assertEquals(filter, manager.currentInterruptionFilter)
            assertFalse(ownership.owned)
        }
    }

    @Test
    fun `unreadable result after switching off never restores ownership of a later manual activation`() = runBlocking {
        prepare()
        var hideAfterOff = false
        val context = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.NOTIFICATION_SERVICE && hideAfterOff &&
                    manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
                ) throw IllegalStateException()
                return super.getSystemService(name)
            }
        }
        val control = dnd(context)
        assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
        hideAfterOff = true
        assertEquals(DoNotDisturbOutcome.FAILED, control.set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertEquals(listOf(true, false), ownership.writes)
        hideAfterOff = false
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        assertEquals(DoNotDisturbOutcome.USER_CONTROLLED, control.set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
    }

    @Test
    fun `already off stays off and claims nothing`() = runBlocking {
        prepare()
        ownership.owned = true
        assertEquals(DoNotDisturbOutcome.ALREADY_OFF, dnd().set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertEquals(listOf(false), ownership.writes)
        assertFalse(ownership.owned)
    }

    @Test
    fun `a mode turned on by the user is not turned off`() = runBlocking {
        prepare(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        ownership.owned = false
        assertEquals(DoNotDisturbOutcome.USER_CONTROLLED, dnd().set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertEquals(emptyList(), ownership.writes)
        assertFalse(ownership.owned)
        assertEquals(1, ownership.reads)
    }

    @Test
    fun `a mode already on is left as the phone set it and claims nothing`() = runBlocking {
        prepare(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        ownership.owned = false
        assertEquals(DoNotDisturbOutcome.ENABLED, dnd().set(true))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertEquals(emptyList(), ownership.writes)
        assertFalse(ownership.owned)
    }

    @Test
    fun `when ownership cannot be stored, enabling rolls back`() = runBlocking {
        prepare()
        ownership.writeSucceeds = false
        assertEquals(DoNotDisturbOutcome.FAILED, dnd().set(true))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertEquals(listOf(true), ownership.writes)
        assertFalse(ownership.owned)
    }

    @Test
    fun `when ownership cannot be cleared, disabling leaves the mode on`() = runBlocking {
        prepare()
        val control = dnd()
        assertEquals(DoNotDisturbOutcome.ENABLED, control.set(true))
        ownership.writes.clear()
        ownership.writeSucceeds = false
        assertEquals(DoNotDisturbOutcome.FAILED, control.set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertEquals(listOf(false), ownership.writes)
        assertTrue(ownership.owned)
    }

    @Test
    fun `when ownership cannot be cleared while already off, off is still reported`() = runBlocking {
        prepare()
        ownership.owned = true
        ownership.writeSucceeds = false
        assertEquals(DoNotDisturbOutcome.ALREADY_OFF, dnd().set(false))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        assertEquals(listOf(false), ownership.writes)
    }

    @Test
    fun `total silence and alarms only count as on and are never overwritten`() = runBlocking {
        listOf(
            NotificationManager.INTERRUPTION_FILTER_ALARMS,
            NotificationManager.INTERRUPTION_FILTER_NONE,
        ).forEach { filter ->
            ownership.owned = false
            prepare(filter = filter)
            assertEquals(DoNotDisturbReading.State(true), dnd().read(), "$filter")
            assertEquals(DoNotDisturbOutcome.ENABLED, dnd().set(true), "$filter")
            assertEquals(filter, manager.currentInterruptionFilter, "$filter")
            assertEquals(emptyList(), ownership.writes, "$filter")
            assertEquals(DoNotDisturbOutcome.USER_CONTROLLED, dnd().set(false), "$filter")
            assertEquals(filter, manager.currentInterruptionFilter, "$filter")
        }
    }

    @Test
    fun `a service that vanishes after the access check fails`() = runBlocking {
        prepare()
        var lookups = 0
        val vanishing = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.NOTIFICATION_SERVICE && ++lookups > 1) return null
                return super.getSystemService(name)
            }
        }
        assertEquals(DoNotDisturbOutcome.FAILED, dnd(vanishing).set(true))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
    }

    @Test
    fun `the log holds only the outcome, never a number`() = runBlocking {
        prepare()
        val control = dnd()
        control.set(true)
        control.set(false)
        control.set(false)
        ownership.owned = false
        prepare(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        dnd().set(false)
        prepare(access = false)
        dnd().set(true)
        val logged = ShadowLog.getLogs().filter { it.tag == "DoNotDisturb" }.map { it.msg.orEmpty() }
        assertTrue("Do Not Disturb on: enabled" in logged, "$logged")
        assertTrue("Do Not Disturb off: disabled" in logged, "$logged")
        assertTrue("Do Not Disturb off: already off" in logged, "$logged")
        assertTrue("Do Not Disturb off: user controlled" in logged, "$logged")
        assertTrue("Do Not Disturb no access" in logged, "$logged")
        assertFalse(logged.any { message -> message.any(Char::isDigit) })
    }
}
