package app.kusz.offka.voice

import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How loud a recording was, in dB below the loudest possible. Keeps no sound. Not for several threads at once. */
internal class Loudness {
    private val blocks = mutableListOf<Int>()
    private var squares = 0.0
    private var samples = 0
    private var bytes = 0L

    /** The first half of a sample whose second one comes with the next bytes. */
    private var low = 0

    fun add(buffer: ByteArray, length: Int) {
        for (index in 0 until length) {
            if (bytes++ % 2 == 0L) {
                low = buffer[index].toInt() and 0xFF
                continue
            }
            val sample = (buffer[index].toInt() shl 8) or low
            squares += sample.toDouble() * sample
            if (++samples == BLOCK) endBlock()
        }
    }

    private fun endBlock() {
        // A sample of 1 stands for silence, which has no logarithm.
        val level = sqrt(squares / samples).coerceAtLeast(1.0)
        blocks += (20 * log10(level / FULL_SCALE)).roundToInt()
        squares = 0.0
        samples = 0
    }

    /** The quietest, the middle and the loudest tenth of a second. */
    override fun toString(): String {
        if (blocks.isEmpty()) return "unknown"
        val sorted = blocks.sorted()
        return "${sorted.first()}/${sorted[sorted.size / 2]}/${sorted.last()} dB"
    }

    private companion object {
        /** A tenth of a second. */
        const val BLOCK = 1_600
        const val FULL_SCALE = 32_768.0
    }
}
