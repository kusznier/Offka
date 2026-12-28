package app.kusz.offka.voice

import kotlin.test.Test
import kotlin.test.assertEquals

class LoudnessTest {
    private val loudness = Loudness()

    /** A tenth of a second in which every sample is [sample]. */
    private fun block(sample: Int) =
        ByteArray(3_200) { index -> if (index % 2 == 0) sample.toByte() else (sample shr 8).toByte() }

    @Test
    fun `the quietest, the middle and the loudest tenth of a second are told`() {
        listOf(32_767, 328, 3_277, -3_277, 0).forEach { sample -> block(sample).let { loudness.add(it, it.size) } }
        assertEquals("-90/-20/0 dB", loudness.toString())
    }

    @Test
    fun `chunks of any size count alike, also odd ones`() {
        val sound = block(3_277) + block(3_277)
        for (start in sound.indices step 77) {
            val chunk = sound.copyOfRange(start, minOf(start + 77, sound.size)) + ByteArray(5) { 99 }
            loudness.add(chunk, chunk.size - 5)
        }
        assertEquals("-20/-20/-20 dB", loudness.toString())
    }

    @Test
    fun `less than a tenth of a second tells nothing`() {
        loudness.add(ByteArray(100), 100)
        assertEquals("unknown", loudness.toString())
    }
}
