package app.kusz.offka.core.port

/** Which sound stream is meant. */
enum class SoundKind { MUSIC, ASSISTANT }

/** One stream's level as read from the phone. [fixed] is whether nothing can change it. Printing it reveals no numbers. */
data class StreamVolume(val level: Int, val min: Int, val max: Int, val fixed: Boolean = false) {
    override fun toString() = "StreamVolume"
}

/** What a Command asks of a stream. */
sealed interface VolumeChange {
    val kind: SoundKind

    data class Step(
        override val kind: SoundKind,
        val direction: VolumeDirection,
        val amount: StepAmount = StepAmount.NORMAL,
    ) : VolumeChange {
        override fun toString() = "Step"
    }

    data class Percent(val percent: Int) : VolumeChange {
        override val kind: SoundKind get() = SoundKind.MUSIC
        override fun toString() = "Percent"
    }

    data object Mute : VolumeChange {
        override val kind: SoundKind get() = SoundKind.MUSIC
    }
}

enum class VolumeDirection { QUIETER, LOUDER }
enum class StepAmount { NORMAL, LARGE }

/** Reads and sets a stream. [set] returns the level read back from the phone. Never throws. */
interface Volume {
    suspend fun read(kind: SoundKind): StreamVolume?
    suspend fun set(kind: SoundKind, level: Int): StreamVolume?
}
