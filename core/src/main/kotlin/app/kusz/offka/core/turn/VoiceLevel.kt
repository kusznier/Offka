package app.kusz.offka.core.turn

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecordingResult
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How loud the user is right now, from 0 for silence to 1. Beside the state and not a part of it, because it changes
 * many times a second. It exists only while OFFKA listens, and is never stored or logged.
 */
internal class VoiceLevel {
    private val mutableLevel = MutableStateFlow(0f)
    val level: StateFlow<Float> = mutableLevel.asStateFlow()

    private var listening = false

    /** From when it ends, not even sound still being recorded on another thread changes the level. */
    @Synchronized
    fun listen(now: Boolean) {
        listening = now
        if (!now) mutableLevel.value = 0f
    }

    @Synchronized
    private fun heard(level: Float) {
        if (listening) mutableLevel.value = level
    }

    /** The same microphone, measured. As near to it as possible, because whoever takes the sound may be slow. */
    fun of(microphone: AudioSource): AudioSource = object : AudioSource {
        override suspend fun record(sink: AudioSink): RecordingResult = try {
            microphone.record(Measured(sink))
        } finally {
            // OFFKA may still listen for a moment, but there is nothing to hear any more.
            heard(0f)
        }
    }

    private inner class Measured(private val sink: AudioSink) : AudioSink by sink {
        /** The first half of a sample whose second one comes with the next bytes. */
        private var low: Int? = null

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            measure(buffer, length)
            return sink.write(buffer, length)
        }

        private fun measure(buffer: ByteArray, length: Int) {
            var squares = 0.0
            var samples = 0
            for (index in 0 until length) {
                val first = low
                if (first == null) {
                    low = buffer[index].toInt() and 0xFF
                } else {
                    val sample = (buffer[index].toInt() shl 8) or first
                    squares += sample.toDouble() * sample
                    samples++
                    low = null
                }
            }
            if (samples > 0) heard(levelOf(sqrt(squares / samples)))
        }
    }

    private companion object {
        const val FULL_SCALE = 32_768.0

        /**
         * In dB below the loudest possible. From about 60 recordings on the Pixel 9: their quiet middle is about -74,
         * and their loudest tenth of a second mostly between -42 and -26. Untried with the car's microphone.
         */
        const val SILENCE = -65.0
        const val SHOUT = -25.0

        fun levelOf(average: Double): Float {
            // A sample of 1 stands for zeros, which have no logarithm.
            val decibels = 20 * log10(average.coerceAtLeast(1.0) / FULL_SCALE)
            return ((decibels - SILENCE) / (SHOUT - SILENCE)).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
