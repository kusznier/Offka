package app.kusz.offka.core.port

/** What OFFKA needs in order to work. */
enum class ReadinessItem {
    /** OFFKA is the phone's default assistant. */
    ASSISTANT,

    /** The microphone permission. */
    MICROPHONE,

    /** The permission for nearby devices, and OFFKA being what the button of a headset starts. */
    HEADSET,

    /** Marmalade with an engine for Polish. */
    RECOGNITION,

    /** A speech engine with a Polish voice. */
    VOICE,

    /** Access to notifications, without which Android lets OFFKA control no player and not Do Not Disturb. */
    PLAYBACK,
    HOME,

    /** The permissions to read contacts and to place calls. */
    CALLS,

    /** Reading the phone's log of calls, after the user turns calling back on in "Opcje". */
    CALL_BACK,

    /** The permissions to read the calendar and to add events. */
    CALENDAR,

    /** Opening apps. It needs no permission and is here so that its switch shows when off. */
    APPS,

    /** The permission to send SMS messages, after the user turns messages on. */
    MESSAGES,
    WHATSAPP,

    /** A clock app, and the permission to display over other apps, without which Android does not let it start. */
    CLOCK,
    VELA,

    /** ArchiveTune, which plays requested music. */
    ARCHIVETUNE,

    /** AARE, with OFFKA as its assistant. */
    AARE,
}

sealed interface CheckResult {
    data object READY : CheckResult

    /** The app is not installed or is disabled. */
    data object APP_MISSING : CheckResult
    data object OPTIONAL_APP_MISSING : CheckResult

    /** The app is there, if the item needs one, but not what else OFFKA needs. */
    data object NOT_SET_UP : CheckResult

    /** Android uses another app instead, or would ask which one to use. */
    data object OTHER_APP_USED : CheckResult

    /** The check failed or got no answer in time, so the state is unknown. */
    data object NOT_CHECKED : CheckResult

    /** Turned off by the user in "Opcje", or for calling back there. Not a problem. */
    data object OFF : CheckResult

    /** Turned off because its Android permission is missing. Not a problem, but must be fixed in settings. */
    data class Missing(val permission: MissingPermission) : CheckResult
}

/** The Android permission whose absence turns a function off. */
enum class MissingPermission {
    CONTACTS,
    PHONE,
    BLUETOOTH_CONNECT,
    NOTIFICATIONS,
    CALENDAR,
    CALL_LOG,
    SEND_SMS,
}

/** Checks one [ReadinessItem]. */
fun interface ReadinessCheck {
    /**
     * Always answers in bounded time and never throws a failure. Silent: it opens, says, records and changes
     * nothing. Cancelling returns at once.
     */
    suspend fun check(): CheckResult
}
