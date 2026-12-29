package app.kusz.offka.voice

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal enum class Label { positive, offka, similar, cough, noise }
internal enum class Candidate(val title: String) {
    HIT("Trafienia"), NEAR("Blisko progu"), SOUND("Inne dźwięki")
}

internal class Clip(val kind: Candidate, val wav: ByteArray, val end: Long, val time: Long, val epoch: Long)

internal class Samples(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val ring = ShortArray(48000)
    private var cursor = 0
    private var size = 0
    private var last: Long? = null
    private var deadline = 0L
    private var position = 0L
    private var afterPositive = 0L
    private var eligibleAt = 0L
    private var soundAt = 0L
    private var selected = 0
    private var pending: Clip? = null
    private var epoch = 0L
    @Volatile var automatic = false
        private set
    @Volatile var enabled = false
        private set

    @Synchronized fun consent(allow: Boolean) {
        clear()
        automatic = false
        if (allow) {
            deadline = clock() + 1_800_000
            selected = 0
            eligibleAt = 0
            soundAt = 0
        }
        enabled = allow
    }

    @Synchronized fun optIn(value: Boolean) {
        clear()
        automatic = value && live()
    }

    private fun live(): Boolean {
        if (enabled && clock() >= deadline) consent(false)
        return enabled
    }

    @Synchronized fun clear() {
        epoch++
        discard()
        resetRing()
    }

    private fun discard() {
        pending?.wav?.fill(0)
        pending = null
    }

    private fun resetRing() {
        ring.fill(0)
        cursor = 0
        size = 0
        last = null
    }

    @Synchronized fun feed(input: ShortArray, count: Int) {
        if (!live()) return
        val now = clock()
        if (count !in 1..minOf(input.size, 1600)) return clear()
        // Drop the read straddling consent, a reset or a discontinuity.
        if (last?.let { now - it in 0..250 } != true) {
            clear()
            last = now
            return
        }
        last = now
        for (i in 0 until count) {
            ring[cursor] = input[i]
            cursor = (cursor + 1) % ring.size
        }
        size = minOf(size + count, ring.size)
        position += count
    }

    @Synchronized fun ready(): Boolean {
        if (last?.let { clock() - it !in 0..250 } == true) clear()
        return live() && size == ring.size
    }

    @Synchronized fun take(): ByteArray? {
        if (!ready()) return null
        discard()
        afterPositive = position + 128000
        return snapshot().also { resetRing() }
    }

    // Both endpoints refer to the end of a three-second clip. Eight seconds
    // between endpoints leaves five seconds between the closest edges.
    @Synchronized fun consider(kind: Candidate) {
        if (!automatic || !ready() || position < afterPositive || selected >= 40) return
        val now = clock()
        val old = pending
        if (old != null) {
            if (old.kind.ordinal <= kind.ordinal) return
        } else if (now < eligibleAt) return
        if (kind == Candidate.SOUND && now < soundAt) return
        var energetic = 0
        for (v in ring) if (kotlin.math.abs(v.toInt()) >= 80 && ++energetic >= 320) break
        if (energetic < 320) return
        discard()
        pending = Clip(kind, snapshot(), position, now, epoch)
    }

    @Synchronized fun poll(): Clip? {
        if (!ready()) return null
        val clip = pending ?: return null
        if (position - clip.end < 128000 || clock() - clip.time < 8000) return null
        pending = null
        selected++
        eligibleAt = clip.time + 15000
        if (clip.kind == Candidate.SOUND) soundAt = clip.time + 60000
        return clip
    }

    @Synchronized fun valid(clip: Clip) = live() && automatic && epoch == clip.epoch

    private fun snapshot(): ByteArray {
        val wav = ByteBuffer.allocate(96044).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(96036).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(96000)
        wav.asShortBuffer().put(ring, cursor, ring.size - cursor).put(ring, 0, cursor)
        return wav.array()
    }
}

internal class SampleStore(private val root: File) {
    private val extras = root.resolveSibling("wake-training")
    private val markers = extras.resolve("manual")
    private fun directory(kind: Candidate) = extras.resolve(kind.name)
    private fun entries(dir: File) = if (dir.exists()) checkNotNull(dir.listFiles()).toList() else emptyList()
    private fun owned() = entries(markers).filter { it.extension == "wav" && it.isFile }
        .map { root.resolve("positive").resolve(it.name) }.filter { it.isFile }
    private fun candidates(kind: Candidate) = entries(directory(kind)).filter { it.extension == "wav" && it.isFile }
    private fun files(): List<File> {
        if (!root.exists()) return emptyList()
        return root.listFiles()!!.flatMap { dir ->
            Label.valueOf(dir.name)
            dir.listFiles()!!.toList()
        }
    }

    @Synchronized fun counts(): Map<Label, Int> {
        val all = files()
        return all.filter { it.extension == "wav" }.groupingBy { Label.valueOf(it.parentFile!!.name) }.eachCount()
    }

    @Synchronized fun totals() = Totals(counts(), owned().size, Candidate.entries.associateWith { candidates(it).size })

    @Synchronized fun save(wav: ByteArray, kind: Candidate? = null, valid: () -> Boolean = { true }) {
        try {
            require(wav.size == 96044)
            if (!valid()) return
            val dir = kind?.let(::directory) ?: root.resolve("positive")
            check(dir.mkdirs() || dir.isDirectory)
            val id = UUID.randomUUID()
            val tmp = extras.resolve("$id.part")
            val file = dir.resolve("$id.wav")
            check(!file.exists())
            val marker = markers.resolve(file.name)
            if (kind == null) {
                check(markers.mkdirs() || markers.isDirectory)
                check(marker.createNewFile())
            }
            try {
                tmp.writeBytes(wav)
                if (valid()) check(tmp.renameTo(file))
            } finally {
                if (kind == null && !file.exists()) check(marker.delete())
                if (tmp.exists()) check(tmp.delete())
            }
        } finally {
            wav.fill(0)
        }
    }

    @Synchronized fun undo() {
        remove(checkNotNull(owned().maxByOrNull { it.lastModified() }))
    }

    private fun remove(file: File) {
        check(file.delete())
        check(markers.resolve(file.name).delete())
    }

    @Synchronized fun deleteNew() {
        cleanParts()
        owned().forEach(::remove)
        Candidate.entries.forEach { kind ->
            entries(directory(kind)).filter { it.extension in listOf("wav", "part") }.forEach { check(it.delete()) }
        }
    }

    @Synchronized fun cleanParts() {
        entries(extras).filter { it.extension == "part" && it.isFile }.forEach { check(it.delete()) }
    }
}

internal data class Totals(val labels: Map<Label, Int>, val manual: Int, val candidates: Map<Candidate, Int>)
