package app.kusz.offka.core.port

/** Where OFFKA notes what happened, for finding out later why something went wrong. */
fun interface EventLog {
    /**
     * Returns at once and never throws a failure. [event] holds only kinds of events and results, durations and counts:
     * never words, names, titles, numbers of contacts or places.
     */
    fun note(event: String)
}
