package app.kusz.offka.surface

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import app.kusz.offka.Log

/** Opens Android's settings of OFFKA, where permissions are changed. */
internal fun Activity.openAppSettings() = openScreen(
    "App settings",
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

/** Opens a screen that may not exist on this phone. [name] is for the log. A null [intent] is a missing screen. */
internal fun Activity.openScreen(name: String, intent: Intent?) {
    try {
        startActivity(intent ?: throw ActivityNotFoundException())
    } catch (_: ActivityNotFoundException) {
        Log.w(TAG, "$name: not available")
    } catch (_: SecurityException) {
        Log.w(TAG, "$name: not open to other apps")
    }
}

private const val TAG = "AppSettings"
