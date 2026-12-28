package app.kusz.offka.core.port

/** The one place where it is kept whom the user means by a name. Always answers in bounded time and never throws. */
interface ContactNames {
    /** Null if the storage failed, so that it is unknown which names there are. */
    suspend fun read(): List<RememberedName>?

    /** Replaces the names with what [change] makes of them. If this fails, the earlier ones stay. */
    suspend fun update(change: (List<RememberedName>) -> List<RememberedName>): SaveResult
}

/** A name in the user's own words, and the contact meant by it. */
data class RememberedName(
    /** What was said before the name, which tells its grammatical form. Null for a name that was typed. */
    val preposition: String?,
    val name: String,
    val contact: ContactReference,
) {
    override fun toString() = "RememberedName"
}
