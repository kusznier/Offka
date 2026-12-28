package app.kusz.offka.action

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaController.PlaybackInfo
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.view.KeyEvent
import app.kusz.offka.Log
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Playback
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.PlaybackReading
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Controls players through their media sessions. Logs neither their names nor what they play. Main thread only. */
class SystemPlayback(private val context: Context, private val timeLimit: Duration = 5.seconds) : Playback {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)

    /** [actions] are those offered while playing: a player paused by OFFKA may no longer offer to pause. */
    private class Noted(val token: MediaSession.Token, val actions: Long)

    private var noted: Noted? = null

    override fun notePlaying() {
        val players = playersHere { emptyList() }
        val playing = players.firstOrNull { it.isPlaying }
            // Between two tracks, or waiting for the network.
            ?: players.firstOrNull { it.playbackState?.isActive == true }
        noted = playing?.let { Noted(it.sessionToken, it.actions) }
    }

    override suspend fun control(action: PlaybackAction): ActionResult {
        val result = controlHere(action)
        Log.i(TAG, "$action: $result")
        return result
    }

    private suspend fun controlHere(action: PlaybackAction): ActionResult {
        val players = playersHere { return ActionResult.Failed(it) }
        return if (action == PlaybackAction.RESUME) resume(players) else controlNoted(players, action)
    }

    override suspend fun nowPlaying(): PlaybackReading {
        val result = readNoted()
        Log.i(TAG, "nowPlaying: $result")
        return result
    }

    private fun readNoted(): PlaybackReading {
        val player = playersHere { return PlaybackReading.Failed(it) }.noted()
            ?: return PlaybackReading.Failed(FailureReason.NOTHING_PLAYING)
        val track = try {
            player.metadata?.track(player)
        } catch (_: RuntimeException) {
            null
        }
        if (track != null) return track

        // Android can return null both for missing metadata and for a session that just closed.
        val current = playersHere { return PlaybackReading.Failed(it) }
        if (current.none { it.sessionToken == player.sessionToken }) {
            return PlaybackReading.Failed(FailureReason.NOTHING_PLAYING)
        }
        return PlaybackReading.Playing(null, null)
    }

    private fun MediaMetadata.track(player: MediaController): PlaybackReading.Playing {
        val author = firstGiven(MediaMetadata.METADATA_KEY_AUTHOR)
        val performer = firstGiven(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val artist = when {
            author == null -> performer
            performer == null -> author
            prefersAuthor(player) -> author
            else -> performer
        }
        return PlaybackReading.Playing(
            title = firstGiven(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = artist,
        )
    }

    private fun MediaMetadata.prefersAuthor(player: MediaController): Boolean {
        val genre = firstGiven(MediaMetadata.METADATA_KEY_GENRE)
        if (genre?.replace(" ", "")?.contains("audiobook", ignoreCase = true) == true) return true
        val info: PlaybackInfo? = player.playbackInfo
        val attributes: AudioAttributes? = info?.audioAttributes
        return when (attributes?.contentType) {
            AudioAttributes.CONTENT_TYPE_SPEECH -> true
            AudioAttributes.CONTENT_TYPE_MUSIC -> false
            // Without either hint, use the explicit author in preference to a possible narrator.
            else -> genre == null
        }
    }

    /** The first of [keys] that is given and is neither empty nor "<unknown>". */
    private fun MediaMetadata.firstGiven(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> getText(key)?.toString().given() }

    private fun String?.given(): String? {
        val text = this?.trim() ?: return null
        return text.takeUnless { it.isEmpty() || it.equals(UNKNOWN, ignoreCase = true) }
    }

    private fun controlNoted(players: List<MediaController>, action: PlaybackAction): ActionResult {
        val player = players.noted() ?: return ActionResult.Failed(FailureReason.NOTHING_PLAYING)
        val offered = player.actions or (noted?.actions ?: 0)
        if (offered and action.offers == 0L) return ActionResult.Failed(FailureReason.NOT_SUPPORTED)
        with(player.transportControls) {
            when (action) {
                PlaybackAction.PAUSE -> pause()
                PlaybackAction.NEXT -> skipToNext()
                PlaybackAction.PREVIOUS -> skipToPrevious()
                PlaybackAction.RESUME -> play()
            }
        }
        return ActionResult.Started
    }

    private suspend fun resume(players: List<MediaController>): ActionResult {
        // A noted player that has been closed is still the one used last, so no other takes its place.
        val player = if (noted != null) players.noted() else players.firstOrNull { it.canGoOn }
        when {
            player == null -> wakeLastPlayer()
            player.isPlaying -> Unit
            player.actions and PlaybackAction.RESUME.offers != 0L -> player.transportControls.play()
            // The noted one goes on by itself, now that it has the sound back.
            noted == null -> return ActionResult.Failed(FailureReason.NOT_SUPPORTED)
        }
        return withTimeoutOrNull(timeLimit) {
            while (playersHere { return@withTimeoutOrNull ActionResult.Failed(it) }.none { it.isPlaying }) {
                delay(LOOK_INTERVAL)
            }
            ActionResult.Started
        } ?: ActionResult.Failed(FailureReason.NOT_RESUMED)
    }

    /** Android gives the key to the player it saw playing last, and starts it if it is closed. */
    private fun wakeLastPlayer() {
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach {
            audio.dispatchMediaKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
    }

    /** The open players that play on this phone, the one used last first. */
    private inline fun playersHere(onFailure: (FailureReason) -> List<MediaController>): List<MediaController> {
        return try {
            if (!context.notificationAccessGranted()) return onFailure(FailureReason.NO_NOTIFICATION_ACCESS)
            sessions.getActiveSessions(PlaybackAccessService.component(context))
                // The others control another device, as KDE Connect does.
                .filter { it.playsHere }
        } catch (_: SecurityException) {
            onFailure(FailureReason.NO_NOTIFICATION_ACCESS)
        } catch (_: RuntimeException) {
            onFailure(FailureReason.REFUSED)
        }
    }

    private fun List<MediaController>.noted() = noted?.let { noted -> find { it.sessionToken == noted.token } }

    private val MediaController.playsHere: Boolean
        get() {
            // Null in spite of its annotation if Android's side of the call fails.
            val info: PlaybackInfo? = playbackInfo
            return info?.playbackType == PlaybackInfo.PLAYBACK_TYPE_LOCAL
        }

    private val MediaController.isPlaying get() = playbackState?.state == PlaybackState.STATE_PLAYING

    private val MediaController.actions get() = playbackState?.actions ?: 0

    /** Whether there is something to go on with. A player only opened, without having played, does not count. */
    private val MediaController.canGoOn: Boolean
        get() {
            val state = playbackState ?: return false
            return state.isActive || when (state.state) {
                PlaybackState.STATE_PAUSED -> true
                PlaybackState.STATE_STOPPED -> actions and PlaybackAction.RESUME.offers != 0L
                else -> false
            }
        }

    /** Any one of these means that a player offers the command. */
    private val PlaybackAction.offers: Long
        get() = when (this) {
            PlaybackAction.PAUSE -> PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            PlaybackAction.RESUME -> PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
            PlaybackAction.NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
            PlaybackAction.PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
        }

    private companion object {
        const val TAG = "Playback"
        const val UNKNOWN = "<unknown>"
        val LOOK_INTERVAL = 200.milliseconds
    }
}
