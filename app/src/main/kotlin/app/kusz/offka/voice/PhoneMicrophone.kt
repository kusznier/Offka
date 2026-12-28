package app.kusz.offka.voice

import android.content.Context
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecordingResult

/** The phone's own microphone, or that of a wired headset, which Android itself then uses. */
class PhoneMicrophone(private val context: Context) : AudioSource {
    override suspend fun record(sink: AudioSink): RecordingResult =
        context.recordSpeech(sink, "PhoneMicrophone", captureTime = sink.needsCaptureTime())
}
