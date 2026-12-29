package app.kusz.offka.voice

import android.content.Context
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.WakeWordDetector
import app.kusz.wakeprobe.Detector
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class ProbeDetector(context: Context, private val scores: Scores) : WakeWordDetector {
    private val probe = Detector(context, BALANCED)
    private var applied = Float.NaN
    override val windows get() = probe.windows()
    override val hits get() = probe.hits()
    override fun feed(samples: ShortArray, count: Int) {
        val value = scores.requested
        if (value != applied) {
            probe.configure(value, scores)
            scores.reset(value)
            applied = value
        }
        probe.feed(samples, count)
        scores.samples.feed(samples, count)
    }
    override fun reset() {
        probe.reset()
        scores.reset(applied.takeUnless { it.isNaN() } ?: scores.requested)
    }
    override fun close() {
        scores.samples.consent(false)
        probe.close()
    }
}

/** Only the Balanced trial model's WakeDetector, in debug builds with it. The final ProbeDetector can never qualify. */
internal interface CommandDetector : WakeWordDetector {
    /** Positive evidence from fresh windows, including after a reset. */
    val phraseCleared: Boolean
}

internal suspend fun detect(
    detector: WakeWordDetector,
    clock: () -> Long,
    waitForClear: Boolean,
    report: suspend (String) -> Unit,
    record: suspend (AudioSink) -> RecordingResult,
): Boolean = detector.use {
    val sink = CountingSink(it, clock, waitForClear, report)
    val result = record(sink)
    currentCoroutineContext().ensureActive()
    if (result != RecordingResult.SinkClosed || !sink.requested) return@use false
    it.reset()
    true
}

/** No queue. Discard discontinuities; never publish partial or cancelled inference. */
internal class CountingSink(
    private val detector: WakeWordDetector,
    private val clock: () -> Long,
    private var waitForClear: Boolean = false,
    private val report: suspend (String) -> Unit,
) : AudioSink {
    private val pcm = ShortArray(1600)
    private val start = clock()
    private var signal = start
    private var last = start
    private var next = start
    private var frames = 0L
    private var windows = 0L
    private var hits = 0L
    private var gaps = 0
    var requested = false
        private set

    override suspend fun write(buffer: ByteArray, length: Int): Boolean {
        currentCoroutineContext().ensureActive()
        val now = clock()
        if (length !in 2..3200 || length % 2 != 0 || now - last > 250) {
            detector.reset()
            waitForClear = true
            gaps++
            last = now
            return gaps < 3
        }
        last = now
        val count = length / 2
        for (i in 0 until count) {
            pcm[i] = ((buffer[2*i].toInt() and 255) or (buffer[2*i+1].toInt() shl 8)).toShort()
            if (pcm[i].toInt() != 0) signal = now
        }
        if (now - signal >= 2000) return false
        val before = detector.windows
        val previous = detector.hits
        try {
            detector.feed(pcm, count)
        } finally {
            pcm.fill(0)
        }
        currentCoroutineContext().ensureActive()
        if (clock() - now > 100) {
            detector.reset()
            return false
        }
        frames += count
        windows += detector.windows - before
        hits += detector.hits - previous
        if (detector is CommandDetector) {
            if (waitForClear) {
                if (detector.windows > before && detector.hits == previous && detector.phraseCleared) waitForClear = false
            } else if (detector.hits > previous) {
                requested = true
                return false
            }
        }
        if (now >= next) {
            next = now + 1000
            report("LiteRT · t=$now ms · ${now-start} ms · próbki: $frames · okna: $windows · przerwy: $gaps · trafienia: $hits")
        }
        return true
    }
}
