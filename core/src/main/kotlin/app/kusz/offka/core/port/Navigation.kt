package app.kusz.offka.core.port

/** Opens a route in the navigation app. */
interface Navigation {
    /** Returns as soon as the app has been called. Never throws a failure. Cancelling later does not undo it. */
    suspend fun navigate(target: NavigationTarget): ActionResult
}

sealed interface NavigationTarget {
    data class Point(val coordinates: Coordinates) : NavigationTarget

    /** Words for the navigation app to search for. */
    data class Search(val text: String) : NavigationTarget {
        override fun toString() = "Search"
    }
}
