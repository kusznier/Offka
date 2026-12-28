package app.kusz.offka.core.turn

import app.kusz.offka.core.port.ClockApp
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.port.ClockSetting

/** The phone's clock. Answers at once. */
internal class FakeClockApp : ClockApp {
    val set = mutableListOf<ClockSetting>()
    val problems = mutableMapOf<ClockKind, ClockProblem>()

    /** Only once it is called. */
    var refusal: ClockProblem? = null

    override fun problem(kind: ClockKind) = problems[kind]

    override fun set(setting: ClockSetting): ClockProblem? {
        set += setting
        return refusal
    }
}
