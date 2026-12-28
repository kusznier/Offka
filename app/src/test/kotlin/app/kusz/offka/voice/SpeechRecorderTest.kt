package app.kusz.offka.voice

import android.Manifest
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.os.SystemClock
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.RecordingResult
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowLog

/** A recording that Android silences, which gives only zeros. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemHeadsetTest.Monitor::class])
class SpeechRecorderTest {
    @Implements(AudioRecord::class)
    class TimestampRecorder {
        @Implementation
        fun native_start(type: Int, session: Int): Int = AudioRecord.SUCCESS

        @Implementation
        fun native_read_in_byte_array(data: ByteArray, offset: Int, size: Int, blocking: Boolean): Int = 2

        @Implementation
        fun getTimestamp(timestamp: AudioTimestamp, timebase: Int): Int {
            assertEquals(AudioTimestamp.TIMEBASE_MONOTONIC, timebase)
            attempts++
            if (fail) return AudioRecord.ERROR_INVALID_OPERATION
            timestamp.framePosition = 320
            timestamp.nanoTime = System.nanoTime() - 1_000_000
            return AudioRecord.SUCCESS
        }

        companion object {
            var attempts = 0
            var fail = false
        }
    }

    private val application = RuntimeEnvironment.getApplication()

    init {
        TimestampRecorder.attempts = 0
        TimestampRecorder.fail = false
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        SystemHeadsetTest.Monitor.silenced = true
        ShadowAudioRecord.setSourceProvider {
            object : ShadowAudioRecord.AudioRecordSource {
                override fun readInByteArray(audioData: ByteArray, offset: Int, size: Int, isBlocking: Boolean): Int {
                    SystemClock.sleep(100)
                    return 2
                }
            }
        }
    }

    @AfterTest
    fun tearDown() {
        ShadowAudioRecord.clearSource()
        SystemHeadsetTest.Monitor.silenced = false
    }

    private fun logged() = ShadowLog.getLogs().count { "silenced by the system" in it.msg }

    private class Sink(private val prepared: Boolean) : AudioSink {
        val ages = mutableListOf<Long>()
        var reads = 0
        override fun needsCaptureTime() = prepared
        override fun captureTime(frame: Long, ageNanos: Long) {
            assertEquals(320L, frame)
            ages += ageNanos
        }
        override suspend fun write(buffer: ByteArray, length: Int) = ++reads < 2
    }

    @Test
    @Config(shadows = [TimestampRecorder::class])
    fun `only prepared phone requests the capture clock and receives it once`() = runBlocking {
        val phone = PhoneMicrophone(application)
        val cold = Sink(false)
        assertEquals(RecordingResult.SinkClosed, phone.record(cold))
        assertTrue(cold.ages.isEmpty())
        assertEquals(0, TimestampRecorder.attempts)
        val warm = Sink(true)
        assertEquals(RecordingResult.SinkClosed, phone.record(warm))
        assertTrue(warm.ages.single() > 0)
        assertEquals(1, TimestampRecorder.attempts)
    }

    @Test
    @Config(shadows = [TimestampRecorder::class])
    fun `unavailable clock releases prepared phone without frames and fresh recording works`() = runBlocking {
        TimestampRecorder.fail = true
        val phone = PhoneMicrophone(application)
        val warm = Sink(true)
        assertEquals(RecordingResult.Unavailable, phone.record(warm))
        assertEquals(0, warm.reads)
        assertEquals(3, TimestampRecorder.attempts)
        assertEquals(RecordingResult.SinkClosed, phone.record(Sink(false)))
        assertEquals(3, TimestampRecorder.attempts)
    }

    @Test
    fun `the phone's microphone is unavailable when silenced`() = runBlocking {
        val result = withTimeoutOrNull(10.seconds) { PhoneMicrophone(application).record { _, _ -> true } }
        assertEquals(RecordingResult.Unavailable, result)
        assertEquals(1, logged())
    }

    @Test
    fun `silencing that began long before the end of the waiting is reported after it, and logged once`() = runTest {
        var reads = 0
        val told = mutableSetOf<Boolean>()
        val result = withTimeoutOrNull(60.seconds) {
            application.recordSpeech(
                sink = { _, _ -> true.also { reads++ } },
                tag = "Test",
                dispatcher = StandardTestDispatcher(testScheduler),
                waiting = { reads < 40 },
                onSilenced = { told += it },
            )
        }
        assertEquals(RecordingResult.Unavailable, result)
        assertTrue(reads in 40..46, "$reads")
        assertEquals(setOf(false, true), told)
        assertEquals(1, logged())
    }
}
