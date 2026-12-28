package app.kusz.offka.action

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.kusz.offka.ExternalApps
import app.kusz.offka.Log
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.NavigationTarget

/** Opens routes in Vela, and never in another app that accepts the same link. Main thread only. */
class VelaNavigation(private val context: Context) : Navigation {
    /** Does not suspend, so that the answer's audio focus is requested while OFFKA is still on the screen. */
    override suspend fun navigate(target: NavigationTarget): ActionResult {
        val result = open(target)
        // Together with the recognizer's log this gives the time to the launch.
        Log.i(TAG, "Vela launch: $result")
        return result
    }

    private fun open(target: NavigationTarget): ActionResult {
        if (!context.isInstalled(ExternalApps.Vela.PACKAGE)) return ActionResult.Failed(FailureReason.APP_MISSING)
        // Vela would open behind the lock screen. Any lock counts, also one without a PIN.
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return ActionResult.NeedsUnlock
        return try {
            context.startActivity(navigationIntent(target))
            ActionResult.Started
        } catch (e: RuntimeException) {
            Log.w(TAG, "Vela could not be opened: ${e.javaClass.simpleName}")
            ActionResult.Failed(FailureReason.REFUSED)
        }
    }

    private fun navigationIntent(target: NavigationTarget): Intent {
        val query = when (target) {
            is NavigationTarget.Point -> with(target.coordinates) { "$latitudeText,$longitudeText" }
            is NavigationTarget.Search -> Uri.encode(target.text)
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(ExternalApps.Vela.NAVIGATION_URI_PREFIX + query))
            .setPackage(ExternalApps.Vela.PACKAGE)
            // Required when starting from the application instead of an activity.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private companion object {
        const val TAG = "VelaNavigation"
    }
}
