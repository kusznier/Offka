package app.kusz.offka.core.port

/** The one place where home is kept. Always answers in bounded time and never throws a failure. */
interface HomeStore {
    suspend fun read(): HomeResult

    /** Replaces an earlier home. If this fails, the earlier one stays. */
    suspend fun save(home: Coordinates): SaveResult
}

sealed interface HomeResult {
    data class Saved(val home: Coordinates) : HomeResult

    data object NotSaved : HomeResult

    /** The storage failed, so whether there is a home is unknown. */
    data object Unreadable : HomeResult
}

enum class SaveResult { SAVED, FAILED }
