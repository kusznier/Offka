package app.kusz.offka.action

import android.content.Context
import android.net.Uri
import android.os.RemoteException
import app.kusz.offka.ExternalApps.Aare
import app.kusz.offka.Log
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ReadinessCheck
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** Whether AARE is there and takes commands from OFFKA. Works without a car, and AARE carries out nothing. */
class AareCheck(private val context: Context, private val timeLimit: Duration = 5.seconds) : ReadinessCheck {
    /** Not the caller's, because a call to AARE cannot be interrupted, and the caller must not wait for its end. */
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun check(): CheckResult {
        if (!context.isInstalled(Aare.PACKAGE)) return CheckResult.APP_MISSING
        val call = calls.async { askForTools() }
        return try {
            withTimeoutOrNull(timeLimit) { call.await() } ?: CheckResult.NOT_CHECKED
        } finally {
            // Only keeps a call that has not begun from being made.
            call.cancel()
        }
    }

    /** AARE lists its tools only to its assistant. */
    private fun askForTools(): CheckResult = try {
        // Unstable, or Android would end OFFKA too if AARE's process died during the call.
        val client = context.contentResolver.acquireUnstableContentProviderClient(Uri.parse(Aare.CAR_PROVIDER_URI))
        val reply = client?.use { it.call(Aare.TOOLS_METHOD, null, null) }
        if (reply != null) CheckResult.READY else CheckResult.NOT_CHECKED
    } catch (_: SecurityException) {
        CheckResult.NOT_SET_UP
    } catch (e: RemoteException) {
        // AARE's process died.
        failed(e)
    } catch (e: RuntimeException) {
        failed(e)
    }

    private fun failed(e: Exception): CheckResult {
        Log.w(TAG, "AARE could not be asked: ${e.javaClass.simpleName}")
        return CheckResult.NOT_CHECKED
    }

    private companion object {
        const val TAG = "AareCheck"
    }
}
