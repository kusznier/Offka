package app.kusz.offka.action

import android.content.ComponentName
import android.content.Context
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import app.kusz.offka.ExternalApps.ArchiveTune
import app.kusz.offka.Log
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Music
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Searches in ArchiveTune through its media session, without opening any screen. Never logs what is searched for.
 * Main thread only.
 */
class ArchiveTuneMusic(private val context: Context, private val timeLimit: Duration = 15.seconds) : Music {

    override val available get() = obstacle == null

    /** What keeps ArchiveTune from being asked. */
    private val obstacle: FailureReason?
        get() = when {
            !context.isInstalled(ArchiveTune.PACKAGE) -> FailureReason.APP_MISSING
            // ArchiveTune takes commands only from apps with this access.
            !context.notificationAccessGranted() -> FailureReason.NO_NOTIFICATION_ACCESS
            else -> null
        }

    override suspend fun play(name: String): ActionResult {
        val obstacle = obstacle
        val result = when {
            obstacle != null -> ActionResult.Failed(obstacle)
            withTimeoutOrNull(timeLimit) { searchAndPlay(name) } == true -> ActionResult.Started
            else -> ActionResult.Failed(FailureReason.NOT_STARTED)
        }
        Log.i(TAG, "Requested music: $result")
        return result
    }

    /** Returns once ArchiveTune plays, or false if it cannot be reached. */
    private suspend fun searchAndPlay(name: String): Boolean {
        val connected = CompletableDeferred<MediaSession.Token?>()
        val browser = browser(connected)
        try {
            // Also starts ArchiveTune if it is closed. Staying connected keeps it alive until it plays.
            browser.connect()
            val player = MediaController(context, connected.await() ?: return false)
            // It has lost the sound for good, but may not have noticed yet. What it played before must not be taken
            // for the requested music.
            if (player.isActive) {
                player.transportControls.pause()
                waitUntil { !player.isActive }
            }
            player.transportControls.playFromSearch(name, null)
            waitUntil { player.playbackState?.state == PlaybackState.STATE_PLAYING }
            return true
        } finally {
            browser.disconnect()
        }
    }

    /** Completes [connected] with ArchiveTune's session, or with null if it refuses or has no such service. */
    private fun browser(connected: CompletableDeferred<MediaSession.Token?>): MediaBrowser {
        lateinit var browser: MediaBrowser
        val callback = object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                connected.complete(browser.sessionToken)
            }

            override fun onConnectionFailed() {
                connected.complete(null)
            }
        }
        val service = ComponentName(ArchiveTune.PACKAGE, ArchiveTune.PLAYBACK_SERVICE)
        browser = MediaBrowser(context, service, callback, null)
        return browser
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        while (!condition()) delay(LOOK_INTERVAL)
    }

    /** Playing, or about to. */
    private val MediaController.isActive get() = playbackState?.isActive == true

    private companion object {
        const val TAG = "Music"
        val LOOK_INTERVAL = 200.milliseconds
    }
}
