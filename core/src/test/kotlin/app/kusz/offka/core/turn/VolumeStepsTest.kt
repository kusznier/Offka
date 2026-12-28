package app.kusz.offka.core.turn

import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.StepAmount
import app.kusz.offka.core.port.StreamVolume
import app.kusz.offka.core.port.Volume
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.port.VolumeDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class VolumeStepsTest {
    private class FakeVolume(
        var music: StreamVolume = StreamVolume(level = 10, min = 0, max = 25),
        var assistant: StreamVolume = StreamVolume(level = 5, min = 0, max = 15),
    ) : Volume {
        val sets = mutableListOf<Pair<SoundKind, Int>>()
        var unreadable = false
        var refuseSet = false
        var fixed = false
        var cap: Int? = null

        override suspend fun read(kind: SoundKind): StreamVolume? = when {
            unreadable -> null
            kind == SoundKind.MUSIC -> music.copy(fixed = fixed)
            else -> assistant.copy(fixed = fixed)
        }

        override suspend fun set(kind: SoundKind, level: Int): StreamVolume? {
            sets += kind to level
            if (refuseSet) return null
            val current = if (kind == SoundKind.MUSIC) music else assistant
            if (fixed) return current.copy(fixed = true)
            val reached = level.coerceIn(current.min, current.max).let { cap?.let { max -> minOf(it, max) } ?: it }
            val after = current.copy(level = reached)
            if (kind == SoundKind.MUSIC) music = after else assistant = after
            return after
        }
    }

    private fun change(change: VolumeChange, volume: Volume = FakeVolume()) = runTest { volume.change(change) }

    @Test
    fun `a step is ten percent of the range, at least one level`() {
        mapOf(
            (25 to StepAmount.NORMAL) to 3,
            (25 to StepAmount.LARGE) to 8,
            (15 to StepAmount.NORMAL) to 2,
            (15 to StepAmount.LARGE) to 5,
            (10 to StepAmount.NORMAL) to 1,
            (10 to StepAmount.LARGE) to 3,
            (5 to StepAmount.NORMAL) to 1,
            (5 to StepAmount.LARGE) to 2,
            (1 to StepAmount.NORMAL) to 1,
            (1 to StepAmount.LARGE) to 1,
            (0 to StepAmount.NORMAL) to 1,
            (100 to StepAmount.NORMAL) to 10,
            (100 to StepAmount.LARGE) to 30,
        ).forEach { (input, expected) ->
            assertEquals(expected, stepSize(input.first, input.second), "${input.first} ${input.second}")
        }
    }

    @Test
    fun `the spoken percentage is that of the level reached`() {
        mapOf(
            StreamVolume(0, 0, 25) to 0,
            StreamVolume(5, 0, 25) to 20,
            StreamVolume(10, 0, 25) to 40,
            StreamVolume(13, 0, 25) to 52,
            StreamVolume(25, 0, 25) to 100,
            StreamVolume(99, 0, 25) to 100,
            StreamVolume(-5, 0, 25) to 0,
            StreamVolume(5, 5, 15) to 0,
            StreamVolume(10, 5, 15) to 50,
            StreamVolume(15, 5, 15) to 100,
            StreamVolume(10, 10, 10) to 0,
        ).forEach { (volume, percent) -> assertEquals(percent, volumePercent(volume), "$volume") }
    }

    @Test
    fun `a normal step changes the music and reads it back`() = runTest {
        val port = FakeVolume(music = StreamVolume(10, 0, 25))
        val outcome = port.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.QUIETER))
        assertEquals(VolumeOutcome.Reached(28), outcome)
        assertEquals(listOf(SoundKind.MUSIC to 7), port.sets)
        assertEquals(7, port.music.level)

        val louder = port.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.LOUDER))
        assertEquals(VolumeOutcome.Reached(40), louder)
        assertEquals(10, port.music.level)
    }

    @Test
    fun `a large step moves about thirty percent of the range`() = runTest {
        val port = FakeVolume(music = StreamVolume(20, 0, 25))
        val outcome = port.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.QUIETER, StepAmount.LARGE))
        assertEquals(VolumeOutcome.Reached(48), outcome)
        assertEquals(12, port.music.level)
    }

    @Test
    fun `both ends of the music range`() = runTest {
        val loud = FakeVolume(music = StreamVolume(25, 0, 25))
        assertEquals(
            VolumeOutcome.Reached(100, VolumeLimit.LOUDEST),
            loud.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.LOUDER)),
        )
        assertEquals(emptyList(), loud.sets)

        val quiet = FakeVolume(music = StreamVolume(0, 0, 25))
        assertEquals(
            VolumeOutcome.Reached(0, VolumeLimit.QUIETEST),
            quiet.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.QUIETER)),
        )
        assertEquals(emptyList(), quiet.sets)

        val nearQuiet = FakeVolume(music = StreamVolume(1, 0, 25))
        assertEquals(
            VolumeOutcome.Reached(0),
            nearQuiet.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.QUIETER)),
        )
        assertEquals(0, nearQuiet.music.level)
    }

    @Test
    fun `OFFKA's voice is never turned down to nothing`() = runTest {
        val floor = FakeVolume(assistant = StreamVolume(1, 0, 15))
        assertEquals(
            VolumeOutcome.Reached(7, VolumeLimit.QUIETEST),
            floor.change(VolumeChange.Step(SoundKind.ASSISTANT, VolumeDirection.QUIETER)),
        )
        assertEquals(1, floor.assistant.level)
        assertEquals(emptyList(), floor.sets)

        val nearFloor = FakeVolume(assistant = StreamVolume(2, 0, 15))
        assertEquals(
            VolumeOutcome.Reached(7),
            nearFloor.change(VolumeChange.Step(SoundKind.ASSISTANT, VolumeDirection.QUIETER)),
        )
        assertEquals(1, nearFloor.assistant.level)

        val top = FakeVolume(assistant = StreamVolume(15, 0, 15))
        assertEquals(
            VolumeOutcome.Reached(100, VolumeLimit.LOUDEST),
            top.change(VolumeChange.Step(SoundKind.ASSISTANT, VolumeDirection.LOUDER)),
        )
        assertEquals(emptyList(), top.sets)
    }

    @Test
    fun `a percentage sets the nearest level and reports the real one`() = runTest {
        val port = FakeVolume(music = StreamVolume(5, 0, 25))
        assertEquals(VolumeOutcome.Reached(52), port.change(VolumeChange.Percent(50)))
        assertEquals(13, port.music.level)
        assertEquals(VolumeOutcome.Reached(52), port.change(VolumeChange.Percent(50)))
        assertEquals(listOf(SoundKind.MUSIC to 13), port.sets)
        assertEquals(VolumeOutcome.Reached(40), port.change(VolumeChange.Percent(40)))
        assertEquals(10, port.music.level)
        assertEquals(VolumeOutcome.Reached(0), port.change(VolumeChange.Percent(0)))
        assertEquals(0, port.music.level)
        assertEquals(VolumeOutcome.Reached(100), port.change(VolumeChange.Percent(100)))
        assertEquals(25, port.music.level)
    }

    @Test
    fun `a percentage respects a minimum other than zero`() = runTest {
        val port = FakeVolume(music = StreamVolume(5, 5, 15))
        assertEquals(VolumeOutcome.Reached(50), port.change(VolumeChange.Percent(50)))
        assertEquals(10, port.music.level)
        assertEquals(VolumeOutcome.Reached(0), port.change(VolumeChange.Percent(0)))
        assertEquals(5, port.music.level)
        assertEquals(VolumeOutcome.Reached(100), port.change(VolumeChange.Percent(100)))
        assertEquals(15, port.music.level)
    }

    @Test
    fun `muting sets the music to nothing`() = runTest {
        val port = FakeVolume(music = StreamVolume(5, 0, 25))
        assertEquals(VolumeOutcome.Reached(0), port.change(VolumeChange.Mute))
        assertEquals(0, port.music.level)
        assertEquals(listOf(SoundKind.MUSIC to 0), port.sets)
        assertEquals(VolumeOutcome.Reached(0), port.change(VolumeChange.Mute))
        assertEquals(listOf(SoundKind.MUSIC to 0), port.sets)
    }

    @Test
    fun `Android may reach a lower level than asked and that is reported`() = runTest {
        val port = FakeVolume(music = StreamVolume(5, 0, 25)).apply { cap = 20 }
        assertEquals(VolumeOutcome.Reached(80), port.change(VolumeChange.Percent(100)))
        assertEquals(listOf(SoundKind.MUSIC to 25), port.sets)
        assertEquals(20, port.music.level)
    }

    @Test
    fun `a level that Android already holds at its limit is told as reached`() = runTest {
        val port = FakeVolume(music = StreamVolume(20, 0, 25)).apply { cap = 20 }
        assertEquals(VolumeOutcome.Reached(80), port.change(VolumeChange.Percent(100)))
        assertEquals(
            VolumeOutcome.Reached(80),
            port.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.LOUDER)),
        )
        port.fixed = true
        assertEquals(VolumeOutcome.Failed, port.change(VolumeChange.Percent(100)))
    }

    @Test
    fun `a fixed output or an unreadable stream fails without changing anything`() = runTest {
        val fixed = FakeVolume(music = StreamVolume(5, 0, 25)).apply { fixed = true }
        val outcome = fixed.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.LOUDER))
        assertEquals(VolumeOutcome.Failed, outcome)
        assertEquals(5, fixed.music.level)

        val unreadable = FakeVolume().apply { unreadable = true }
        assertEquals(VolumeOutcome.Failed, unreadable.change(VolumeChange.Mute))
        assertEquals(emptyList(), unreadable.sets)

        val refusing = FakeVolume().apply { refuseSet = true }
        assertEquals(
            VolumeOutcome.Failed,
            refusing.change(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.LOUDER)),
        )
        assertEquals(10, refusing.music.level)

        val noRange = FakeVolume(music = StreamVolume(5, 5, 5))
        assertEquals(VolumeOutcome.Failed, noRange.change(VolumeChange.Percent(50)))
    }
}
