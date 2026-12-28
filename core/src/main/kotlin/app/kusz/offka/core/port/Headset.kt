package app.kusz.offka.core.port

/**
 * The Bluetooth headset whose button started the Session. Its microphone needs the connection for calls, during which
 * music has no sound. Apart from [microphone], used on one thread. Never throws a failure.
 */
interface Headset {
    /**
     * Opens the connection, once an earlier one is gone, and records from the headset until its microphone gives sound.
     * Always answers in bounded time. Unless it answers [HeadsetResult.Open], nothing is left open. After a cancel
     * [close] is still needed.
     */
    suspend fun open(): HeadsetResult

    /**
     * Goes on with the recording that [open] has begun. Gives what the headset records from this call on, so that the
     * start sound, which has to end before, is left out.
     * Works once for each opening, and is unavailable at once without one. Stopped means that the headset closed the
     * connection.
     */
    val microphone: AudioSource

    /** Returns at once, also while the connection is still being opened. Harmless when nothing is open. */
    fun close()

    /** Waits, in bounded time, until what [close] closed is gone and the headset can play music and speech again. */
    suspend fun awaitClosed()
}

sealed interface HeadsetResult {
    /** Its microphone gives sound. */
    data object Open : HeadsetResult

    /** Android lets OFFKA use the headset only with the permission for nearby devices. */
    data object NotAllowed : HeadsetResult

    /** OFFKA may not record at all. */
    data object MicrophoneNotAllowed : HeadsetResult

    /** The connection was ended from outside meanwhile, as when the user presses the headset's button. */
    data object Stopped : HeadsetResult

    /** There is no headset, or its microphone gave no sound in time. */
    data object Unavailable : HeadsetResult
}
