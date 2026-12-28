package app.kusz.offka.core.port

/** The right to use the phone's sound, which pauses or lowers music. Used on one thread; never throws a failure. */
interface AudioFocus {
    /**
     * Takes the focus, or changes what an already held one is for without letting music resume in between.
     * [onLost] is called later, on the same thread, if another app takes the sound over. Merely having to be
     * quieter is not a loss.
     */
    fun request(use: FocusUse, onLost: () -> Unit): FocusResult

    /** Lets music resume. Harmless when nothing is held. */
    fun release()
}

enum class FocusUse {
    /** Everything else must be silent. */
    LISTENING,

    /** Others may continue quietly. */
    SPEAKING,

    /** Others must be silent and stay so after the release. Until then they may only be waiting for it. */
    STOPPING_OTHERS,
}

sealed interface FocusResult {
    data object Granted : FocusResult

    /** A call or another app does not give the sound up. */
    data object Refused : FocusResult
}
