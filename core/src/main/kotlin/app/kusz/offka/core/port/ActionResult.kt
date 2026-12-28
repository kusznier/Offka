package app.kusz.offka.core.port

/** How carrying out a Command went, as far as the adapter can tell. */
sealed interface ActionResult {
    /** The other app was called. What it did with the request cannot be checked. */
    data object Started : ActionResult

    /** Nothing was called, because the phone is locked. */
    data object NeedsUnlock : ActionResult

    data class Failed(val reason: FailureReason) : ActionResult
}

enum class FailureReason {
    /** The app is not installed or is disabled. */
    APP_MISSING,

    /** Android did not let the app be opened this way. */
    REFUSED,

    /** AARE takes commands only from its chosen assistant, which OFFKA is not. */
    NOT_CAR_ASSISTANT,

    /** AARE did not call the navigation app or open the app, gave an answer that cannot be read, or is missing. */
    CAR_REFUSED,

    /** AARE did not answer in time. It may still carry the command out. */
    CAR_SILENT,

    /** Android lets OFFKA control players only with access to notifications. */
    NO_NOTIFICATION_ACCESS,

    /** No player was playing, or it has been closed since. */
    NOTHING_PLAYING,

    /** The player does not offer the command. */
    NOT_SUPPORTED,

    /** No player was seen playing in time. It may still start. */
    NOT_RESUMED,

    /** The player was not seen playing the requested music in time. It may still start. */
    NOT_STARTED,

    /** Calling is off because Android does not let OFFKA read contacts. */
    NO_CONTACTS,

    /** Calling is off because Android does not let OFFKA place calls. */
    NO_PHONE,

    /** The contacts could not be read. */
    CONTACTS_UNREADABLE,

    /** The phone's list of apps could not be read. */
    APPS_UNREADABLE,

    /** AARE does not offer the app on the car's screen. */
    NOT_IN_CAR,
}
