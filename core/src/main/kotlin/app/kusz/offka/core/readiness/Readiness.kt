package app.kusz.offka.core.readiness

import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.ReadinessItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the "Gotowość" screen shows. */
data class ReadinessState(
    /** The latest result of each item, null until there is one. */
    val results: Map<ReadinessItem, CheckResult?>,
)

/** The checks for one opening of the "Gotowość" screen. Used only on the single thread of [scope]'s dispatcher. */
class Readiness(
    private val scope: CoroutineScope,
    private val checks: Map<ReadinessItem, ReadinessCheck>,
) {
    private val mutableState = MutableStateFlow(ReadinessState(checks.mapValues { null }))
    val state: StateFlow<ReadinessState> = mutableState.asStateFlow()

    private var checking: Job? = null
    private var visible = false

    /** The screen is visible, perhaps again. Checks everything at once, so that no item waits for another. */
    fun shown() {
        visible = true
        refresh()
    }

    /** Checks again only while the screen is visible. Does nothing when the screen is hidden. */
    fun refresh() {
        if (!visible) return
        checking?.cancel()
        checking = scope.launch {
            checks.forEach { (item, check) ->
                launch {
                    val result = check.check()
                    // A result from before the user left may be outdated.
                    ensureActive()
                    mutableState.update { it.copy(results = it.results + (item to result)) }
                }
            }
        }
    }

    /** The screen is no longer visible. OFFKA never checks in the background. */
    fun hidden() {
        visible = false
        checking?.cancel()
    }
}

/** Whether "Prowadź do domu" has a home to use. */
fun homeCheck(homeStore: HomeStore) = ReadinessCheck {
    when (homeStore.read()) {
        is HomeResult.Saved -> CheckResult.READY
        // Saving it again also helps when it cannot be read.
        HomeResult.NotSaved, HomeResult.Unreadable -> CheckResult.NOT_SET_UP
    }
}
