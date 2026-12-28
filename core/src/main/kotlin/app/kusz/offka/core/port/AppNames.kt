package app.kusz.offka.core.port

/** The one place where the user's own names for apps are kept. Always answers in bounded time and never throws. */
interface AppNames {
    /** Null if the storage failed, so that it is unknown which names there are. */
    suspend fun read(): List<AppName>?

    /** Replaces the names with what [change] makes of them. If this fails, the earlier ones stay. */
    suspend fun update(change: (List<AppName>) -> List<AppName>): SaveResult
}

/** A name in the user's own words, and the [App.id] of the app meant by it. */
data class AppName(val name: String, val appId: String) {
    override fun toString() = "AppName"
}
