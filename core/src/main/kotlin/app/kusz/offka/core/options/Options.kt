package app.kusz.offka.core.options

import app.kusz.offka.core.port.OptionsStore

/** What OFFKA does on a locked phone. */
enum class LockBehavior(val label: String) {
    ALL("Wszystko działa"),
    NO_PERSONAL("Bez danych osobistych"),
    NONE("Nic nie działa"),
}

/** When the phone listens for “Hej, Offka”. */
enum class WakeMode(val label: String) {
    OFF("Wyłączona"),
    CHARGING("Tylko przy ładowaniu"),
    ALWAYS("Zawsze"),
}

/** All choices from the "Opcje" screen, with their first values. Printing them reveals nothing. */
data class Options(
    val lockBehavior: LockBehavior = LockBehavior.ALL,
    val carBypassLock: Boolean = true,
    val calls: Boolean = true,
    val callback: Boolean = false,
    val calendarAndReminders: Boolean = true,
    val musicAndPlayback: Boolean = true,
    val apps: Boolean = true,
    /** Off until the user turns it on, even if Android has given the permission by itself. */
    val messages: Boolean = false,
    val closePanelAfterGlance: Boolean = true,
    val soundAfterAnswer: Boolean = true,
    val notificationApps: Set<String> = emptySet(),
    /** Used only by debug builds with the Balanced detector. */
    val wakeMode: WakeMode = WakeMode.OFF,
    val spokenAnswers: Boolean = true,
    val startSound: Boolean = true,
) {
    override fun toString() = "Options"
}

sealed interface OptionsResult {
    data class Read(val options: Options) : OptionsResult

    /** The options could not be read. Their first values apply until one is saved. */
    data object Unreadable : OptionsResult
}

/** The stored options, or their first values when they cannot be read. */
suspend fun OptionsStore.readOrFirst(): Options = when (val result = read()) {
    is OptionsResult.Read -> result.options
    OptionsResult.Unreadable -> Options()
}
