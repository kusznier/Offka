package app.kusz.offka.voice

import android.content.Context
import app.kusz.wakeprobe.Detector

/** The Balanced trial model with its frozen rule, for the debug trial only. Loading checks the model against its fixture. */
internal class WakeDetector(context: Context) : CommandDetector {
    private val probe = Detector(context, true)
    override val windows get() = probe.windows()
    override val hits get() = probe.hits()
    override val phraseCleared get() = probe.phraseCleared()
    override fun feed(samples: ShortArray, count: Int) = probe.feed(samples, count)
    override fun reset() = probe.reset()
    override fun close() = probe.close()
}
