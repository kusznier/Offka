package app.kusz.offka.voice

import app.kusz.wakeprobe.Stream
import java.util.Locale

internal const val GRAPH_SIZE = 30000 / HOP
private val OFFSET = if (BALANCED) 20 else 0
internal fun Float.label() = String.format(Locale.ROOT, "%.4f", this)

internal data class Attempt(
    val start: Long, val peak: Float, val sustained: Float, val hit: Boolean,
    val threshold: Float, val noise: Boolean,
) {
    val reason get() = when {
        hit -> "trafienie"
        peak < threshold -> "poniżej progu"
        sustained < threshold -> "za krótko"
        else -> "brak ponownej gotowości"
    }

    fun summary() = "$start ms · $reason · maks. ${peak.label()} · $HOLD ramek ${sustained.label()}" +
        " · próg ${threshold.label()}" + if (noise) " · ciągły dźwięk" else ""
}

internal data class ScoreView(
    val graph: FloatArray, val time: Long, val threshold: Float, val armed: Boolean,
    val active: Attempt?, val history: List<Attempt>,
) {
    fun summary() = "$time ms · wynik ${graph.lastOrNull()?.label() ?: "—"} · próg ${threshold.label()}" +
        if (armed) " · gotowy" else " · czeka na ponowną gotowość"
}

/** One writer on the capture thread. Readers copy at display rate only. */
internal class Scores : Stream.Observer {
    val samples = Samples()
    @Volatile var requested = DEFAULT_THRESHOLD
        private set
    fun select(value: Float) {
        require(value in .3125f..1f)
        requested = value
        samples.clear()
    }

    private var threshold = DEFAULT_THRESHOLD
    private val graph = FloatArray(GRAPH_SIZE)
    private val recent = FloatArray(HOLD)
    private val history = ArrayDeque<Attempt>()
    private var frames = 0L
    private var armed = true
    private var floor = 8.0
    private var length = 0
    private var quiet = 0
    private var loud = 0
    private var peak = 0f
    private var sustained = 0f
    private var accepted = false

    @Synchronized fun reset(value: Float = requested) {
        samples.clear()
        threshold = value
        frames = 0
        armed = true
        floor = 8.0
        history.clear()
        graph.fill(0f)
        clearAttempt()
    }

    private fun clearAttempt() {
        length = 0
        loud = 0
        quiet = 0
        peak = 0f
        sustained = 0f
        accepted = false
        recent.fill(0f)
    }

    private fun attempt() = Attempt(OFFSET + (frames - length) * HOP, peak, sustained, accepted, threshold, length >= 8000/HOP)

    @Synchronized override fun frame(score: Float, rms: Double, hit: Boolean, armed: Boolean) {
        this.armed = armed
        graph[(frames++ % graph.size).toInt()] = score
        val sound = rms >= maxOf(24.0, floor * 2.5)
        // Follow falling noise quickly; limit how fast speech can raise the floor.
        val rate = if (rms < floor) .15 else .015
        floor += (rms.coerceAtMost(floor * 3) - floor) * if (BALANCED) 1 - kotlin.math.sqrt(1 - rate) else rate
        floor = floor.coerceAtLeast(8.0)
        if (length == 0 && !sound && !hit) return
        if (sound) {
            loud++
            quiet = 0
        } else quiet++
        accepted = accepted || hit
        peak = maxOf(peak, score)
        recent[length++ % recent.size] = score
        sustained = maxOf(sustained, recent.minOrNull()!!)
        if (quiet >= 500/HOP || length >= 8000/HOP) {
            if (loud >= 60/HOP || accepted) {
                if (history.size == 20) history.removeLast()
                history.addFirst(attempt())
                samples.consider(when {
                    accepted -> Candidate.HIT
                    peak >= threshold * .7f -> Candidate.NEAR
                    else -> Candidate.SOUND
                })
            }
            clearAttempt()
        }
    }

    @Synchronized fun view(): ScoreView {
        val size = minOf(frames, graph.size.toLong()).toInt()
        val data = FloatArray(size) { graph[((frames - size + it) % graph.size).toInt()] }
        return ScoreView(data, frames * HOP + if (frames > 0) OFFSET else 0, threshold, armed,
            if (loud >= 60/HOP || accepted) attempt() else null, history.toList())
    }
}
