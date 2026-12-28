package app.kusz.offka.core.port

/** What the phone reports about Do Not Disturb. Printing it reveals nothing. */
sealed interface DoNotDisturbReading {
    data class State(val on: Boolean) : DoNotDisturbReading {
        override fun toString() = "State"
    }

    data object NoAccess : DoNotDisturbReading
    data object Unavailable : DoNotDisturbReading
}

/** What changing Do Not Disturb did, decided from the states read back from the phone. */
enum class DoNotDisturbOutcome { ENABLED, DISABLED, ALREADY_OFF, USER_CONTROLLED, NO_ACCESS, FAILED }

/** Remembers whether OFFKA itself turned Do Not Disturb on, so that it may turn off only its own. */
interface DoNotDisturbOwnership {
    /** False when unreadable: OFFKA then never treats the mode as its own. */
    suspend fun read(): Boolean

    /** Returns whether the value was stored. */
    suspend fun set(owned: Boolean): Boolean
}

/** Reads and changes Do Not Disturb. [set] reads the state back from the phone. Never throws. */
interface DoNotDisturb {
    suspend fun read(): DoNotDisturbReading
    suspend fun set(on: Boolean): DoNotDisturbOutcome
}
