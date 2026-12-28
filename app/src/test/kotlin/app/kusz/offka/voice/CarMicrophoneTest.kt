package app.kusz.offka.voice

import android.Manifest
import android.media.AudioManager
import android.media.MediaRecorder.AudioSource
import androidx.car.app.CarContext
import androidx.car.app.media.CarAudioRecord
import androidx.car.app.media.OpenMicrophoneResponse
import androidx.car.app.testing.TestCarContext
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.RecordingResult
import java.io.ByteArrayInputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** With real threads and time, because a blocking read is what matters here. */
@RunWith(RobolectricTestRunner::class)
class CarMicrophoneTest {
    private val application = RuntimeEnvironment.getApplication()
    private val car = TestCarContext.createCarContext(application)
    private val recorder = FakeRecorder(car)
    private val sink = FakeSink()
    private var phoneRecordings = setOf(1)
    private val microphone =
        CarMicrophone(application, { car }, createRecorder = { recorder }, phoneRecordings = { phoneRecordings })

    init {
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    /** Fails instead of hanging. */
    private fun test(body: suspend () -> Unit) = runBlocking(Dispatchers.Default) {
        assertNotNull(withTimeoutOrNull(10.seconds) { body() }, "took too long")
    }

    @Test
    fun `sound is passed on until no more is wanted, and the phone's is not suspected`() = test {
        recorder.sounds += listOf(byteArrayOf(1, 2), byteArrayOf(0, 0), byteArrayOf(3, 4))
        sink.wanted = 6
        assertEquals(RecordingResult.SinkClosed, microphone.record(sink))
        assertEquals(listOf<Byte>(1, 2, 0, 0, 3, 4), sink.bytes)
        assertEquals(0, sink.phoneReports)
        assertEquals(1, recorder.stops.get())
    }

    @Test
    fun `sound left over when no more is wanted does not hold the end up`() = test {
        recorder.sounds += List(50) { byteArrayOf(1, 2) }
        sink.wanted = 2
        // Lets the reader get ahead.
        sink.onBytes = { Thread.sleep(100) }
        assertEquals(RecordingResult.SinkClosed, microphone.record(sink))
        assertEquals(1, recorder.stops.get())
    }

    @Test
    fun `cancelling ends a blocked read and releases the microphone first`() = test {
        val recording = CoroutineScope(Dispatchers.Default).launch { microphone.record(sink) }
        recorder.reading.await()
        delay(100)
        assertTrue(recorder.blocked)
        recording.cancel()
        recording.join()
        assertEquals(1, recorder.stops.get())
        assertFalse(recorder.blocked)
    }

    @Test
    fun `cancelling releases the microphone even when the sound is not taken`() = test {
        recorder.sounds += byteArrayOf(1, 2)
        sink.stuck = true
        val recording = CoroutineScope(Dispatchers.Default).launch { microphone.record(sink) }
        sink.reached.await()
        recording.cancel()
        recording.join()
        assertEquals(1, recorder.stops.get())
    }

    @Test
    fun `without sound in time the microphone is unavailable`() = test {
        assertEquals(RecordingResult.Unavailable, microphone.record(sink))
        assertEquals(emptyList(), sink.bytes)
        assertEquals(1, recorder.stops.get())
    }

    @Test
    fun `a muted microphone is unavailable and its zeros are kept back`() = test {
        val muted = CoroutineScope(Dispatchers.Default).launch {
            while (true) {
                recorder.sounds += ByteArray(512)
                delay(16)
            }
        }
        assertEquals(RecordingResult.Unavailable, microphone.record(sink))
        muted.cancel()
        assertEquals(emptyList(), sink.bytes)
    }

    @Test
    fun `sound that stops coming makes the microphone unavailable`() = test {
        recorder.sounds += byteArrayOf(1, 2)
        assertEquals(RecordingResult.Unavailable, microphone.record(sink))
        assertEquals(listOf<Byte>(1, 2), sink.bytes)
    }

    @Test
    fun `the end of the stream means it was closed, before and after sound`() = test {
        recorder.sounds += END
        assertEquals(RecordingResult.Stopped, microphone.record(sink))
        assertEquals(emptyList(), sink.bytes)

        recorder.sounds.clear()
        recorder.sounds += listOf(byteArrayOf(1, 2), END)
        assertEquals(RecordingResult.Stopped, microphone.record(sink))
        assertEquals(listOf<Byte>(1, 2), sink.bytes)
    }

    @Test
    fun `a new recording from the phone is reported once, before its sound`() = test {
        recorder.onStart = { phoneRecordings = phoneRecordings + 2 }
        recorder.sounds += List(80) { ByteArray(512) { 1 } } + listOf(END)
        assertEquals(RecordingResult.Stopped, microphone.record(sink))
        assertEquals(1, sink.phoneReports)
        assertEquals(0, sink.bytesBeforeReport)
    }

    @Test
    fun `a recording from the phone that Android shows late is still found`() = test {
        sink.onBytes = { if (it == 1024) phoneRecordings = phoneRecordings + 2 }
        recorder.sounds += List(80) { ByteArray(512) { 1 } } + listOf(END)
        microphone.record(sink)
        assertEquals(1, sink.phoneReports)
    }

    @Test
    fun `only a new recording for speech recognition counts as the phone's`() = test {
        val audio = shadowOf(application.getSystemService(AudioManager::class.java))
        fun reports(source: Int, before: Boolean): Int {
            val recording = audio.createActiveRecordingConfiguration(7, source, "")
            audio.setActiveRecordingConfigurations(if (before) listOf(recording) else emptyList(), false)
            val opened = FakeRecorder(car)
            opened.onStart = { audio.setActiveRecordingConfigurations(listOf(recording), false) }
            opened.sounds += listOf(byteArrayOf(1, 2), END)
            val heard = FakeSink()
            runBlocking { CarMicrophone(application, { car }, createRecorder = { opened }).record(heard) }
            assertEquals(2, heard.bytes.size)
            return heard.phoneReports
        }
        assertEquals(1, reports(AudioSource.VOICE_RECOGNITION, before = false))
        assertEquals(0, reports(AudioSource.VOICE_RECOGNITION, before = true))
        assertEquals(0, reports(AudioSource.MIC, before = false))
    }

    @Test
    fun `an app that fails to open the microphone makes it unavailable`() = test {
        recorder.onStart = { error("Host failed") }
        assertEquals(RecordingResult.Unavailable, microphone.record(sink))
    }

    @Test
    fun `nothing is opened without a car or without the permission`() = test {
        val unconnected = CarMicrophone(application, { null }, createRecorder = { error("Not to be opened") })
        assertEquals(RecordingResult.Unavailable, unconnected.record(sink))
        shadowOf(application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertEquals(RecordingResult.PermissionMissing, unconnected.record(sink))
        assertEquals(RecordingResult.PermissionMissing, microphone.record(sink))
    }

    @Test
    fun `the library's own recorder reads what the host sends, and nothing from one that refuses`() = test {
        val real = CarMicrophone(application, { car })
        assertEquals(RecordingResult.Stopped, real.record(sink))
        assertEquals(emptyList(), sink.bytes)
        car.fakeHost.setMicrophoneInputData(ByteArrayInputStream(ByteArray(1000) { 5 }))
        assertEquals(RecordingResult.Stopped, real.record(sink))
        assertEquals(1000, sink.bytes.size)
        assertTrue(car.fakeHost.hasToldHostToStopRecording())
    }

    private class FakeSink : AudioSink {
        val bytes = mutableListOf<Byte>()
        var wanted = Int.MAX_VALUE
        var stuck = false
        val reached = CompletableDeferred<Unit>()
        var phoneReports = 0
        var bytesBeforeReport = 0
        var onBytes: (Int) -> Unit = {}

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            reached.complete(Unit)
            if (stuck) awaitCancellation()
            bytes += buffer.take(length)
            onBytes(bytes.size)
            return bytes.size < wanted
        }

        override fun onPhoneSound() {
            phoneReports++
            bytesBeforeReport = bytes.size
        }
    }

    /** Its reads block until there is something in [sounds] or it is stopped, like those of the real one. */
    private class FakeRecorder(car: CarContext) : CarAudioRecord(car) {
        val sounds = LinkedBlockingQueue<ByteArray>()
        val stops = AtomicInteger()
        val reading = CompletableDeferred<Unit>()
        var onStart: () -> Unit = {}

        @Volatile
        var blocked = false

        override fun startRecordingInternal(openMicrophoneResponse: OpenMicrophoneResponse) = onStart()

        override fun stopRecordingInternal() {
            stops.incrementAndGet()
            sounds += END
        }

        override fun readInternal(audioData: ByteArray, offsetInBytes: Int, sizeInBytes: Int): Int {
            reading.complete(Unit)
            blocked = true
            val sound = sounds.take()
            blocked = false
            if (sound === END) return -1
            sound.copyInto(audioData, offsetInBytes)
            return sound.size
        }
    }

    private companion object {
        val END = ByteArray(0)
    }
}
