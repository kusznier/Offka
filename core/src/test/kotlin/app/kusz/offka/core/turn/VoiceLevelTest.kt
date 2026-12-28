package app.kusz.offka.core.turn

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecordingResult
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class VoiceLevelTest {
    private val voice = VoiceLevel().apply { listen(true) }
    private val level get() = voice.level.value

    /** A wave between [amplitude] and its negative. */
    private fun wave(amplitude: Int, samples: Int = 320) = ByteArray(samples * 2) { index ->
        val sample = if (index / 2 % 2 == 0) amplitude else -amplitude
        (if (index % 2 == 0) sample else sample shr 8).toByte()
    }

    /** While still recording, because the level ends with the recording. */
    private var heard = 0f

    private fun hear(vararg chunks: ByteArray) = runBlocking {
        voice.of(microphone { sink -> chunks.forEach { sink.write(it, it.size) }; heard = level }).record { _, _ -> true }
    }

    private fun microphone(give: suspend (AudioSink) -> Unit) = object : AudioSource {
        override suspend fun record(sink: AudioSink): RecordingResult {
            give(sink)
            return RecordingResult.Stopped
        }
    }

    @Test
    fun `silence is 0, full sound is 1, and a voice between them the louder the higher`() {
        hear(ByteArray(640))
        assertEquals(0f, heard)
        hear(wave(10))
        assertEquals(0f, heard)
        val levels = listOf(100, 300, 1_000).map { hear(wave(it)); heard }
        assertEquals(levels.sorted().distinct(), levels)
        assertTrue(levels.all { it > 0f && it < 1f })
        hear(wave(32_767))
        assertEquals(1f, heard)
    }

    @Test
    fun `samples cut in half between two chunks are put together`() {
        val sound = wave(1_000)
        hear(sound)
        val whole = heard
        hear(ByteArray(640))
        hear(sound.copyOfRange(0, 1), sound.copyOfRange(1, sound.size))
        assertEquals(whole, heard)
    }

    @Test
    fun `it exists only while OFFKA listens`() {
        voice.listen(false)
        hear(wave(32_767))
        assertEquals(0f, heard)
        voice.listen(true)
        assertEquals(0f, level)
        // Sound that comes after the end of listening, on another thread.
        runBlocking {
            voice.of(
                microphone {
                    it.write(wave(32_767), 640)
                    assertEquals(1f, level)
                    voice.listen(false)
                    assertEquals(0f, level)
                    it.write(wave(32_767), 640)
                    assertEquals(0f, level)
                },
            ).record { _, _ -> true }
        }
    }

    @Test
    fun `it is 0 once the recording has ended or was cancelled, also while OFFKA still listens`() = runBlocking {
        hear(wave(32_767))
        assertEquals(1f, heard)
        assertEquals(0f, level)

        val recording = launch(start = CoroutineStart.UNDISPATCHED) {
            voice.of(microphone { it.write(wave(32_767), 640); awaitCancellation() }).record { _, _ -> true }
        }
        assertEquals(1f, level)
        recording.cancelAndJoin()
        assertEquals(0f, level)
    }

    @Test
    fun `the sound and its news are passed on unchanged`() = runBlocking {
        val sound = wave(500)
        val news = mutableListOf<String>()
        var wanted = true
        val sink = object : AudioSink {
            override suspend fun write(buffer: ByteArray, length: Int): Boolean {
                assertContentEquals(sound, buffer.copyOf(length))
                return false
            }

            override fun onSound() { news += "sound" }
            override fun onPhoneSound() { news += "phone" }
        }
        val result = voice.of(
            microphone {
                it.onSound()
                it.onPhoneSound()
                wanted = it.write(sound, sound.size)
            },
        ).record(sink)
        assertEquals(RecordingResult.Stopped, result)
        assertEquals(listOf("sound", "phone"), news)
        assertFalse(wanted)
    }
}
