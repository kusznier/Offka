package app.kusz.offka.core.port

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime

/** The phone's own clock app, which sets timers and alarms without a screen. Used on one thread. */
interface ClockApp {
    /** What keeps timers or alarms from being set, null if nothing is known to. Changes nothing. */
    fun problem(kind: ClockKind): ClockProblem?

    /**
     * Hands [setting] over to the clock and returns at once. Null means that the clock was called, which tells nobody
     * what it did. Without the permission or a clock nothing is sent. Never throws a failure. Cancelling later does
     * not undo it.
     */
    fun set(setting: ClockSetting): ClockProblem?
}

enum class ClockKind { TIMER, ALARM }

enum class ClockProblem {
    /**
     * Without the permission to display over other apps Android silently keeps the clock from starting while nothing of
     * OFFKA is on the screen.
     */
    NOT_ALLOWED,
    NO_CLOCK,

    /** Android answered with an error. */
    REFUSED,
}

/** Printing it reveals nothing. */
sealed interface ClockSetting {
    val kind: ClockKind

    /** From one second to 24 hours, in whole seconds. */
    data class Timer(val length: Duration) : ClockSetting {
        override val kind get() = ClockKind.TIMER
        override fun toString() = "Timer"
    }

    /** Rings the next time [time] comes, or if there are [days] on each of them. */
    data class Alarm(val time: LocalTime, val days: Set<DayOfWeek> = emptySet()) : ClockSetting {
        override val kind get() = ClockKind.ALARM
        override fun toString() = "Alarm"
    }
}
