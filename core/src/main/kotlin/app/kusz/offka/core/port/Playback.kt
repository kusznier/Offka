package app.kusz.offka.core.port

/** Controls the music or audiobook that plays on this phone, in whichever player. Used on one thread. */
interface Playback {
    /**
     * Remembers the player that is playing now, or that none is, in place of what was remembered before. It has to
     * come before OFFKA takes the sound, which pauses the player. Changes nothing else and never throws a failure.
     */
    fun notePlaying()

    /**
     * Carries out [action] on the noted player. [PlaybackAction.RESUME] takes the player used last if none was noted.
     * It works only while OFFKA does not hold the sound, and returns once a player plays. Always answers in bounded
     * time and never throws a failure. Cancelling later does not undo it.
     */
    suspend fun control(action: PlaybackAction): ActionResult

    /**
     * Reads what the player noted by [notePlaying] plays: its title and artist, as its metadata gives them. A piece
     * the player does not give is null. Reports nothing playing if nothing played when the Session began or the player
     * has been closed since. Works whether or not OFFKA holds the sound. Never throws a failure.
     */
    suspend fun nowPlaying(): PlaybackReading
}

enum class PlaybackAction { PAUSE, RESUME, NEXT, PREVIOUS }

/** What the noted player plays. Printing it reveals neither the title nor the artist. */
sealed interface PlaybackReading {
    /** What the player gives. A missing piece or one marked unknown is null. */
    data class Playing(val title: String?, val artist: String?) : PlaybackReading {
        override fun toString() = "Playing"
    }

    /** No access to notifications, or no player was playing or it has been closed since. */
    data class Failed(val reason: FailureReason) : PlaybackReading
}
