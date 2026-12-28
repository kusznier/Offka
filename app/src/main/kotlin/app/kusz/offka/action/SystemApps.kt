package app.kusz.offka.action

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import app.kusz.offka.Log
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppOpener
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.OpeningResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** The phone's apps with an icon. Reads and opens them as its list of apps does. Main thread only. */
class SystemApps(
    private val context: Context,
    private val timeLimit: Duration = 5.seconds,
    private val loadLabel: (ActivityInfo) -> CharSequence = { it.loadLabel(context.packageManager) },
) : Apps, AppOpener {
    /** Not the caller's, because reading cannot be interrupted, and the caller must not wait for its end. */
    private val reads = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Apps would open behind the lock screen. Any lock counts, also one without a PIN. */
    override val needsUnlock: Boolean
        get() = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override suspend fun read(): List<App>? {
        val started = TimeSource.Monotonic.markNow()
        val read = reads.async { readAll() }
        val apps = try {
            withTimeoutOrNull(timeLimit) { read.await() }
        } finally {
            // Only keeps a read that has not begun from being made.
            read.cancel()
        }
        Log.i(TAG, "Apps: ${apps?.size ?: "unreadable"} in ${started.elapsedNow().inWholeMilliseconds} ms")
        return apps
    }

    private fun readAll(): List<App>? = try {
        context.packageManager.queryIntentActivities(launcherIntent(), PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo }
            .filter { it.packageName != context.packageName }
            .mapNotNull { info ->
                label(info)?.let { App(ComponentName(info.packageName, info.name).flattenToString(), it) }
            }
            // An app can have two icons with one name.
            .distinctBy { ComponentName.unflattenFromString(it.id)?.packageName to it.name }
    } catch (e: RuntimeException) {
        Log.w(TAG, "The apps could not be read: ${e.javaClass.simpleName}")
        null
    }

    /** Null if it cannot be loaded, as while the app is being updated. The others are still wanted. */
    private fun label(info: ActivityInfo): String? = try {
        // As Android itself does it for an app without a name.
        loadLabel(info).toString().trim().ifEmpty { info.packageName }
    } catch (e: RuntimeException) {
        Log.w(TAG, "The name of an app could not be read: ${e.javaClass.simpleName}")
        null
    }

    /** Does not suspend, so that the answer's audio focus is requested while OFFKA is still on the screen. */
    override suspend fun open(app: App): OpeningResult {
        val result = if (needsUnlock) OpeningResult.NeedsUnlock else launch(app)
        Log.i(TAG, "App launch: $result")
        return result
    }

    private fun launch(app: App): OpeningResult = try {
        context.startActivity(
            launcherIntent()
                .setComponent(ComponentName.unflattenFromString(app.id))
                // As a list of apps does it: an app that is already running comes back as it was left.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        )
        OpeningResult.Opened(app.name)
    } catch (e: RuntimeException) {
        Log.w(TAG, "The app could not be opened: ${e.javaClass.simpleName}")
        OpeningResult.Failed(FailureReason.REFUSED)
    }

    private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    private companion object {
        const val TAG = "SystemApps"
    }
}
