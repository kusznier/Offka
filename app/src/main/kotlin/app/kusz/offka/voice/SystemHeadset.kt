package app.kusz.offka.voice

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Build
import app.kusz.offka.Log
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Headset
import app.kusz.offka.core.port.HeadsetResult
import app.kusz.offka.core.port.RecordingResult
import java.io.ByteArrayOutputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The connected Bluetooth headset. Asking Android for voice recognition answers the headset's button and chooses the
 * headset for calls. Its connection opens then, or on Android 17 only once something is recorded from it. States are
 * polled: Android's broadcasts about them can be late news of an earlier connection.
 */
// Nothing is asked of Android before open() has found the permission, and withdrawing it ends the app.
@SuppressLint("MissingPermission")
class SystemHeadset(
    private val context: Context,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val recordingDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: TimeSource = TimeSource.Monotonic,
    /** Whether the sound recorded now is the headset's. */
    private val isRecorded: (AudioRecord) -> Boolean = { isHeadset(it.routedDevice) },
    /** Whether Android lets nobody but the system send [STOP_VOICE_COMMAND]. */
    private val isStopProtected: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
        Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1,
) : Headset {
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    /** Android's service for headsets. Kept once connected, and null while Bluetooth is off. */
    private val service = MutableStateFlow<BluetoothHeadset?>(null)
    private var serviceRequested = false

    /** Android has agreed to open its connection, and it has not been closed since. */
    @Volatile
    private var device: BluetoothDevice? = null

    /** The connection to [device] has been seen open. Set after [device], and on the main thread only. */
    @Volatile
    private var opened = false

    /** Main thread only, as [last]. */
    private var closing: Closing? = null

    /** The one opened last. */
    private var last: BluetoothDevice? = null

    /** Begun by [open], and given on by [microphone]. */
    @Volatile
    private var recording: Recording? = null

    override suspend fun open(): HeadsetResult = withContext(mainDispatcher) {
        // Android would refuse, and what is still open must not pass for the new one.
        awaitClosed()
        val result = when {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ->
                HeadsetResult.NotAllowed
            !requestService() -> HeadsetResult.Unavailable
            else -> Opening().run()
        }
        Log.i(TAG, "Opening ended: $result")
        if (result != HeadsetResult.Open) {
            close()
            awaitClosed()
        }
        result
    }

    private fun requestService(): Boolean {
        if (serviceRequested) return true
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                service.value = proxy as BluetoothHeadset
            }

            override fun onServiceDisconnected(profile: Int) {
                service.value = null
            }
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        serviceRequested = adapter?.getProfileProxy(context, listener, BluetoothProfile.HEADSET) == true
        return serviceRequested
    }

    /** One wait for the headset's microphone, and what the log tells about it. */
    private inner class Opening {
        private val started = clock.markNow()
        private var connectedAfter: Duration? = null
        private var soundAfter: Duration? = null
        private var end = "the user or another app"

        /** The user has pressed the headset's button again, or Android has given up the connection. */
        private var stopped = false

        /** Before Android has agreed, a stop can only be about something earlier. */
        private var agreed = false

        /** Before the connection is open, nothing else tells that it was stopped. */
        private val stopReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (agreed) stopped = true
            }
        }

        suspend fun run(): HeadsetResult {
            try {
                return withTimeoutOrNull(OPENING_LIMIT) { connect() }
                    ?: HeadsetResult.Unavailable.also { end = "the limit, ${missing()}" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                Log.w(TAG, "Waiting for the microphone failed: ${e.javaClass.simpleName}")
                end = FAILURE
                return HeadsetResult.Unavailable
            } finally {
                fun Duration?.text() = this?.let { "$inWholeMilliseconds ms" } ?: "never"
                Log.i(
                    TAG,
                    "Waiting for the microphone: connection after ${connectedAfter.text()}, " +
                        "first sound after ${soundAfter.text()}, ended by $end",
                )
            }
        }

        private suspend fun connect(): HeadsetResult {
            val headset = service.filterNotNull().first()
            // Exported, because Android's Bluetooth counts as another app.
            if (isStopProtected) {
                context.registerReceiver(stopReceiver, IntentFilter(STOP_VOICE_COMMAND), Context.RECEIVER_EXPORTED)
            }
            try {
                // Refused while there is any connection for calls, also one that is only being opened.
                while (!headset.requestConnection()) delay(RETRY)
                agreed = true
                // Android 17 opens the connection only for a recording or a sound.
                val current = Recording().also { recording = it }
                while (true) {
                    outcome(headset, current)?.let { return it }
                    delay(POLL)
                }
            } finally {
                if (isStopProtected) context.unregisterReceiver(stopReceiver)
            }
        }

        private fun outcome(headset: BluetoothHeadset, current: Recording): HeadsetResult? {
            // Of several headsets Android takes the one whose button was pressed, whichever it is asked for.
            if (!opened) {
                headset.openDevice()?.let {
                    device = it
                    last = it
                    opened = true
                    connectedAfter = connectedAfter ?: started.elapsedNow()
                }
            }
            val result = current.result
            return when {
                stopped || result == RecordingResult.Stopped -> {
                    end = "the headset or Android"
                    HeadsetResult.Stopped
                }
                result == RecordingResult.PermissionMissing -> {
                    end = "the missing permission"
                    HeadsetResult.MicrophoneNotAllowed
                }
                // Whether or not there was sound before.
                result != null -> {
                    end = FAILURE
                    HeadsetResult.Unavailable
                }
                current.heard -> {
                    soundAfter = started.elapsedNow()
                    end = "the sound"
                    HeadsetResult.Open
                }
                else -> null
            }
        }

        private fun missing() = when {
            service.value == null -> "without Bluetooth"
            device == null -> "without Android's consent"
            recording?.silenced == true -> "silenced by Android"
            !isOpen() -> "without a connection"
            recording?.fromHeadset != true -> "without the headset as the source"
            else -> "without any sound"
        }
    }

    /** Remembers the request only once Android has agreed, so that nobody else's recognition is ever stopped. */
    private fun BluetoothHeadset.requestConnection(): Boolean {
        val connected = connectedDevices
        // The last one, when it is opened again without its button.
        val wanted = connected.find { it == last } ?: connected.firstOrNull() ?: return false
        if (!startVoiceRecognition(wanted)) return false
        opened = false
        device = wanted
        return true
    }

    private fun BluetoothHeadset.openDevice() = connectedDevices.firstOrNull(::isAudioConnected)

    override val microphone = object : AudioSource {
        override suspend fun record(sink: AudioSink): RecordingResult = withContext(recordingDispatcher) {
            recording?.passOn(sink) ?: RecordingResult.Unavailable
        }
    }

    /**
     * Records from its creation on, in memory only, until [passOn] or [close] ends it. What comes before [passOn] only
     * shows whether the headset's microphone runs, and is thrown away. That includes the start sound.
     *
     * Keeps only sound that was surely the headset's: without its connection Android goes on with the phone's
     * microphone. So sound is held back until the next [check], and kept if the connection is then still open.
     */
    private inner class Recording : AudioSink {
        /** The headset's microphone runs. */
        @Volatile
        var heard = false
            private set

        /** At the last check the recording was the headset's, with its connection open. */
        @Volatile
        var fromHeadset = false
            private set

        /** Android gives this recording only zeros, because OFFKA may not record now. */
        @Volatile
        var silenced = false
            private set

        /** Somebody listens. */
        @Volatile
        private var wanted = false

        /** A recording broke before there was sound, and another was begun. */
        private var restarted = false

        /** Set once it has ended, unless by [close]. */
        @Volatile
        var result: RecordingResult? = null
            private set
        private var checkedAt: TimeMark? = null
        private val unchecked = ByteArrayOutputStream()

        /** Without a limit, because the recognizer can take long to start. Listening ends it soon enough. */
        private val sound = Channel<ByteArray>(Channel.UNLIMITED)
        val job: Job = scope.launch { result = recordSafely() }.also {
            it.invokeOnCompletion { cancelled ->
                // Nobody wants the rest after an end from outside. After any other a slow recognizer still gets it.
                if (cancelled != null || result == RecordingResult.Stopped) sound.cancel() else sound.close()
            }
        }

        /** It runs in nobody's call, so a failure would end OFFKA. */
        private suspend fun recordSafely(): RecordingResult = try {
            record()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Recording failed: ${e.javaClass.simpleName}")
            RecordingResult.Unavailable
        }

        private suspend fun record(): RecordingResult {
            while (true) {
                val result = context.recordSpeech(
                    sink = this,
                    tag = TAG,
                    dispatcher = recordingDispatcher,
                    prepare = ::direct,
                    ended = ::check,
                    waiting = { !heard },
                    onSilenced = { silenced = it },
                )
                if (result != RecordingResult.Unavailable) return result
                if (heard) {
                    // A headset that is switched off can break the recording first.
                    if (!isOpen()) return RecordingResult.Stopped
                    keepUnchecked()
                    return result
                }
                // The microphone may only not be ready yet. The opening limits this.
                restarted = true
                fromHeadset = false
                unchecked.reset()
                delay(RETRY)
            }
        }

        suspend fun passOn(sink: AudioSink): RecordingResult {
            wanted = true
            try {
                while (true) {
                    val chunk = sound.receiveCatching().getOrNull() ?: return result ?: RecordingResult.Unavailable
                    if (!sink.write(chunk, chunk.size)) return RecordingResult.SinkClosed
                }
            } finally {
                withContext(NonCancellable) { job.cancelAndJoin() }
            }
        }

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            if (wanted || !heard) unchecked.write(buffer, 0, length)
            return true
        }

        /** The headset may appear among the inputs only after Android has chosen it. */
        private fun direct(recorder: AudioRecord) {
            val input = headsetInput() ?: return
            if (recorder.preferredDevice?.id != input.id) recorder.preferredDevice = input
        }

        /** Does something only every [CHECK], because it asks Android. */
        private fun check(recorder: AudioRecord): RecordingResult? {
            if (checkedAt?.let { it.elapsedNow() < CHECK } == true) return null
            checkedAt = clock.markNow()
            // In this order, because the connection can open in between.
            val wasOpen = opened
            val isOpen = isOpen()
            // Without a recording Android 17 closes the connection by itself. After a break that may come late, and is
            // nobody's wish to stop.
            if (wasOpen && !isOpen && (heard || !restarted)) {
                return RecordingResult.Stopped.also { Log.i(TAG, "Connection was closed") }
            }
            if (!heard) {
                val wasFromHeadset = fromHeadset
                val isRouted = isRecorded(recorder)
                if (!isRouted) direct(recorder)
                fromHeadset = wasOpen && isOpen && isRouted
                // Zeros are what comes before the microphone runs.
                heard = wasFromHeadset && fromHeadset && unchecked.toByteArray().any { it != ZERO }
                unchecked.reset()
            } else {
                keepUnchecked()
            }
            return null
        }

        private fun keepUnchecked() {
            if (unchecked.size() > 0) sound.trySend(unchecked.toByteArray())
            unchecked.reset()
        }
    }

    private fun isOpen(): Boolean = device?.let { service.value?.isAudioConnected(it) } == true

    private fun headsetInput(): AudioDeviceInfo? = context.getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_INPUTS)
        .find(::isHeadset)

    /**
     * Also ends a connection that Android is still opening: it then closes it as soon as it is open. Android stops
     * the headset it has chosen, even if that is not the one asked for.
     */
    override fun close() {
        // First, because on Android 17 a recording can keep the connection open.
        val ended = recording?.job
        ended?.cancel()
        recording = null
        val requested = device ?: return
        device = null
        closing = Closing(clock.markNow() + CLOSING_LIMIT, opened, ended)
        service.value?.stopVoiceRecognition(requested)
        Log.i(TAG, "Connection closed")
    }

    override suspend fun awaitClosed() = withContext(mainDispatcher) {
        val current = closing ?: return@withContext
        while (!current.isGone() || current.recording?.isCompleted == false) {
            if (current.deadline.hasPassedNow()) {
                Log.w(TAG, "Connection was not seen closing in time")
                break
            }
            delay(POLL)
        }
        if (closing === current) closing = null
    }

    private fun Closing.isGone(): Boolean {
        val headset = service.value ?: return true
        if (headset.connectedDevices.isEmpty()) return true
        val open = headset.openDevice() != null
        if (open) seenOpen = true
        return seenOpen && !open
    }

    /**
     * A connection that [close] has ended. Android tells apps only that one is open, and not that one is being
     * opened, so before it was [seenOpen] it cannot be told whether it is gone or yet to come.
     */
    private class Closing(val deadline: TimeMark, var seenOpen: Boolean, val recording: Job?)

    internal companion object {
        private const val TAG = "Headset"
        private const val ZERO: Byte = 0
        private val POLL = 50.milliseconds
        private val CHECK = 100.milliseconds
        private val RETRY = 100.milliseconds

        private const val FAILURE = "a failure"

        /**
         * `Intent.ACTION_STOP_VOICE_COMMAND`. Android names it since API 36.1, and since then surely protects it. API
         * 36.0 has versions with and without that, which cannot be told apart.
         */
        const val STOP_VOICE_COMMAND = "android.intent.action.STOP_VOICE_COMMAND"

        /** For the connection and the first sound together. */
        val OPENING_LIMIT = 5.seconds
        val CLOSING_LIMIT = 1.seconds

        /** Whether [input] is a headset's microphone, reached through its connection for calls. */
        fun isHeadset(input: AudioDeviceInfo?) = input?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    }
}
