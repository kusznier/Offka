package app.kusz.offka.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.annotation.RequiresPermission
import app.kusz.offka.Log
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecordingResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Records with Android's own recorder, as [AudioSource.record] promises. [prepare] can choose the microphone.
 * [ended] is asked before each read, at least every [POLL_MILLIS], and ends the recording with its result.
 * While [waiting] says that the microphone may not run yet, nothing but a failure ends the recording by itself.
 * [onSilenced] is told now and then whether Android silences the recording.
 */
internal suspend fun Context.recordSpeech(
    sink: AudioSink,
    tag: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    prepare: (AudioRecord) -> Unit = {},
    ended: (AudioRecord) -> RecordingResult? = { null },
    waiting: () -> Boolean = { false },
    onSilenced: (Boolean) -> Unit = {},
    captureTime: Boolean = false,
): RecordingResult = withContext(dispatcher) {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        return@withContext RecordingResult.PermissionMissing
    }
    val recorder = createRecorder(tag) ?: return@withContext RecordingResult.Unavailable
    try {
        prepare(recorder)
        if (recorder.start(tag)) {
            recorder.copyTo(sink, tag, ended, waiting, onSilenced, captureTime)
        } else RecordingResult.Unavailable
    } finally {
        // Releasing also stops the recording.
        recorder.release()
        Log.i(tag, "Microphone released")
    }
}

@RequiresPermission(Manifest.permission.RECORD_AUDIO)
private fun createRecorder(tag: String): AudioRecord? {
    val recorder = try {
        AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(AudioSource.SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(BUFFER_BYTES)
            .build()
    } catch (e: RuntimeException) {
        // Unsupported format, no input device, or the permission withdrawn just now.
        Log.w(tag, "Microphone could not be opened: ${e.javaClass.simpleName}")
        return null
    }
    if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        recorder.release()
        return null
    }
    return recorder
}

private fun AudioRecord.start(tag: String): Boolean {
    try {
        startRecording()
    } catch (e: IllegalStateException) {
        Log.w(tag, "Microphone could not be started: ${e.javaClass.simpleName}")
        return false
    }
    return recordingState == AudioRecord.RECORDSTATE_RECORDING
}

/** Reads without blocking, so that cancelling takes effect within [POLL_MILLIS] even if the microphone stalls. */
private suspend fun AudioRecord.copyTo(
    sink: AudioSink,
    tag: String,
    ended: (AudioRecord) -> RecordingResult?,
    waiting: () -> Boolean,
    onSilenced: (Boolean) -> Unit,
    captureTime: Boolean,
): RecordingResult {
    val buffer = ByteArray(CHUNK_BYTES)
    var timestamp = if (captureTime) AudioTimestamp() else null
    var lastAudioAt = SystemClock.elapsedRealtime()
    var silenceCheckedAt = lastAudioAt
    var silencedChecks = 0
    var silenceLogged = false
    while (true) {
        ended(this)?.let { return it }
        // A silenced recording still delivers audio, but all zeros. Checked now and then: it is a system call.
        if (SystemClock.elapsedRealtime() - silenceCheckedAt >= SILENCED_CHECK_MILLIS) {
            silenceCheckedAt = SystemClock.elapsedRealtime()
            silencedChecks = if (activeRecordingConfiguration?.isClientSilenced == true) silencedChecks + 1 else 0
            val silenced = silencedChecks >= SILENCED_CHECKS
            onSilenced(silenced)
            if (silenced) {
                if (!silenceLogged) Log.w(tag, "Microphone silenced by the system")
                silenceLogged = true
                if (!waiting()) return RecordingResult.Unavailable
            }
        }
        val count = read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
        when {
            count < 0 -> {
                Log.w(tag, "Microphone broke: $count")
                return RecordingResult.Unavailable
            }
            count > 0 -> {
                timestamp?.let {
                    val age = captureAge(it) ?: return RecordingResult.Unavailable
                    sink.captureTime(it.framePosition, age)
                    timestamp = null
                }
                if (!sink.write(buffer, count)) return RecordingResult.SinkClosed
                lastAudioAt = SystemClock.elapsedRealtime()
            }
            !waiting() && SystemClock.elapsedRealtime() - lastAudioAt > STALL_MILLIS -> {
                Log.w(tag, "Microphone stalled")
                return RecordingResult.Unavailable
            }
        }
        delay(POLL_MILLIS)
    }
}

/** Keep the first read out of the prepared source until its capture clock is known. */
private suspend fun AudioRecord.captureAge(timestamp: AudioTimestamp): Long? {
    repeat(3) { attempt ->
        if (attempt > 0) delay(POLL_MILLIS)
        if (getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS &&
            timestamp.framePosition > 0 && timestamp.nanoTime > 0
        ) {
            val age = System.nanoTime() - timestamp.nanoTime
            if (age >= 0) return age
        }
    }
    return null
}

private const val POLL_MILLIS = 20L
private const val STALL_MILLIS = 2_000L
private const val SILENCED_CHECK_MILLIS = 500L

/** Twice in a row, because Android may silence an app briefly while it is coming to the screen. */
private const val SILENCED_CHECKS = 2

/** Holds what is said while the recognizer is still starting. */
private const val BUFFER_BYTES = 2 * AudioSource.BYTES_PER_SECOND

private const val CHUNK_BYTES = AudioSource.BYTES_PER_SECOND / 10
