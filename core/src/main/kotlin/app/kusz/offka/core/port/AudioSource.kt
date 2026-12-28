package app.kusz.offka.core.port

/** A microphone. Audio is 16 kHz mono 16-bit little-endian PCM and exists only in memory. */
interface AudioSource {
    /**
     * Records into [sink] until the caller is cancelled, the sink wants no more, or recording fails.
     * The microphone is released before this returns or is cancelled. Never throws a failure.
     */
    suspend fun record(sink: AudioSink): RecordingResult

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_COUNT = 1
        const val BYTES_PER_SECOND = SAMPLE_RATE_HZ * CHANNEL_COUNT * 2
    }
}

fun interface AudioSink {
    /** A prepared phone can use the capture clock to exclude audio still buffered by Android. */
    fun needsCaptureTime(): Boolean = false

    /** Position in mono frames, and how long ago that frame was captured. */
    fun captureTime(frame: Long, ageNanos: Long) = Unit

    /**
     * Takes the first [length] bytes of [buffer], which is reused after the call returns.
     * Returns false when no more audio is wanted.
     */
    suspend fun write(buffer: ByteArray, length: Int): Boolean

    /**
     * The microphone gives sound, but what it gives for now is left out. Only told by a source that plays the start
     * sound itself, before the first [write].
     */
    fun onSound() = Unit

    /** The sound comes from the phone's microphone, although another one was asked for. */
    fun onPhoneSound() = Unit
}

/** Why recording ended on its own. */
sealed interface RecordingResult {
    /** The sink wanted no more audio. */
    data object SinkClosed : RecordingResult

    /** Whoever provides the microphone closed it, which includes a refusal to open it. */
    data object Stopped : RecordingResult

    data object PermissionMissing : RecordingResult

    /** Recording could not start, or broke. */
    data object Unavailable : RecordingResult
}
