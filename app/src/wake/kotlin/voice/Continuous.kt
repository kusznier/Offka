package app.kusz.offka.voice

import app.kusz.offka.core.port.AudioSink
import app.kusz.wakeprobe.Stream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal const val LIMIT_MS = 1_800_000L
internal suspend fun timedTraining(block: suspend () -> Unit) = withTimeout(LIMIT_MS) { block() }
private const val RATE = 16000
private const val RESERVE = 16L shl 20
private const val ROOT = "wake-continuous-v1"

internal fun deleteContinuous(root: File): Boolean {
    val dir = File(root, ROOT)
    return !dir.exists() || dir.deleteRecursively()
}

/** Snapshot the last delivered sample boundary synchronously, never the later IO position. */
internal class TrainingCursor(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    val marked = MutableStateFlow(0)
    val ready = MutableStateFlow(false)
    private var closed = false
    private var boundary = 0
    private var updated = 0L
    private val pending = ArrayDeque<Int>()
    private var last = -1
    private val taps = mutableListOf<Int>()

    @Synchronized fun advance(samples: Int) {
        boundary = samples
        updated = clock()
        ready.value = !closed && boundary >= 3 * RATE
    }

    @Synchronized fun mark() {
        if (!ready.value || last == boundary || clock() - updated > 150) return
        pending.addLast(boundary)
        taps.add(boundary)
        last = boundary
        marked.value++
    }

    @Synchronized fun nearTap(sample: Int): Boolean {
        val i = taps.binarySearch(sample - RATE).let { if (it < 0) -it - 1 else it }
        return i < taps.size && taps[i] <= sample + 3 * RATE
    }

    @Synchronized fun drain(): List<Int> =
        if (pending.isEmpty()) emptyList() else pending.toList().also { pending.clear() }

    @Synchronized fun seal() {
        closed = true
        ready.value = false
    }
}

/** A new directory per uninterrupted stream. Only synced prefixes are recoverable. */
internal suspend fun saveContinuous(
    root: File, cursor: TrainingCursor, clock: () -> Long,
    feed: (ShortArray, Int) -> Unit, report: (String) -> Unit,
    capture: suspend (AudioSink) -> Unit,
) {
    if (root.usableSpace < RESERVE + LIMIT_MS * 32) throw java.io.IOException()
    val dir = File(File(root, ROOT), UUID.randomUUID().toString())
    check(dir.mkdirs())
    File(dir, "audio.pcm").outputStream().use { audio ->
        File(dir, "index.tsv").outputStream().use { index ->
            var samples = 0
            var checkpoint = 0
            val pcm = ShortArray(1600)
            var last = clock()
            var origin: Long? = null
            var signal = last
            fun commit(kind: String) {
                audio.fd.sync()
                for (tap in cursor.drain()) index.write("tap\t$tap\n".toByteArray())
                index.write("$kind\t$samples\n".toByteArray())
                index.fd.sync()
                checkpoint = samples
            }
            try {
                capture(object : AudioSink {
                    override suspend fun write(buffer: ByteArray, length: Int): Boolean {
                        currentCoroutineContext().ensureActive()
                        val now = clock()
                        check(now - last in 0..250 && length in 2..3200 && length % 2 == 0)
                        last = now
                        val count = length / 2
                        val start = origin ?: (now - count / 16).also { origin = it }
                        check(kotlin.math.abs(now - start - (samples + count) / 16) <= 150)
                        check(samples + count <= LIMIT_MS * 16)
                        for (i in 0 until count) {
                            pcm[i] = ((buffer[i*2].toInt() and 255) or (buffer[i*2+1].toInt() shl 8)).toShort()
                            if (pcm[i].toInt() != 0) signal = now
                        }
                        check(now - signal < 2000)
                        audio.write(buffer, 0, length)
                        samples += count
                        cursor.advance(samples)
                        feed(pcm, count)
                        if (samples - checkpoint >= RATE) {
                            if (dir.usableSpace <= RESERVE) throw java.io.IOException()
                            commit("sync")
                            val seconds = samples / RATE
                            report("%02d:%02d".format(seconds / 60, seconds % 60))
                        }
                        return true
                    }
                })
            } finally {
                cursor.seal()
                commit("end")
            }
        }
    }
}

internal class TrainingEvents : Stream.Observer {
    private var frame = 0
    private var loud = 0
    private var quiet = 0
    private var hitInEvent = false
    private var other = 0
    private val hits = mutableListOf<Int>()
    override fun frame(score: Float, rms: Double, hit: Boolean, armed: Boolean) {
        frame++
        if (hit) {
            hits.add(480 + (frame - 1) * 160)
            hitInEvent = true
        }
        if (rms >= 100) {
            loud++
            quiet = 0
        } else if (++quiet >= 50) {
            if (loud >= 6 && !hitInEvent) other++
            loud = 0
            hitInEvent = false
        }
    }

    fun summary(cursor: TrainingCursor) =
        "Możliwe fałszywe trafienia: ${hits.count { !cursor.nearTap(it) }}\nInne dźwięki: $other"
}
