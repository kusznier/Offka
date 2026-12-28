package app.kusz.offka.core.turn

import app.kusz.offka.core.port.AudioSource

/**
 * Finds the first sound of one recording of the Phone Microphone. Zeros are none: Android gives them to an app that it
 * silences, and they would pass for sound.
 */
internal class FirstSound {
    @Volatile
    var heard = false
        private set

    private var zeros = 0

    /** So many zeros have come instead that the microphone counts as one that does not run. */
    val givenUp get() = !heard && zeros >= MOST_ZEROS

    /** For the log. */
    val text
        get() = when {
            heard -> "with sound"
            zeros > 0 -> "with only zeros"
            else -> "without sound"
        }

    /** Takes the next [length] bytes of [buffer], and tells whether there has been sound by their end. */
    fun isHeard(buffer: ByteArray, length: Int): Boolean {
        if (!heard) {
            heard = (0 until length).any { buffer[it] != ZERO }
            if (!heard) zeros += length
        }
        return heard
    }

    private companion object {
        const val ZERO: Byte = 0

        /** As long as a microphone may be silent. */
        const val MOST_ZEROS = 2 * AudioSource.BYTES_PER_SECOND
    }
}
