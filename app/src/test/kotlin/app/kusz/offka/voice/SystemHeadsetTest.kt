package app.kusz.offka.voice

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.os.Looper
import android.os.SystemClock
import app.kusz.offka.core.port.HeadsetResult
import app.kusz.offka.core.port.RecordingResult
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowBluetoothHeadset
import org.robolectric.shadows.ShadowLog
import org.robolectric.util.ReflectionHelpers

/** In the test's time throughout, except for the limits of the shared recorder, whose clock only [nothing] moves. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemHeadsetTest.Service::class, SystemHeadsetTest.Monitor::class])
class SystemHeadsetTest {
    private val application = RuntimeEnvironment.getApplication()
    private val adapter = application.getSystemService(BluetoothManager::class.java).adapter
    private val proxy = Shadow.newInstanceOf(BluetoothHeadset::class.java)
    private val service = Shadow.extract<Service>(proxy)
    private val first = adapter.getRemoteDevice("00:11:22:33:44:01")

    /** What the recorder gives at each read: a sound, or a number that stands for a failure. */
    private var sound = byteArrayOf(1, 2)
    private var failure: Int? = null

    /** Reads give no sound, not even zeros, and the shared recorder's clock goes on meanwhile. */
    private var nothing = false
    private var routed = true

    /** Thrown within the recording. */
    private var oops: Exception? = null
    private var asked = 0
    private var recorder: AudioRecord? = null
    private val recorders = mutableSetOf<AudioRecord>()
    private val heard = mutableListOf<Byte>()

    init {
        shadowOf(application).grantPermissions(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.RECORD_AUDIO,
        )
        shadowOf(adapter).setProfileProxy(BluetoothProfile.HEADSET, proxy)
        service.addConnectedDevice(first)
        ShadowAudioRecord.setSourceProvider {
            object : ShadowAudioRecord.AudioRecordSource {
                override fun readInByteArray(audioData: ByteArray, offset: Int, size: Int, isBlocking: Boolean): Int {
                    service.recorded()
                    failure?.let { return it }
                    if (nothing) {
                        SystemClock.sleep(20)
                        return 0
                    }
                    sound.copyInto(audioData, offset)
                    return sound.size
                }
            }
        }
    }

    /** What the log on the phone tells about the last opening. */
    private fun waited() = ShadowLog.getLogsForTag("Headset").last { it.msg.startsWith("Waiting for") }.msg

    /** Android 17, where the connection is open only while something is recorded. */
    private fun onAndroid17() {
        service.needsRecording = true
    }

    @AfterTest
    fun tearDown() {
        ShadowAudioRecord.clearSource()
        Monitor.silenced = false
    }

    private fun sendStop() {
        application.sendBroadcast(Intent(SystemHeadset.STOP_VOICE_COMMAND))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun receivers() =
        shadowOf(application).registeredReceivers.count { it.intentFilter.hasAction(SystemHeadset.STOP_VOICE_COMMAND) }

    private fun logged(text: String) = ShadowLog.getLogsForTag("Headset").count { text in it.msg }

    private fun test(body: suspend TestScope.(SystemHeadset) -> Unit) = runTest {
        service.now = { currentTime }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val isRecorded = { asking: AudioRecord ->
            asked++
            recorder = asking
            recorders += asking
            oops?.let { throw it }
            routed
        }
        val headset =
            SystemHeadset(application, dispatcher, dispatcher, testScheduler.timeSource, isRecorded, isStopProtected = true)
        try {
            body(headset)
        } finally {
            // Otherwise it records forever, and the test would wait for that.
            headset.close()
        }
    }

    private fun connectInputs(vararg types: Int): List<AudioDeviceInfo> {
        val inputs = types.map { type ->
            AudioDeviceInfoBuilder.newBuilder().setType(type).build().also {
                // Robolectric builds only outputs, which a recorder refuses.
                val port = ReflectionHelpers.getField<Any>(it, "mPort")
                ReflectionHelpers.setField(Class.forName("android.media.AudioPort"), port, "mRole", ROLE_SOURCE)
            }
        }
        shadowOf(application.getSystemService(AudioManager::class.java)).setInputDevices(inputs)
        return inputs
    }

    private suspend fun SystemHeadset.recordBytes(wanted: Int) = microphone.record { buffer, length ->
        heard += buffer.take(length)
        heard.size < wanted
    }

    /** How long [action] takes. */
    private suspend fun TestScope.time(action: suspend () -> Unit): Long {
        val before = currentTime
        action()
        return currentTime - before
    }

    @Test
    fun `without the permission nothing is asked of Android`() = test { headset ->
        shadowOf(application).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(HeadsetResult.NotAllowed, headset.open())
        assertEquals(RecordingResult.Unavailable, headset.recordBytes(1))
        headset.close()
        headset.awaitClosed()
        assertEquals(0, currentTime)
        assertEquals(emptyList(), service.log)
    }

    @Test
    fun `opens, records and closes`() = test { headset ->
        service.opensAfter = 300
        assertEquals(HeadsetResult.Open, headset.open())
        assertEquals(RecordingResult.SinkClosed, headset.recordBytes(4))
        assertTrue(heard.size >= 4)
        assertEquals(setOf<Byte>(1, 2), heard.toSet())
        assertTrue(service.isOpen)
        service.closesAfter = 300
        headset.close()
        assertTrue(time { headset.awaitClosed() } in 300L..350L)
        headset.close()
        assertEquals(listOf("start 1", "stop 1"), service.log)
        assertEquals(RecordingResult.Unavailable, headset.recordBytes(100))
    }

    @Test
    fun `the recorder is directed to the headset's microphone among others`() = test { headset ->
        val inputs = connectInputs(
            AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        )
        headset.open()
        headset.recordBytes(1)
        assertEquals(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, assertNotNull(recorder).preferredDevice?.type)
        assertEquals(listOf(false, true, false), inputs.map(SystemHeadset::isHeadset))
        assertFalse(SystemHeadset.isHeadset(null))
    }

    @Test
    fun `a refusal is tried again`() = test { headset ->
        service.refusals = 3
        assertEquals(HeadsetResult.Open, headset.open())
        assertEquals(4, service.log.size)
    }

    @Test
    fun `a recognition that OFFKA did not start is not stopped`() = test { headset ->
        service.refusals = Int.MAX_VALUE
        assertEquals(HeadsetResult.Unavailable, headset.open())
        val opening = launch { headset.open() }
        advanceTimeBy(500)
        opening.cancel()
        headset.close()
        runCurrent()
        assertTrue(service.log.all { it == "start 1" }, "${service.log}")
        assertEquals(0, time { headset.awaitClosed() })
    }

    @Test
    fun `without a headset or without Bluetooth it is unavailable`() = test { headset ->
        service.removeDevice(first)
        assertEquals(HeadsetResult.Unavailable, headset.open())
        assertEquals(emptyList(), service.log)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.HEADSET, null)
        val off = SystemHeadset(application, StandardTestDispatcher(testScheduler))
        assertEquals(HeadsetResult.Unavailable, off.open())
    }

    @Test
    fun `the headset that Android chose is used, closed, and asked for again`() = test { headset ->
        service.addConnectedDevice(adapter.getRemoteDevice("00:11:22:33:44:02"))
        // Android lists them in no particular order.
        val (listed, pressed) = proxy.connectedDevices
        service.pressed = pressed
        repeat(2) {
            assertEquals(HeadsetResult.Open, headset.open())
            assertEquals(RecordingResult.SinkClosed, headset.recordBytes(1))
            headset.close()
            headset.awaitClosed()
            service.pressed = null
        }
        val (asked, used) = listOf(listed, pressed).map { it.address.last() }
        assertEquals(listOf("start $asked", "stop $used", "start $used", "stop $used"), service.log)
    }

    @Test
    fun `a request given up in time closes what Android still opens, also of another headset`() = test { headset ->
        service.addConnectedDevice(adapter.getRemoteDevice("00:11:22:33:44:02"))
        service.pressed = proxy.connectedDevices.last()
        service.opensAfter = 5_300
        service.closesAfter = 200
        val taken = time { assertEquals(HeadsetResult.Unavailable, headset.open()) }
        // Open for a moment in between, and gone before the phone's microphone is used.
        assertTrue(taken in 5_500L..5_550L, "$taken")
        assertFalse(service.isBusy)
        assertEquals("stop ${service.pressed?.address?.last()}", service.log.last())
    }

    @Test
    fun `giving up is limited, even if Android never gets it open`() = test { headset ->
        service.opensAfter = 60_000
        val limit = SystemHeadset.OPENING_LIMIT + SystemHeadset.CLOSING_LIMIT
        val taken = time { assertEquals(HeadsetResult.Unavailable, headset.open()) }
        assertTrue(taken in limit.inWholeMilliseconds..limit.inWholeMilliseconds + 50, "$taken")
        assertEquals(listOf("start 1", "stop 1"), service.log)
        // The limit counts from closing, so nobody waits for it twice.
        assertEquals(0, time { headset.awaitClosed() })
    }

    @Test
    fun `cancelling while it opens leaves nothing open, and that is waited for`() = test { headset ->
        service.opensAfter = 500
        service.closesAfter = 200
        val opening = launch { headset.open() }
        advanceTimeBy(100)
        opening.cancel()
        headset.close()
        assertEquals(listOf("start 1", "stop 1"), service.log)
        headset.awaitClosed()
        assertTrue(opening.isCompleted)
        assertTrue(currentTime in 700L..750L, "$currentTime")
        assertFalse(service.isBusy)
    }

    @Test
    fun `opening waits for the earlier connection and does not take it for its own`() = test { headset ->
        headset.open()
        service.closesAfter = 400
        headset.close()
        service.log.clear()
        service.opensAfter = 300
        val taken = time { assertEquals(HeadsetResult.Open, headset.open()) }
        assertTrue(taken in 850L..950L, "$taken")
        // Not even asked before.
        assertEquals(listOf("start 1"), service.log)
        assertEquals(RecordingResult.SinkClosed, headset.recordBytes(1))
    }

    @Test
    fun `closing is waited for, but not forever`() = test { headset ->
        headset.open()
        service.closesAfter = 60_000
        headset.close()
        assertTrue(time { headset.awaitClosed() } in 1_000L..1_050L)
        // Only once.
        assertEquals(0, time { headset.awaitClosed() })
    }

    @Test
    fun `on Android 17 recording opens the connection and goes on as the microphone`() = test { headset ->
        onAndroid17()
        service.opensAfter = 300
        val taken = time { assertEquals(HeadsetResult.Open, headset.open()) }
        assertTrue(taken in 400L..650L, "$taken")
        assertTrue(Regex("connection after 3\\d\\d ms, first sound after \\d+ ms, ended by the sound").find(waited()) != null)
        // The start sound. The connection would be lost if the recording ended.
        val first = recorder
        delay(1.seconds)
        assertTrue(service.isOpen)
        assertEquals(RecordingResult.SinkClosed, headset.recordBytes(1))
        assertSame(first, recorder)
        assertEquals(1, recorders.size)
        headset.close()
        headset.awaitClosed()
        assertFalse(service.isBusy)
        assertEquals(listOf("start 1", "stop 1"), service.log)
    }

    @Test
    fun `the start sound is left out, and all that is said after it gets through to a slow recognizer`() =
        test { headset ->
            onAndroid17()
            headset.open()
            sound = byteArrayOf(7, 7)
            delay(550.milliseconds)
            sound = byteArrayOf(8, 8)
            launch {
                delay(3.seconds)
                sound = byteArrayOf(9, 9)
            }
            val sounds = mutableListOf<Byte>()
            headset.microphone.record { buffer, length ->
                if (sounds.isEmpty()) delay(4.seconds)
                sounds += buffer.take(length)
                9 !in sounds
            }
            // One read of two bytes every 20 ms.
            assertTrue(sounds.count { it == 8.toByte() } in 298..302, "${sounds.size}")
            assertEquals(sounds.sorted(), sounds.toList())
            assertEquals(setOf<Byte>(8, 9), sounds.toSet())
        }

    @Test
    fun `what was recorded still reaches a slow recognizer when the recording breaks, but not after a stop`() =
        test { headset ->
            onAndroid17()
            listOf(true, false).forEach { breaks ->
                service.reset()
                failure = null
                assertEquals(HeadsetResult.Open, headset.open())
                val sounds = mutableListOf<Byte>()
                val recording = async {
                    headset.microphone.record { buffer, length ->
                        if (sounds.isEmpty()) delay(3.seconds)
                        sounds += buffer.take(length)
                        true
                    }
                }
                advanceTimeBy(1_030)
                if (breaks) failure = AudioRecord.ERROR_DEAD_OBJECT else service.drop()
                assertEquals(if (breaks) RecordingResult.Unavailable else RecordingResult.Stopped, recording.await())
                // About a second in all, of which the first chunk was on its way.
                if (breaks) assertTrue(sounds.size in 100..106, "${sounds.size}") else assertTrue(sounds.size <= 20)
                headset.close()
                headset.awaitClosed()
            }
        }

    @Test
    fun `a slow microphone is waited for, and what came before it is thrown away`() = test { headset ->
        onAndroid17()
        sound = ByteArray(2)
        val opening = async { headset.open() }
        // Another microphone's.
        advanceTimeBy(1_000)
        routed = false
        sound = byteArrayOf(9, 9)
        advanceTimeBy(1_000)
        routed = true
        sound = ByteArray(2)
        advanceTimeBy(1_030)
        assertFalse(opening.isCompleted)
        sound = byteArrayOf(1, 2)
        assertTrue(time { assertEquals(HeadsetResult.Open, opening.await()) } <= 170)
        headset.recordBytes(20)
        assertFalse(9 in heard)
        assertEquals(1, recorders.size)
    }

    @Test
    fun `a microphone that gives nothing at all for 3 s is not given up`() = test { headset ->
        onAndroid17()
        nothing = true
        val opening = async { headset.open() }
        advanceTimeBy(3_000)
        nothing = false
        assertEquals(HeadsetResult.Open, opening.await())
        assertEquals(1, recorders.size)
    }

    @Test
    fun `a recording that Android breaks before there is sound is begun again`() = test { headset ->
        onAndroid17()
        failure = AudioRecord.ERROR_DEAD_OBJECT
        val opening = async { headset.open() }
        advanceTimeBy(1_000)
        failure = null
        assertEquals(HeadsetResult.Open, opening.await())
    }

    @Test
    fun `the old connection of a broken recording may close late without ending the waiting`() = test { headset ->
        onAndroid17()
        sound = ByteArray(2)
        val opening = async { headset.open() }
        advanceTimeBy(1_000)
        // Still open when the next recording begins, and closed a little later.
        service.lingers = 400
        failure = AudioRecord.ERROR_DEAD_OBJECT
        advanceTimeBy(30)
        failure = null
        advanceTimeBy(500)
        service.interrupt(300)
        advanceTimeBy(800)
        assertFalse(opening.isCompleted)
        sound = byteArrayOf(1, 2)
        assertEquals(HeadsetResult.Open, opening.await())
        // From now on it is a stop again.
        service.drop()
        assertEquals(RecordingResult.Stopped, headset.recordBytes(Int.MAX_VALUE))
    }

    @Test
    fun `a connection that is gone when the recording breaks before any sound does not end the waiting`() =
        test { headset ->
            onAndroid17()
            sound = ByteArray(2)
            val opening = async { headset.open() }
            // Between two checks, so that the broken read is noticed first.
            advanceTimeBy(1_030)
            failure = AudioRecord.ERROR_DEAD_OBJECT
            service.interrupt(200)
            advanceTimeBy(300)
            failure = null
            sound = byteArrayOf(1, 2)
            assertEquals(HeadsetResult.Open, opening.await())
        }

    @Test
    fun `the running recorder is directed to a headset that appears during the wait`() = test { headset ->
        onAndroid17()
        routed = false
        connectInputs(AudioDeviceInfo.TYPE_BUILTIN_MIC)
        val opening = async { headset.open() }
        advanceTimeBy(1_000)
        assertEquals(null, assertNotNull(recorder).preferredDevice)
        connectInputs(AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        advanceTimeBy(200)
        assertEquals(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, recorder?.preferredDevice?.type)
        routed = true
        assertEquals(HeadsetResult.Open, opening.await())
        assertEquals(1, recorders.size)
    }

    @Test
    fun `a microphone that gives nothing more after its first sound is unavailable`() = test { headset ->
        onAndroid17()
        headset.open()
        nothing = true
        var result: RecordingResult? = null
        val recording = launch { result = headset.recordBytes(Int.MAX_VALUE) }
        advanceTimeBy(1_900)
        assertEquals(null, result)
        advanceTimeBy(300)
        assertEquals(RecordingResult.Unavailable, result)
        recording.join()
    }

    @Test
    fun `a recording that Android silences goes on while waiting, and the log tells it`() = test { headset ->
        onAndroid17()
        // Lets the shared recorder's clock go on.
        nothing = true
        Monitor.silenced = true
        assertEquals(HeadsetResult.Unavailable, headset.open())
        assertTrue(waited().endsWith("ended by the limit, silenced by Android"), waited())
        assertEquals(1, logged("silenced by the system"))

        recorders.clear()
        val opening = async { headset.open() }
        advanceTimeBy(3_000)
        Monitor.silenced = false
        advanceTimeBy(1_000)
        nothing = false
        assertEquals(HeadsetResult.Open, opening.await())
        assertEquals(1, recorders.size)
        nothing = true
        Monitor.silenced = true
        val result = withTimeoutOrNull(10.seconds) { headset.recordBytes(Int.MAX_VALUE) }
        assertEquals(RecordingResult.Unavailable, result)
    }

    @Test
    fun `a failure within the recording is logged by its class and answered as unavailable`() = test { headset ->
        onAndroid17()
        oops = IllegalStateException("secret")
        assertTrue(time { assertEquals(HeadsetResult.Unavailable, headset.open()) } <= 1_300)
        assertTrue(waited().endsWith("first sound after never, ended by a failure"), waited())
        assertEquals(1, logged("Recording failed: IllegalStateException"))
        assertEquals(0, logged("secret"))
    }

    @Test
    fun `a failure of Android while waiting is told from a cancel`() = test { headset ->
        service.onRequest = { throw SecurityException("secret") }
        assertEquals(HeadsetResult.Unavailable, headset.open())
        assertTrue(waited().endsWith("ended by a failure"), waited())
        assertEquals(0, logged("secret"))
        assertEquals(0, receivers())
    }

    @Test
    fun `a recording that has ended right after its first sound is not open`() = test { headset ->
        onAndroid17()
        // Heard at one check, and broken before anyone looks.
        service.onRead = { if (asked >= 3) failure = AudioRecord.ERROR_DEAD_OBJECT }
        assertEquals(HeadsetResult.Unavailable, headset.open())
        assertTrue(waited().endsWith("ended by a failure"), waited())
    }

    @Test
    fun `nothing listens for a stop after any result or a cancel`() = test { headset ->
        onAndroid17()
        listOf<Pair<HeadsetResult?, () -> Unit>>(
            HeadsetResult.Open to { sound = byteArrayOf(1, 2) },
            HeadsetResult.Stopped to ::sendStop,
            HeadsetResult.Unavailable to {},
            // Cancelled.
            null to {},
        ).forEach { (result, change) ->
            sound = ByteArray(2)
            var answer: HeadsetResult? = null
            val opening = launch { answer = headset.open() }
            advanceTimeBy(500)
            assertEquals(1, receivers())
            change()
            if (result == null) opening.cancel()
            opening.join()
            assertEquals(result, answer)
            assertEquals(0, receivers())
            headset.close()
            headset.awaitClosed()
        }
        shadowOf(application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertEquals(HeadsetResult.MicrophoneNotAllowed, headset.open())
        assertEquals(0, receivers())
    }

    @Test
    fun `a stop counts from the moment Android has agreed`() = test { headset ->
        service.opensAfter = 60_000
        service.refusals = 5
        val opening = async { headset.open() }
        advanceTimeBy(250)
        sendStop()
        // Long enough for closing too.
        advanceTimeBy(2_500)
        assertFalse(opening.isCompleted)
        opening.cancel()
        headset.close()
        headset.awaitClosed()

        // Sent before the answer to the request has even been seen.
        service.reset()
        service.opensAfter = 60_000
        service.onRequest = { application.sendBroadcast(Intent(SystemHeadset.STOP_VOICE_COMMAND)) }
        val next = async { headset.open() }
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(HeadsetResult.Stopped, next.await())
    }

    @Test
    fun `where any app could send a stop, nothing listens for it`() = test {
        val dispatcher = StandardTestDispatcher(testScheduler)
        // Robolectric is API 36.0, by the default of the constructor.
        val headset = SystemHeadset(application, dispatcher, dispatcher, testScheduler.timeSource, { false })
        try {
            val opening = async { headset.open() }
            advanceTimeBy(500)
            assertEquals(0, receivers())
            sendStop()
            assertEquals(HeadsetResult.Unavailable, opening.await())
        } finally {
            headset.close()
        }
    }

    @Test
    fun `without the headset's sound for 5 s nothing is left open, and the log tells what was missing`() =
        test { headset ->
            onAndroid17()
            listOf<Pair<String, () -> Unit>>(
                "without any sound" to { sound = ByteArray(2) },
                "without the headset as the source" to { sound = byteArrayOf(1, 2); routed = false },
                "without a connection" to { routed = true; service.opensAfter = 60_000 },
                "without Android's consent" to { service.refusals = Int.MAX_VALUE },
            ).forEach { (missing, silence) ->
                service.reset()
                silence()
                val taken = time { assertEquals(HeadsetResult.Unavailable, headset.open()) }
                assertTrue(taken in 5_000L..6_050L, "$taken")
                assertTrue(waited().endsWith("first sound after never, ended by the limit, $missing"), waited())
                if (service.refusals == 0) assertEquals(listOf("start 1", "stop 1"), service.log)
                assertRecordingEnded()
                assertEquals(RecordingResult.Unavailable, headset.recordBytes(1))
            }
        }

    private suspend fun assertRecordingEnded() {
        val reads = service.reads
        delay(200.milliseconds)
        assertEquals(reads, service.reads)
    }

    @Test
    fun `a press while waiting ends it at once, with the connection open or not`() = test { headset ->
        onAndroid17()
        sound = ByteArray(2)
        val presses = listOf<() -> Unit>(
            { service.drop() },
            { sendStop() },
        )
        presses.forEachIndexed { index, press ->
            service.reset()
            if (index == 1) service.opensAfter = 60_000
            var ended = 0L
            val opening = async { headset.open().also { ended = currentTime } }
            advanceTimeBy(1_000)
            assertFalse(opening.isCompleted)
            press()
            val pressed = currentTime
            assertEquals(HeadsetResult.Stopped, opening.await())
            assertTrue(ended - pressed <= 1_100, "${ended - pressed}")
            assertTrue(waited().endsWith("ended by the headset or Android"), waited())
            assertEquals("stop 1", service.log.last())
            assertRecordingEnded()
        }
    }

    @Test
    fun `leaving while waiting or during the start sound ends the recording`() = test { headset ->
        onAndroid17()
        sound = ByteArray(2)
        val opening = launch { headset.open() }
        advanceTimeBy(1_000)
        opening.cancel()
        headset.close()
        headset.awaitClosed()
        assertTrue(waited().endsWith("ended by the user or another app"), waited())
        assertFalse(service.isBusy)
        assertRecordingEnded()

        sound = byteArrayOf(1, 2)
        assertEquals(HeadsetResult.Open, headset.open())
        headset.close()
        headset.awaitClosed()
        assertFalse(service.isBusy)
        assertRecordingEnded()
        assertEquals(RecordingResult.Unavailable, headset.recordBytes(1))
    }

    @Test
    fun `a cancelled recording is over before that returns`() = test { headset ->
        headset.open()
        val recording = launch { headset.recordBytes(Int.MAX_VALUE) }
        advanceTimeBy(300)
        recording.cancel()
        recording.join()
        assertRecordingEnded()
    }

    @Test
    fun `without the permission to record that is told`() = test { headset ->
        shadowOf(application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertEquals(HeadsetResult.MicrophoneNotAllowed, headset.open())
        assertEquals("stop 1", service.log.last())
    }

    @Test
    fun `a connection closed by the headset stops the recording quickly, without the phone's sound`() =
        test { headset ->
            headset.open()
            val recording = async { headset.recordBytes(Int.MAX_VALUE) }
            advanceTimeBy(515)
            assertFalse(recording.isCompleted)
            assertTrue(heard.isNotEmpty())
            service.drop()
            sound = byteArrayOf(9, 9)
            assertTrue(time { assertEquals(RecordingResult.Stopped, recording.await()) } <= 120)
            assertFalse(9 in heard)
            // Android still counts the voice recognition as running until it is told.
            headset.close()
            assertEquals("stop 1", service.log.last())
            assertEquals(0, time { headset.awaitClosed() })
        }

    @Test
    fun `a recording that breaks was stopped if the connection is gone too, and is a fault otherwise`() =
        test { headset ->
            mapOf(true to RecordingResult.Stopped, false to RecordingResult.Unavailable).forEach { (gone, result) ->
                service.reset()
                failure = null
                headset.open()
                val recording = async { headset.recordBytes(Int.MAX_VALUE) }
                // Between two checks, so that the broken read is noticed first.
                advanceTimeBy(530)
                assertTrue(heard.isNotEmpty())
                failure = AudioRecord.ERROR_DEAD_OBJECT
                if (gone) service.drop()
                assertTrue(time { assertEquals(result, recording.await()) } <= 20)
                headset.close()
                headset.awaitClosed()
            }
        }

    @Test
    fun `Android is asked about the connection at most every 100 ms`() = test { headset ->
        headset.open()
        val recording = async { headset.recordBytes(Int.MAX_VALUE) }
        advanceTimeBy(1_000)
        service.questions = 0
        val askedBefore = asked
        advanceTimeBy(1_000)
        assertTrue(service.questions in 5..10, "${service.questions}")
        assertEquals(askedBefore, asked)
        recording.cancel()
    }

    private companion object {
        const val NEVER = Long.MAX_VALUE

        /** Hidden in Android's AudioPort. */
        const val ROLE_SOURCE = 1
    }

    /** Without it Robolectric fails when asked whether Android silences the recording, once its clock goes on. */
    @Implements(className = "android.media.AudioRecordingMonitorImpl")
    class Monitor {
        @Implementation
        fun getActiveRecordingConfiguration(): AudioRecordingConfiguration? {
            if (!silenced) return null
            return Shadow.newInstanceOf(AudioRecordingConfiguration::class.java).also {
                ReflectionHelpers.setField(AudioRecordingConfiguration::class.java, it, "mClientSilenced", true)
            }
        }

        companion object {
            var silenced = false
        }
    }

    /** Android's side, as its HeadsetService does it. [pressed] is the headset whose button waits for an answer. */
    @Implements(BluetoothHeadset::class)
    class Service : ShadowBluetoothHeadset() {
        private class Connection(val device: BluetoothDevice, var openAt: Long, var goneAt: Long = Long.MAX_VALUE)

        lateinit var now: () -> Long
        val log = mutableListOf<String>()
        var pressed: BluetoothDevice? = null
        var refusals = 0
        var opensAfter = 0L
        var closesAfter = 0L

        /** The connection opens only once something is recorded, and closes when that ends. */
        var needsRecording = false
        var reads = 0
        private var readAt = Long.MIN_VALUE / 2

        /** How often it was asked whether a headset's connection is open. */
        var questions = 0
        private var connection: Connection? = null

        /** Also while it is only being opened, which apps are not told. */
        val isBusy get() = connection.let { it != null && now() < it.goneAt }
        val isOpen
            get() = isBusy && now() >= closedUntil && now() >= checkNotNull(connection).openAt && (!needsRecording || now() - readAt <= lingers)

        var onRead: () -> Unit = {}
        private var closedUntil = 0L

        /** The connection is gone for [millis], and comes back as long as something is recorded. */
        fun interrupt(millis: Long) {
            lingers = 40
            closedUntil = now() + millis
        }

        fun recorded() {
            onRead()
            reads++
            readAt = now()
            connection?.let { if (it.openAt == NEVER) it.openAt = now() + opensAfter }
        }

        private val BluetoothDevice.number get() = address.last()

        /** The headset closes the connection. */
        fun drop() {
            connection = null
        }

        fun reset() {
            drop()
            log.clear()
            opensAfter = 0
            closesAfter = 0
            refusals = 0
            onRequest = {}
        }

        /** Happens while Android is asked. */
        var onRequest: () -> Unit = {}

        /** While reading, the connection stays for this long without a recording. */
        var lingers = 40L

        @Implementation
        override fun startVoiceRecognition(bluetoothDevice: BluetoothDevice): Boolean {
            onRequest()
            log += "start ${bluetoothDevice.number}"
            if (refusals > 0) {
                refusals--
                return false
            }
            if (isBusy) return false
            connection = Connection(pressed ?: bluetoothDevice, if (needsRecording) NEVER else now() + opensAfter)
            return true
        }

        /** Stops the active headset whichever is named, and one that is being opened only once it is open. */
        @Implementation
        override fun stopVoiceRecognition(bluetoothDevice: BluetoothDevice): Boolean {
            val stopped = connection
            log += "stop ${(stopped?.device ?: bluetoothDevice).number}"
            // One that waits for a recording is never opened any more.
            stopped?.goneAt = (if (needsRecording) now() else maxOf(now(), stopped.openAt)) + closesAfter
            return stopped != null
        }

        @Implementation
        override fun isAudioConnected(bluetoothDevice: BluetoothDevice): Boolean {
            questions++
            return isOpen && connection?.device == bluetoothDevice
        }
    }
}
