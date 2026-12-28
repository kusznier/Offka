package app.kusz.offka.core.port

/** Places calls through Android. Used on one thread. */
interface Calls {
    /** Whether Android lets OFFKA read contacts. Without it no contact is searched for. */
    val contactsAllowed: Boolean

    /** Whether Android lets OFFKA place calls. Without it [place] fails. */
    val allowed: Boolean

    /**
     * Hands [number] over to Android and returns at once. Never throws a failure. Cancelling later does not undo it.
     */
    suspend fun place(number: String): ActionResult

    /**
     * Returns once a call has the phone's sound, so that giving the sound back lets no music in between. Returns
     * anyway after a few seconds, as when Android first asks which SIM card to use. Never throws a failure.
     */
    suspend fun awaitSound()
}
