package app.kusz.offka.action

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.telecom.TelecomManager
import app.kusz.offka.Log
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.Calls
import app.kusz.offka.core.port.FailureReason
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Has Android place calls, which works over the lock screen too. Main thread only. */
class SystemCalls(private val context: Context) : Calls {
    private val audio = context.getSystemService(AudioManager::class.java)

    override val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    override val contactsAllowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Does not suspend, so that nothing can come between the call and what is remembered about it. */
    override suspend fun place(number: String): ActionResult {
        val result = call(number)
        Log.i(TAG, "Call: $result")
        return result
    }

    private fun call(number: String): ActionResult = try {
        val telecom = context.getSystemService(TelecomManager::class.java)
        if (telecom == null) {
            ActionResult.Failed(FailureReason.REFUSED)
        } else {
            telecom.placeCall(Uri.fromParts("tel", number, null), null)
            ActionResult.Started
        }
    } catch (_: SecurityException) {
        // The permission was withdrawn in the meantime. The message can hold the number.
        ActionResult.Failed(FailureReason.REFUSED)
    } catch (e: RuntimeException) {
        Log.w(TAG, "The call could not be placed: ${e.javaClass.simpleName}")
        ActionResult.Failed(FailureReason.REFUSED)
    }

    override suspend fun awaitSound() {
        val inTime = withTimeoutOrNull(SOUND_TIMEOUT) { soundTaken() } != null
        Log.i(TAG, if (inTime) "The call has the sound" else "No call has taken the sound in time")
    }

    /** Android takes the sound from the others before it changes the mode. */
    private suspend fun soundTaken() = suspendCancellableCoroutine { caller ->
        val listener = object : AudioManager.OnModeChangedListener {
            override fun onModeChanged(mode: Int) {
                if (mode == AudioManager.MODE_NORMAL || !caller.isActive) return
                audio.removeOnModeChangedListener(this)
                caller.resume(Unit)
            }
        }
        audio.addOnModeChangedListener(context.mainExecutor, listener)
        caller.invokeOnCancellation { audio.removeOnModeChangedListener(listener) }
        // The change may have come before the listener.
        listener.onModeChanged(audio.mode)
    }

    internal companion object {
        private const val TAG = "SystemCalls"
        val SOUND_TIMEOUT = 5.seconds
    }
}
