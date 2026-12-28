package app.kusz.offka.core.port

/** Says Polish text aloud. */
interface Speech {
    /**
     * Returns once the text has been said in full, or cannot be. Always answers in bounded time and never throws
     * a failure. Cancelling silences it before this returns.
     */
    suspend fun speak(text: String): SpeechResult
}

sealed interface SpeechResult {
    data object Spoken : SpeechResult

    /** There is no speech engine, or it has no Polish voice. */
    data object VoiceMissing : SpeechResult

    /** The engine failed or did not finish in time. */
    data object Failed : SpeechResult
}
