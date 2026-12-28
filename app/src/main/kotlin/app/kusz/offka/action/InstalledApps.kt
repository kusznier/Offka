package app.kusz.offka.action

import android.content.Context
import android.content.pm.PackageManager

/** A disabled app counts as not installed. The manifest's `<queries>` must name [packageName]. */
internal fun Context.isInstalled(packageName: String): Boolean = try {
    packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0)).enabled
} catch (_: PackageManager.NameNotFoundException) {
    false
}
