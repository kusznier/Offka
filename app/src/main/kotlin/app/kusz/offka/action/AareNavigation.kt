package app.kusz.offka.action

import android.content.Context
import app.kusz.offka.ExternalApps.Aare
import app.kusz.offka.Log
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.NavigationTarget

/** Has AARE open routes in the car's navigation app. */
class AareNavigation(context: Context) : Navigation {
    private val aare = AareTools(context)

    override suspend fun navigate(target: NavigationTarget): ActionResult {
        val result = when (val reply = aare.run(Aare.NAVIGATE_TOOL, Aare.DESTINATION, target.destination)) {
            is AareReply.Done -> ActionResult.Started
            is AareReply.Refused -> ActionResult.Failed(FailureReason.CAR_REFUSED)
            is AareReply.Failed -> ActionResult.Failed(reply.reason)
        }
        Log.i(TAG, "AARE navigation: $result")
        return result
    }

    private val NavigationTarget.destination: String
        get() = when (this) {
            is NavigationTarget.Point -> with(coordinates) { "$latitudeText,$longitudeText" }
            is NavigationTarget.Search -> text
        }

    private companion object {
        const val TAG = "AareNavigation"
    }
}
