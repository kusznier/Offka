package app.kusz.offka.core.port

/** The phone's contacts. OFFKA never changes them. */
interface Contacts {
    /**
     * Reads all contacts anew, and finds those that [references] mean, also after they were renamed. Always answers in
     * bounded time and never throws a failure.
     */
    suspend fun read(references: Collection<ContactReference> = emptyList()): ContactsResult

    /**
     * What to store for the contact at [address], as Android's own list of contacts gives it. Null if it cannot be
     * read. Always answers in bounded time and never throws a failure.
     */
    suspend fun reference(address: String): ContactReference?
}

sealed interface ContactsResult {
    /** [referenced] lacks the contacts that no longer exist. */
    data class Read(
        val contacts: List<Contact>,
        val referenced: Map<ContactReference, Contact> = emptyMap(),
    ) : ContactsResult {
        override fun toString() = "Read"
    }

    data object PermissionMissing : ContactsResult

    data object Unreadable : ContactsResult
}

/** Finds a contact again. Android needs both: each can change, but rarely both at once. */
data class ContactReference(val id: Long, val lookupKey: String) {
    // The key can contain the name.
    override fun toString() = "ContactReference"
}

/** One person or place. Printing it reveals nothing. */
data class Contact(val reference: ContactReference, val name: String, val numbers: List<PhoneNumber>) {
    override fun toString() = "Contact"
}

data class PhoneNumber(
    val number: String,
    val kind: NumberKind,
    /** The user has marked it in Contacts as the one to use. */
    val isDefault: Boolean = false,
) {
    override fun toString() = "PhoneNumber"
}

sealed interface NumberKind {
    data object Mobile : NumberKind

    data object Home : NumberKind

    data object Work : NumberKind

    data object Other : NumberKind

    /** The user's own word for it. */
    data class Custom(val label: String) : NumberKind {
        override fun toString() = "Custom"
    }
}
