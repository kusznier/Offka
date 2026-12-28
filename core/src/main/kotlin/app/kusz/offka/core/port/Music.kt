package app.kusz.offka.core.port

/** Starts music the user asked for. */
interface Music {
    /** Whether the player is there and OFFKA has the access it needs. Without them [play] fails. */
    val available: Boolean

    /**
     * Has the player search for [name] and play what it finds. It works only while OFFKA does not hold the sound,
     * and returns once the player plays. Always answers in bounded time and never throws a failure. Cancelling later
     * does not undo it.
     */
    suspend fun play(name: String): ActionResult
}
