package app.kusz.offka.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import androidx.car.app.CarContext
import androidx.car.app.media.CarAudioRecord
import app.kusz.offka.Log
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecordingResult
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The Car Microphone, opened through the app that runs the car's screen while [carContext] names one. */
class CarMicrophone(
    private val context: Context,
    private val carContext: () -> CarContext?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val createRecorder: (CarContext) -> CarAudioRecord = CarAudioRecord::create,
    /** Audio sessions in which other apps are recording speech from the phone. */
    private val phoneRecordings: () -> Set<Int> = context::speechRecordings,
) : AudioSource {

    override suspend fun record(sink: AudioSink): RecordingResult = withContext(dispatcher) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return@withContext RecordingResult.PermissionMissing
        }
        val car = carContext() ?: return@withContext RecordingResult.Unavailable
        val recorder = createRecorder(car)
        val earlier = phoneRecordings()
        // Ends only after the reader has, also when cancelled.
        coroutineScope {
            try {
                if (recorder.start()) {
                    forward(readFrom(recorder), sink) { (phoneRecordings() - earlier).isNotEmpty() }
                } else {
                    RecordingResult.Unavailable
                }
            } finally {
                // Ends a read in progress, which cancelling the reader does not. Cancelling it ends its wait to hand
                // over sound that nobody takes any more.
                recorder.stop()
                coroutineContext.cancelChildren()
                Log.i(TAG, "Microphone released")
            }
        }
    }

    /** Asks the other app and waits for its answer. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun CarAudioRecord.start(): Boolean = try {
        startRecording()
        true
    } catch (e: RuntimeException) {
        // The other app failed or is gone.
        Log.w(TAG, "Microphone could not be opened: ${e.javaClass.simpleName}")
        false
    }

    private fun CarAudioRecord.stop() {
        try {
            stopRecording()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Microphone could not be closed: ${e.javaClass.simpleName}")
        }
    }

    /** Reads on a thread of its own, because a read blocks until there is sound. Closed once there is no more. */
    private fun CoroutineScope.readFrom(recorder: CarAudioRecord): ReceiveChannel<ByteArray> {
        val chunks = Channel<ByteArray>()
        launch(Dispatchers.IO) {
            val buffer = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
            while (true) {
                val count = try {
                    recorder.read(buffer, 0, buffer.size)
                } catch (_: IllegalStateException) {
                    // Stopped between two reads.
                    END
                }
                if (count < 0) break
                if (count > 0) chunks.send(buffer.copyOf(count))
            }
            chunks.close()
        }
        return chunks
    }

    private suspend fun forward(
        chunks: ReceiveChannel<ByteArray>,
        sink: AudioSink,
        phoneRecords: () -> Boolean,
    ): RecordingResult {
        var phoneReported = false
        var untilPhoneCheck = 0
        var next = withTimeoutOrNull(SILENCE_LIMIT) { chunks.firstSound() }
        while (true) {
            if (next == null) {
                Log.w(TAG, "Microphone is silent")
                return RecordingResult.Unavailable
            }
            val chunk = next.getOrNull() ?: return RecordingResult.Stopped.also { Log.i(TAG, "Microphone was closed") }
            // The other app does not tell when it sends the phone's sound. Checked now and then: it is a system call.
            untilPhoneCheck -= chunk.size
            if (!phoneReported && untilPhoneCheck < 0) {
                untilPhoneCheck = PHONE_CHECK_BYTES
                if (phoneRecords()) {
                    Log.i(TAG, "The sound is the phone's")
                    phoneReported = true
                    sink.onPhoneSound()
                }
            }
            if (!sink.write(chunk, chunk.size)) return RecordingResult.SinkClosed
            next = withTimeoutOrNull(SILENCE_LIMIT) { chunks.receiveCatching() }
        }
    }

    /** Leaves out the zeros that a muted microphone sends, so that they do not pass for sound. */
    private suspend fun ReceiveChannel<ByteArray>.firstSound(): ChannelResult<ByteArray> {
        while (true) {
            val chunk = receiveCatching()
            if (chunk.getOrNull()?.all { it == ZERO } != true) return chunk
        }
    }

    internal companion object {
        private const val TAG = "CarMicrophone"
        private const val END = -1
        private const val ZERO: Byte = 0
        private const val PHONE_CHECK_BYTES = AudioSource.BYTES_PER_SECOND / 2

        /** As long as the phone's own microphone may stall. */
        val SILENCE_LIMIT = 2.seconds
    }
}

/** Android hides whose they are, but not what for. AARE records the phone for speech recognition. */
private fun Context.speechRecordings(): Set<Int> =
    getSystemService(AudioManager::class.java).activeRecordingConfigurations
        .filter { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_RECOGNITION }
        .mapTo(mutableSetOf()) { it.clientAudioSessionId }
