package app.kusz.offka.core.port

/** The short sound that tells the user to speak. */
interface StartSound {
    /**
     * With [inHeadset] it is heard in the headset although the connection for calls is open.
     * Returns once the sound has ended. Always answers in bounded time and never throws a failure.
     * Cancelling silences it before this returns.
     */
    suspend fun play(inHeadset: Boolean): SoundResult

    /**
     * Opens the way to the car's speakers with something nobody can hear, and keeps it open until cancelled.
     * [onOpen] is called, on any thread, once the way has had time to open. Returns only if this is not possible, and
     * never throws a failure. Cancelling stops it before this returns.
     */
    suspend fun keepCarOpen(onOpen: () -> Unit)

    /** As [play], but for the car's speakers. Returns once the sound has had time to end there. */
    suspend fun playInCar(): SoundResult
}

sealed interface SoundResult {
    data object Played : SoundResult

    data object Failed : SoundResult
}
