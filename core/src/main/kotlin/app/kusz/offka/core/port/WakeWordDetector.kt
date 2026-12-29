package app.kusz.offka.core.port

/** One synchronous 16 kHz mono PCM16 stream. Counters since reset, no command callbacks. */
interface WakeWordDetector : AutoCloseable {
    fun feed(samples: ShortArray, count: Int)
    val windows: Int
    val hits: Int
    fun reset()
}

/** Main-thread handoff. Session work waits for monitoring to release its recorder. */
interface CaptureCoordinator {
    /** Consume a single released recording; the generation alone cannot authorize a replay. */
    fun claimWake(generation: String, request: Any, cancel: () -> Unit): Boolean = false
    fun sessionStarted()
    suspend fun awaitRelease()
    fun sessionEnded()
}
