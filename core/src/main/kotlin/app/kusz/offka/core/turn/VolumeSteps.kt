package app.kusz.offka.core.turn

import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.StepAmount
import app.kusz.offka.core.port.StreamVolume
import app.kusz.offka.core.port.Volume
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.port.VolumeDirection
import java.math.BigDecimal
import java.math.RoundingMode

/** Whether a volume change ended at one end of the range. */
internal enum class VolumeLimit { LOUDEST, QUIETEST }

internal sealed interface VolumeOutcome {
    data class Reached(val percent: Int, val limit: VolumeLimit? = null) : VolumeOutcome {
        override fun toString() = "Reached"
    }

    data object Failed : VolumeOutcome
}

internal fun stepSize(range: Int, amount: StepAmount): Int {
    val percent = when (amount) {
        StepAmount.NORMAL -> 10
        StepAmount.LARGE -> 30
    }
    val size = BigDecimal(range).multiply(BigDecimal(percent))
        .divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toInt()
    return maxOf(1, size)
}

internal fun volumePercent(volume: StreamVolume): Int {
    val range = volume.max - volume.min
    if (range <= 0) return 0
    val level = volume.level.coerceIn(volume.min, volume.max) - volume.min
    return BigDecimal(level).multiply(BigDecimal(100))
        .divide(BigDecimal(range), 0, RoundingMode.HALF_UP).toInt().coerceIn(0, 100)
}

/** Changes [change] through [Volume], reading the stream before and after. Never throws. */
internal suspend fun Volume.change(change: VolumeChange): VolumeOutcome {
    val kind = change.kind
    val before = read(kind) ?: return VolumeOutcome.Failed
    if (before.max <= before.min) return VolumeOutcome.Failed
    val range = before.max - before.min
    val current = before.level.coerceIn(before.min, before.max)
    val floor = floorOf(kind, before)

    fun readBack(after: StreamVolume, target: Int): VolumeOutcome {
        val actual = after.level.coerceIn(after.min, after.max)
        // Android may already hold the level at its limit, as with headphones, and then that is the level reached.
        val atLimit = target > current && !after.fixed
        if (actual == current && !atLimit) return VolumeOutcome.Failed
        return VolumeOutcome.Reached(volumePercent(after))
    }

    return when (change) {
        is VolumeChange.Step -> {
            val size = stepSize(range, change.amount)
            val target = when (change.direction) {
                VolumeDirection.QUIETER -> (current - size).coerceAtLeast(floor).coerceAtMost(current)
                VolumeDirection.LOUDER -> (current + size).coerceAtMost(before.max).coerceAtLeast(current)
            }
            if (target == current) {
                val limit = when (change.direction) {
                    VolumeDirection.LOUDER -> VolumeLimit.LOUDEST.takeIf { current >= before.max }
                    VolumeDirection.QUIETER -> VolumeLimit.QUIETEST.takeIf { current <= floor }
                }
                return limit?.let { VolumeOutcome.Reached(volumePercent(before), it) } ?: VolumeOutcome.Failed
            }
            val after = set(kind, target) ?: return VolumeOutcome.Failed
            readBack(after, target)
        }
        is VolumeChange.Percent -> {
            val percent = change.percent.coerceIn(0, 100)
            val target = before.min + BigDecimal(range).multiply(BigDecimal(percent))
                .divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toInt()
            val clamped = target.coerceIn(before.min, before.max)
            if (clamped == current) return VolumeOutcome.Reached(volumePercent(before))
            val after = set(kind, clamped) ?: return VolumeOutcome.Failed
            readBack(after, clamped)
        }
        VolumeChange.Mute -> {
            val target = before.min
            if (target == current) return VolumeOutcome.Reached(volumePercent(before))
            val after = set(kind, target) ?: return VolumeOutcome.Failed
            readBack(after, target)
        }
    }
}

private fun floorOf(kind: SoundKind, volume: StreamVolume): Int =
    if (kind == SoundKind.ASSISTANT) volume.min.coerceAtLeast(1).coerceAtMost(volume.max) else volume.min
