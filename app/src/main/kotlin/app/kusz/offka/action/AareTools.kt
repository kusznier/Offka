package app.kusz.offka.action

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.RemoteException
import app.kusz.offka.ExternalApps.Aare
import app.kusz.offka.Log
import app.kusz.offka.core.port.FailureReason
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/** What AARE answered. Printing it reveals nothing. */
internal sealed interface AareReply {
    /** AARE did it, and says [result] about it. */
    class Done(val result: String) : AareReply

    /** AARE did not do it, and says why in [error]. */
    class Refused(val error: String) : AareReply

    /** There was no such answer. */
    class Failed(val reason: FailureReason) : AareReply
}

/** Has AARE use one of its tools in the car. Nothing opens on the phone, so its lock does not matter. */
internal class AareTools(private val context: Context, private val timeLimit: Duration = 5.seconds) {
    /** Not the caller's, because a call to AARE cannot be interrupted, and the caller must not wait for its end. */
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Uses [tool] with [value] as its only [argument]. */
    suspend fun run(tool: String, argument: String, value: String): AareReply {
        val call = calls.async { call(tool, JSONObject().put(argument, value).toString()) }
        return try {
            withTimeoutOrNull(timeLimit) { call.await() } ?: AareReply.Failed(FailureReason.CAR_SILENT)
        } finally {
            // Only keeps a call that has not begun from being made.
            call.cancel()
        }
    }

    private fun call(tool: String, arguments: String): AareReply = try {
        // Unstable, or Android would end OFFKA too if AARE's process died during the call. Null without AARE.
        val client = context.contentResolver.acquireUnstableContentProviderClient(Uri.parse(Aare.CAR_PROVIDER_URI))
        val reply = client?.use {
            it.call(Aare.RUN_METHOD, tool, Bundle().apply { putString(Aare.ARGUMENTS, arguments) })
        }
        val json = reply?.getString(Aare.RESULT)?.let(::JSONObject)
        when {
            json == null -> AareReply.Failed(FailureReason.CAR_REFUSED)
            json.opt(Aare.OK) == true -> AareReply.Done(json.optString(Aare.OK_RESULT))
            else -> AareReply.Refused(json.optString(Aare.ERROR))
        }
    } catch (_: SecurityException) {
        AareReply.Failed(FailureReason.NOT_CAR_ASSISTANT)
    } catch (e: JSONException) {
        refused(e)
    } catch (e: RemoteException) {
        // AARE's process died.
        refused(e)
    } catch (e: RuntimeException) {
        refused(e)
    }

    /** Names only the kind of [e]: its message can hold AARE's reply. */
    private fun refused(e: Exception): AareReply {
        Log.w(TAG, "AARE could not be used: ${e.javaClass.simpleName}")
        return AareReply.Failed(FailureReason.CAR_REFUSED)
    }

    private companion object {
        const val TAG = "AareTools"
    }
}
