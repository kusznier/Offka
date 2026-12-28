package app.kusz.offka.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.kusz.offka.Log
import app.kusz.offka.core.port.SoundResult
import app.kusz.offka.core.port.StartSound
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Two short rising notes, computed here. The user chose them: `1-dwa-w-gore` in `experiments/sounds`. */
class ToneStartSound(
    private val headsetAudio: () -> AudioAttributes,
    /** Whether [ASSISTANT_AUDIO] is now heard through Bluetooth. */
    private val isInBluetooth: () -> Boolean,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    // The rest is replaced only in tests.
    private val createTrack: (Int, AudioAttributes) -> AudioTrack = ::staticTrack,
    /** Repeats what lies between two samples a number of times, and returns [AudioTrack.SUCCESS] if it will. */
    private val repeat: (AudioTrack, Int, Int, Int) -> Int = AudioTrack::setLoopPoints,
    /** How many samples have been played. */
    private val position: (AudioTrack) -> Int = AudioTrack::getPlaybackHeadPosition,
) : StartSound {

    override suspend fun play(inHeadset: Boolean): SoundResult =
        play({ notes(if (inHeadset || isInBluetooth()) BLUETOOTH_TAIL_MILLIS else TAIL_MILLIS) }) {
            if (inHeadset) headsetAudio() else ASSISTANT_AUDIO
        }

    override suspend fun playInCar(): SoundResult =
        play({ notes(CAR_TAIL_MILLIS) }) { ASSISTANT_AUDIO }

    override suspend fun keepCarOpen(onOpen: () -> Unit) = withContext<Unit>(dispatcher) {
        val audio = inaudible()
        try {
            val track = createTrack(audio.size, ASSISTANT_AUDIO)
            try {
                if (track.startLoop(audio)) keepOpen(onOpen)
            } finally {
                track.release()
            }
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "The way to the car's speakers cannot be opened: ${e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "The way to the car's speakers cannot be opened: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun keepOpen(onOpen: () -> Unit) {
        Log.i(TAG, "Opening the way to the car's speakers")
        try {
            delay(CAR_OPENING)
            onOpen()
            awaitCancellation()
        } finally {
            Log.i(TAG, "The way to the car's speakers is no longer kept open")
        }
    }

    /** Computes the sound on [dispatcher] too. */
    private suspend fun play(sound: () -> ByteArray, attributes: () -> AudioAttributes) = withContext(dispatcher) {
        val audio = sound()
        val result = try {
            val track = createTrack(audio.size, attributes())
            try {
                track.playToEnd(audio)
            } finally {
                // Releasing also silences it.
                track.release()
            }
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "Sound is not possible: ${e.javaClass.simpleName}")
            SoundResult.Failed
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Sound is not possible: ${e.javaClass.simpleName}")
            SoundResult.Failed
        }
        Log.i(TAG, "Start sound ended: $result")
        result
    }

    private fun AudioTrack.load(audio: ByteArray) =
        write(audio, 0, audio.size) == audio.size && state == AudioTrack.STATE_INITIALIZED

    private fun AudioTrack.start(): Boolean = try {
        play()
        true
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Sound could not be started: ${e.javaClass.simpleName}")
        false
    }

    private fun AudioTrack.startLoop(audio: ByteArray): Boolean {
        if (!load(audio)) {
            Log.w(TAG, "The way to the car's speakers cannot be opened: the sound was not taken")
            return false
        }
        val repeated = repeat(this, 0, audio.size / Short.SIZE_BYTES, ENDLESS)
        if (repeated != AudioTrack.SUCCESS) {
            Log.w(TAG, "The way to the car's speakers cannot be opened: the sound is not repeated ($repeated)")
            return false
        }
        return start()
    }

    private suspend fun AudioTrack.playToEnd(audio: ByteArray): SoundResult {
        if (!load(audio) || !start()) return SoundResult.Failed
        val sampleCount = audio.size / Short.SIZE_BYTES
        val length = (sampleCount * 1000L / SAMPLE_RATE_HZ).milliseconds
        return withTimeoutOrNull(length + LATENESS) {
            while (position(this@playToEnd) < sampleCount) delay(POLL)
            SoundResult.Played
        } ?: SoundResult.Failed
    }

    private companion object {
        const val TAG = "StartSound"

        /** The loudest sample. */
        const val PEAK = 0.7 * Short.MAX_VALUE

        /** Each multiple of a note's pitch, and how strong it is. */
        val HARMONICS = listOf(1 to 1.0, 2 to 0.35, 3 to 0.12)
        const val SECOND_NOTE_MILLIS = 90

        /**
         * The phone's microphone picks the notes up, and what it records from the end of this silence on is
         * recognized. The way through the speaker and back, with Android's buffers, must take no longer. An estimate.
         * Any longer, and the beginning of a quick answer would be lost.
         */
        const val TAIL_MILLIS = 150

        /**
         * As [TAIL_MILLIS], but for the headset's microphone, or for the phone's when a Bluetooth speaker or headphones
         * play the notes, which takes longer. An estimate, as long as in the car.
         */
        const val BLUETOOTH_TAIL_MILLIS = 250

        /**
         * AARE 1.6.0 sends sound to the car at least 200 ms late. The microphone must not take the notes' end for
         * speech.
         */
        const val CAR_TAIL_MILLIS = 250

        /**
         * AARE 1.6.0 takes sound for silence if no sample exceeds 8. This has a reserve of 23 dB above that, for the
         * assistant's volume. With an audio policy, which AARE prefers, Android passes the sound on at full volume. With
         * plain Shizuku it does not, and a volume that takes away more than the reserve would hide this from AARE. At
         * -49 dB and this pitch it should still be inaudible.
         */
        const val INAUDIBLE_AMPLITUDE = 120.0

        /** At least one whole wave in each of AARE's chunks, the shortest of which last 43 ms. */
        const val INAUDIBLE_HZ = 30
        const val ENDLESS = -1

        /**
         * For AARE to notice the sound, get the focus from the car and open its channel. It tells nobody when it has.
         * An estimate.
         */
        val CAR_OPENING = 500.milliseconds

        val POLL = 10.milliseconds

        /**
         * How much longer than its length a sound may take. With the longest of them it stays below the 2 s that the
         * recognition in the car waits.
         */
        val LATENESS = 1.seconds

        /** The notes, and [tailMillis] of silence. */
        fun notes(tailMillis: Int): ByteArray {
            val first = note(hertz = 659.0, millis = 110, decay = 4.0)
            val second = note(hertz = 988.0, millis = 190, decay = 5.0)
            val secondAt = samplesIn(SECOND_NOTE_MILLIS)
            // The first note is still fading when the second begins.
            val mixed = DoubleArray(secondAt + second.size) { index ->
                (first.getOrNull(index) ?: 0.0) + (second.getOrNull(index - secondAt) ?: 0.0)
            }
            val loudest = mixed.maxOf(::abs)
            return pcm(mixed.size + samplesIn(tailMillis)) { index ->
                (mixed.getOrNull(index) ?: 0.0) / loudest * PEAK
            }
        }

        /** Begins and ends softly, because an abrupt edge clicks, and dies away in between by [decay]. */
        private fun note(hertz: Double, millis: Int, decay: Double): DoubleArray {
            val length = samplesIn(millis)
            return DoubleArray(length) { index ->
                val phase = 2 * PI * hertz * (index + 1) / SAMPLE_RATE_HZ
                val edges = min(1.0, index / (0.004 * SAMPLE_RATE_HZ)) *
                    min(1.0, (length - index) / (0.008 * SAMPLE_RATE_HZ))
                edges * exp(-decay * index / length) *
                    HARMONICS.sumOf { (multiple, strength) -> strength * sin(multiple * phase) }
            }
        }

        private fun samplesIn(millis: Int) = SAMPLE_RATE_HZ * millis / 1000

        /** One second of whole waves, so that it can be repeated without a click. */
        fun inaudible(): ByteArray = pcm(SAMPLE_RATE_HZ) { index ->
            INAUDIBLE_AMPLITUDE * sin(2 * PI * INAUDIBLE_HZ * index / SAMPLE_RATE_HZ)
        }

        private fun pcm(sampleCount: Int, sampleAt: (Int) -> Double): ByteArray {
            val audio = ByteBuffer.allocate(sampleCount * Short.SIZE_BYTES).order(ByteOrder.nativeOrder())
            repeat(sampleCount) { index -> audio.putShort(sampleAt(index).toInt().toShort()) }
            return audio.array()
        }
    }
}

private fun staticTrack(byteCount: Int, attributes: AudioAttributes) = AudioTrack.Builder()
    .setAudioAttributes(attributes)
    .setAudioFormat(
        AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build(),
    )
    .setTransferMode(AudioTrack.MODE_STATIC)
    .setBufferSizeInBytes(byteCount)
    .build()

private const val SAMPLE_RATE_HZ = 48_000
