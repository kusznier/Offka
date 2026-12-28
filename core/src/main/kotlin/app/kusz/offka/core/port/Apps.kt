package app.kusz.offka.core.port

/** The apps in the phone's list of apps, without OFFKA itself. */
interface Apps {
    /** Reads them anew. Null if that fails. Always answers in bounded time and never throws a failure. */
    suspend fun read(): List<App>?
}

/** Printing it reveals nothing. */
data class App(
    /** What Android starts: the package, a slash and the part of it that opens. */
    val id: String,
    /** As in the phone's list of apps. The package if it has none. */
    val name: String,
) {
    override fun toString() = "App"
}

/** Opens apps, either on the phone or on the car's screen. */
interface AppOpener {
    /** Whether [open] can do nothing now, because the phone is locked. */
    val needsUnlock: Boolean

    /** Always answers in bounded time and never throws a failure. Cancelling later does not undo it. */
    suspend fun open(app: App): OpeningResult
}

sealed interface OpeningResult {
    /** An app called [name] was opened, which need not be the one asked for. */
    data class Opened(val name: String) : OpeningResult {
        override fun toString() = "Opened"
    }

    /** Something was opened, but it is unknown what. */
    data object OpenedUnknown : OpeningResult

    data object NeedsUnlock : OpeningResult

    data class Failed(val reason: FailureReason) : OpeningResult
}
