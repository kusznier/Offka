package app.kusz.offka.action

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.telecom.TelecomManager
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SystemCallsTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val telecom = application.getSystemService(TelecomManager::class.java)
    private val audio = application.getSystemService(AudioManager::class.java)
    private val calls = SystemCalls(application)

    @Test
    fun `a number is handed to Android as it is, and not logged`() = runTest {
        listOf("+48 600 100 200", "*100#").forEach { number ->
            assertEquals(ActionResult.Started, calls.place(number))
            val call = shadowOf(telecom).allOutgoingCalls.last()
            assertEquals("tel", call.address.scheme)
            assertEquals(number, call.address.schemeSpecificPart)
        }
        assertFalse(ShadowLog.getLogs().any { "600" in it.msg })
    }

    @Test
    fun `a refusal is reported`() = runTest {
        val refusing = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.TELECOM_SERVICE) throw SecurityException("600") else super.getSystemService(name)
        }
        assertEquals(ActionResult.Failed(FailureReason.REFUSED), SystemCalls(refusing).place("600"))
        assertFalse(ShadowLog.getLogs().any { "600" in it.msg })
    }

    @Test
    fun `the permission is read each time`() {
        shadowOf(application).denyPermissions(Manifest.permission.READ_CONTACTS)
        assertFalse(calls.contactsAllowed)
        shadowOf(application).grantPermissions(Manifest.permission.READ_CONTACTS)
        assertTrue(calls.contactsAllowed)
        shadowOf(application).denyPermissions(Manifest.permission.CALL_PHONE)
        assertFalse(calls.allowed)
        shadowOf(application).grantPermissions(Manifest.permission.CALL_PHONE)
        assertTrue(calls.allowed)
    }

    @Test
    fun `the wait ends when a call takes the sound during it`() = runTest {
        audio.mode = AudioManager.MODE_NORMAL
        val wait = launch { calls.awaitSound() }
        runCurrent()
        assertTrue(wait.isActive)
        audio.mode = AudioManager.MODE_IN_CALL
        ShadowLooper.idleMainLooper()
        runCurrent()
        assertTrue(wait.isCompleted)
        assertEquals(0, currentTime)
    }

    @Test
    fun `the wait ends with the call's sound, or after 5 seconds`() = runTest {
        calls.awaitSound()
        assertEquals(5_000, currentTime)
        audio.mode = AudioManager.MODE_IN_CALL
        calls.awaitSound()
        assertEquals(5_000, currentTime)
    }
}
