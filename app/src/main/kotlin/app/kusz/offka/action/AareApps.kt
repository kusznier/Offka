package app.kusz.offka.action

import android.content.Context
import app.kusz.offka.ExternalApps.Aare
import app.kusz.offka.Log
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppOpener
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.OpeningResult

/** Has AARE open apps on the car's screen, by their names. */
class AareApps(context: Context) : AppOpener {
    private val aare = AareTools(context)

    /** Nothing opens on the phone. */
    override val needsUnlock get() = false

    override suspend fun open(app: App): OpeningResult {
        val result = if (app.name.trim().lowercase() in Aare.OWN_SCREENS) {
            // AARE would open a screen of its own instead.
            OpeningResult.Failed(FailureReason.NOT_IN_CAR)
        } else {
            result(aare.run(Aare.OPEN_TOOL, Aare.WHAT, app.name))
        }
        Log.i(TAG, "AARE app: $result")
        return result
    }

    private fun result(reply: AareReply): OpeningResult = when (reply) {
        is AareReply.Done -> {
            val opened = reply.result.removeSuffix(Aare.OPENED_SUFFIX)
            if (opened == reply.result || opened.isBlank()) {
                OpeningResult.OpenedUnknown
            } else {
                OpeningResult.Opened(opened)
            }
        }
        is AareReply.Refused -> OpeningResult.Failed(
            if (reply.error.startsWith(Aare.NO_APP_PREFIX)) FailureReason.NOT_IN_CAR else FailureReason.CAR_REFUSED,
        )
        is AareReply.Failed -> OpeningResult.Failed(reply.reason)
    }

    private companion object {
        const val TAG = "AareApps"
    }
}
