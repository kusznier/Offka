package app.kusz.offka.voice

import android.media.AudioAttributes
import android.media.AudioTrack
import app.kusz.offka.core.port.SoundResult
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAudioTrack

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ToneStartSoundTest {
    private val TestScope.sound get() = ToneStartSound({ CALL_AUDIO }, { false }, StandardTestDispatcher(testScheduler))

    @AfterTest
    fun tearDown() = ShadowAudioTrack.resetTest()

    @Test
    fun `plays something audible that ends in silence`() = runTest {
        var audio = ByteArray(0)
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> audio += data }
        assertEquals(SoundResult.Played, sound.play(inHeadset = false))
        assertTrue(audio.any { it != 0.toByte() })
        // 150 ms in 16 bits at 48 kHz.
        assertTrue(audio.takeLast(14_400).all { it == 0.toByte() })
    }

    /** The user chose it by listening to this file, in which there is silence around it. */
    @Test
    fun `is the sound that the user chose, the same everywhere`() = runTest {
        val sounds = mutableListOf<List<Short>>()
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> sounds += samplesOf(data).toList() }
        sound.play(inHeadset = false)
        sound.play(inHeadset = true)
        sound.playInCar()
        val file = checkNotNull(javaClass.getResource("/1-dwa-w-gore.wav")).readBytes().drop(44).toByteArray()
        val samples = samplesOf(file, ByteOrder.LITTLE_ENDIAN).toList()
        // Without the 200 ms of silence before it and the 333 ms after it.
        val chosen = samples.subList(48 * 200, samples.size - 48_000 / 3)
        assertEquals(48 * 280, chosen.size)
        assertEquals(3, sounds.size)
        sounds.forEach { played ->
            assertTrue(played.size > chosen.size)
            // The silence after it included.
            val expected = chosen + List(played.size - chosen.size) { 0 }
            val apart = expected.zip(played).maxOf { (a, b) -> abs(a - b) }
            assertTrue(apart <= 1, "$apart")
        }
    }

    private fun samplesOf(audio: ByteArray, order: ByteOrder = ByteOrder.nativeOrder()) =
        ShortArray(audio.size / 2).also { ByteBuffer.wrap(audio).order(order).asShortBuffer().get(it) }

    @Test
    fun `is played as the Assistant's sound, and in a headset as what is heard there`() = runTest {
        val usages = mutableListOf<Int>()
        ShadowAudioTrack.addAudioDataListener { track, _, _ -> usages += track.audioAttributes.usage }
        assertEquals(SoundResult.Played, sound.play(inHeadset = false))
        assertEquals(SoundResult.Played, sound.play(inHeadset = true))
        assertEquals(listOf(AudioAttributes.USAGE_ASSISTANT, AudioAttributes.USAGE_VOICE_COMMUNICATION), usages)
    }

    /** What the headset's microphone records of the notes must be over before listening begins. */
    @Test
    fun `in a headset the silence after the notes is longer`() = runTest {
        val sizes = mutableListOf<Int>()
        ShadowAudioTrack.addAudioDataListener { _, data, _ ->
            sizes += data.size
            // 250 ms in 16 bits at 48 kHz.
            assertTrue(data.takeLast(24_000).all { it == 0.toByte() })
        }
        assertEquals(SoundResult.Played, sound.play(inHeadset = true))
        assertEquals(listOf(50_880), sizes)
    }

    @Test
    fun `the phone's sound has the longer silence too when it goes to Bluetooth`() = runTest {
        val sizes = mutableListOf<Int>()
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> sizes += data.size }
        var inBluetooth = true
        val sound = ToneStartSound({ CALL_AUDIO }, { inBluetooth }, StandardTestDispatcher(testScheduler))
        sound.play(inHeadset = false)
        inBluetooth = false
        sound.play(inHeadset = false)
        assertEquals(listOf(50_880, 41_280), sizes)
    }

    @Test
    fun `a late sound has a second more than its length, and is given up before the car's recognition does`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sound = ToneStartSound({ CALL_AUDIO }, { true }, dispatcher) { 0 }
        listOf<suspend () -> SoundResult>({ sound.play(false) }, { sound.play(true) }, { sound.playInCar() }).forEach {
            val before = currentTime
            assertEquals(SoundResult.Failed, it())
            val taken = (currentTime - before).milliseconds
            assertTrue(taken >= 1530.milliseconds && taken < MarmaladeSpeechRecognition.SIGNAL_LIMIT, "$taken")
        }
    }

    @Test
    fun `waits until the whole sound has been played`() = runTest {
        var bytes = 0
        var position = 0
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> bytes += data.size }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val result = async { ToneStartSound({ CALL_AUDIO }, { false }, dispatcher) { position }.play(inHeadset = false) }
        runCurrent()
        position = bytes / Short.SIZE_BYTES - 1
        advanceTimeBy(500.milliseconds)
        assertFalse(result.isCompleted)

        position++
        assertEquals(SoundResult.Played, result.await())
    }

    @Test
    fun `a sound that never ends is given up`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        assertEquals(SoundResult.Failed, ToneStartSound({ CALL_AUDIO }, { false }, dispatcher) { 0 }.play(inHeadset = false))
    }

    @Test
    fun `a sound that cannot start is reported, not thrown`() = runTest {
        ShadowAudioTrack.enableIllegalStateOnPlay(true)
        assertEquals(SoundResult.Failed, sound.play(inHeadset = false))
    }

    @Test
    fun `the car's sound is the Assistant's, with a longer silence than the phone's`() = runTest {
        val sizes = mutableListOf<Int>()
        ShadowAudioTrack.addAudioDataListener { track, data, _ ->
            assertEquals(AudioAttributes.USAGE_ASSISTANT, track.audioAttributes.usage)
            sizes += data.size
        }
        assertEquals(SoundResult.Played, sound.play(inHeadset = false))
        assertEquals(SoundResult.Played, sound.playInCar())
        // 280 ms and 150 ms of silence, then 280 ms and 250 ms, in 16 bits at 48 kHz.
        assertEquals(listOf(41_280, 50_880), sizes)
    }

    /** AARE looks at every fourth sample of a chunk of 2048 pairs, and needs one above 8 of 32767. */
    @Test
    fun `what opens the way to the car is noticed by AARE at any moment, but far too quiet to hear`() = runTest {
        var audio = ByteArray(0)
        ShadowAudioTrack.addAudioDataListener { track, data, _ ->
            assertEquals(AudioAttributes.USAGE_ASSISTANT, track.audioAttributes.usage)
            audio += data
        }
        val keeping = launch { sound.keepCarOpen {} }
        runCurrent()
        keeping.cancel()
        val samples = samplesOf(audio)
        assertTrue(samples.all { abs(it.toInt()) <= 120 })
        val repeated = samples + samples
        // Of mono sound played in stereo that is every second sample here.
        val chunks = repeated.toList().windowed(2048, step = 100)
        assertTrue(chunks.all { chunk -> chunk.filterIndexed { index, _ -> index % 2 == 0 }.any { it > 8 } })
        // Repeated without a step.
        assertTrue(repeated.toList().zipWithNext().all { (a, b) -> abs(a - b) <= 1 })
    }

    @Test
    fun `the way to the car is kept open until cancelled, and is taken for open after a while`() = runTest {
        val tracks = mutableListOf<AudioTrack>()
        ShadowAudioTrack.addAudioDataListener { track, _, _ -> tracks += track }
        var open = false
        val dispatcher = StandardTestDispatcher(testScheduler)
        val keeping = launch { ToneStartSound({ CALL_AUDIO }, { false }, dispatcher).keepCarOpen { open = true } }
        advanceTimeBy(500.milliseconds)
        assertFalse(open)
        runCurrent()
        assertTrue(open)
        advanceTimeBy(1.minutes)
        assertTrue(keeping.isActive)
        assertEquals(AudioTrack.PLAYSTATE_PLAYING, tracks.single().playState)

        keeping.cancel()
        runCurrent()
        assertTrue(keeping.isCompleted)
        assertEquals(AudioTrack.STATE_UNINITIALIZED, tracks.single().state, "released")
    }

    @Test
    fun `what opens the way is repeated endlessly from its first sample to its last`() = runTest {
        var bytes = 0
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> bytes += data.size }
        val repeats = mutableListOf<Triple<Int, Int, Int>>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val keeping = launch {
            ToneStartSound({ CALL_AUDIO }, { false }, dispatcher, repeat = { _, start, end, count ->
                repeats += Triple(start, end, count)
                AudioTrack.SUCCESS
            }).keepCarOpen {}
        }
        runCurrent()
        keeping.cancel()
        assertEquals(listOf(Triple(0, bytes / Short.SIZE_BYTES, -1)), repeats)
    }

    @Test
    fun `a track that cannot be built, loaded or repeated opens no way and throws nothing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        // Takes no sound any more.
        val unusable = { _: Int, attributes: AudioAttributes ->
            AudioTrack.Builder().setAudioAttributes(attributes).setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(4).build().also { it.release() }
        }
        listOf(
            ToneStartSound({ CALL_AUDIO }, { false }, dispatcher, createTrack = { _, _ -> throw UnsupportedOperationException() }),
            ToneStartSound({ CALL_AUDIO }, { false }, dispatcher, createTrack = { _, _ -> throw IllegalArgumentException() }),
            ToneStartSound({ CALL_AUDIO }, { false }, dispatcher, createTrack = unusable, repeat = { _, _, _, _ ->
                fail("a sound that was not loaded is not to be used")
            }),
            ToneStartSound({ CALL_AUDIO }, { false }, dispatcher, repeat = { _, _, _, _ -> AudioTrack.ERROR_BAD_VALUE }),
        ).forEach { sound ->
            var open = false
            val keeping = launch { sound.keepCarOpen { open = true } }
            advanceTimeBy(1.minutes)
            assertTrue(keeping.isCompleted)
            assertFalse(open)
        }
    }

    @Test
    fun `cancelling the car's sound midway releases its track`() = runTest {
        val tracks = mutableListOf<AudioTrack>()
        ShadowAudioTrack.addAudioDataListener { track, _, _ -> tracks += track }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val playing = launch { ToneStartSound({ CALL_AUDIO }, { false }, dispatcher) { 0 }.playInCar() }
        advanceTimeBy(100.milliseconds)
        assertEquals(AudioTrack.PLAYSTATE_PLAYING, tracks.single().playState)
        playing.cancel()
        runCurrent()
        assertTrue(playing.isCompleted)
        assertEquals(AudioTrack.STATE_UNINITIALIZED, tracks.single().state)
    }

    @Test
    fun `a way to the car that cannot be opened is given up without a failure`() = runTest {
        ShadowAudioTrack.enableIllegalStateOnPlay(true)
        var open = false
        sound.keepCarOpen { open = true }
        assertFalse(open)
    }
}
