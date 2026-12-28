package app.kusz.offka.core.names

import app.kusz.offka.core.interpret.normalize
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.core.resolve.nameWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the "Nazwy kontaktów i aplikacji" screen shows. Printing it never reveals a name. */
data class NamesState(
    /** Those of contacts. Null until they have been read, and if they cannot be. */
    val names: List<NamedContact>? = null,
    /** Those of apps, likewise. */
    val appNames: List<NamedApp>? = null,
    /** Set while the user chooses an app for a typed name. */
    val appChoice: AppChoice? = null,
    /** Set while OFFKA asks whether an app may take over the name of another. */
    val replacement: Replacement? = null,
    val message: NamesMessage? = null,
    /** Without this access the screen can neither name the contacts nor give one a name. */
    val contactsAllowed: Boolean = true,
    /** How many names have been added since the screen was opened. */
    val additions: Int = 0,
)

data class NamedContact(val remembered: RememberedName, val contact: ContactState)

sealed interface ContactState {
    data class Found(val name: String) : ContactState {
        override fun toString() = "Found"
    }

    /** It has been deleted. OFFKA will ask again whom the name means. */
    data object Gone : ContactState

    /** The contacts could not be read. */
    data object Unknown : ContactState
}

data class NamedApp(val named: AppName, val app: AppState)

sealed interface AppState {
    data class Found(val name: String) : AppState {
        override fun toString() = "Found"
    }

    /** It is not installed. The name works again once it is. */
    data object Gone : AppState

    /** The apps could not be read, or an update has left it unclear which one is meant. */
    data object Unknown : AppState
}

/** The [apps] of which one is to get [name]. Null while they are being read. */
data class AppChoice(val name: String, val apps: List<App>? = null) {
    override fun toString() = "AppChoice"
}

/** [new], for [app], would replace [taken]. [installed] is what was installed when [app] was chosen. */
data class Replacement(val new: AppName, val app: App, val taken: List<NamedApp>, val installed: List<App>) {
    override fun toString() = "Replacement"
}

enum class NamesMessage {
    ADDED,
    REMOVED,
    SAVE_FAILED,
    UNREADABLE,
    BAD_NAME,
    BAD_APP_NAME,
    BAD_CONTACT,
    NO_CONTACT_LIST,
    APPS_UNREADABLE,
}

/** The remembered names, for one opening of the screen. Used only on the single thread of [scope]'s dispatcher. */
class NamesSetup(
    private val scope: CoroutineScope,
    private val contactNames: ContactNames,
    private val contacts: Contacts,
    private val appNames: AppNames,
    private val apps: Apps,
) {
    private val mutableState = MutableStateFlow(NamesState())
    val state: StateFlow<NamesState> = mutableState.asStateFlow()

    private var loadingContacts: Job? = null
    private var loadingApps: Job? = null
    private var choosing: Job? = null

    /** As read since the screen was last shown. Null before that, and if they could not be read. */
    private var installed: List<App>? = null

    private var contactNamesFailed = false
    private var appNamesFailed = false

    /** The screen is visible, perhaps again. A name may have been learned, or a contact or an app changed, in the meantime. */
    fun shown() {
        installed = null
        loadContacts()
        loadApps()
    }

    /** Whether [name] can be given to a contact. If not, says why. */
    fun accepts(name: String): Boolean {
        val good = nameWords(name).isNotEmpty()
        mutableState.update { it.copy(message = if (good) null else NamesMessage.BAD_NAME) }
        return good
    }

    /** Gives [name] to the contact at [address], in place of an earlier one. */
    fun add(name: String, address: String) {
        if (!accepts(name)) return
        scope.launch {
            // Closing the screen right after the choice must not lose it.
            withContext(NonCancellable) {
                val contact = contacts.reference(address)
                if (contact == null) {
                    mutableState.update { it.copy(message = NamesMessage.BAD_CONTACT) }
                } else {
                    val new = typedName(name, contact)
                    ended(contactNames.update { it.remember(new) }, NamesMessage.ADDED)
                    loadContacts()
                }
            }
        }
    }

    /** The name may be typed as the list shows learned ones: "do Karoli". */
    private fun typedName(text: String, contact: ContactReference): RememberedName {
        val (preposition, name) = WITH_PREPOSITION.matchEntire(text.trim())?.destructured
            ?: return RememberedName(preposition = null, text.trim(), contact)
        return RememberedName(preposition.lowercase(), name, contact)
    }

    fun remove(name: RememberedName) {
        scope.launch {
            withContext(NonCancellable) { ended(contactNames.update { it - name }, NamesMessage.REMOVED) }
            loadContacts()
        }
    }

    fun remove(name: AppName) {
        scope.launch {
            withContext(NonCancellable) { ended(appNames.update { it - name }, NamesMessage.REMOVED) }
            loadApps()
        }
    }

    /** Offers the installed apps, of which one is to get the name [typed]. If it cannot have one, says why. */
    fun chooseApp(typed: String) {
        val name = spokenAppName(typed)
        if (name == null) {
            mutableState.update { it.copy(message = NamesMessage.BAD_APP_NAME) }
            return
        }
        choosing?.cancel()
        // Shown at once, so that waiting for the apps is visible and can be cancelled.
        mutableState.update { it.copy(message = null, appChoice = AppChoice(name), replacement = null) }
        choosing = scope.launch {
            val read = apps.read()?.sortedBy { normalize(it.name) }
            // The user may have cancelled meanwhile.
            ensureActive()
            if (read != null) installed = read
            mutableState.update {
                if (read == null) {
                    it.copy(message = NamesMessage.APPS_UNREADABLE, appChoice = null)
                } else {
                    it.copy(appChoice = AppChoice(name, read))
                }
            }
        }
    }

    /** Gives [app] the name it was chosen for. If another app has it, asks first. */
    fun appChosen(app: App) {
        val choice = state.value.appChoice ?: return
        val all = choice.apps ?: return
        dismiss()
        give(AppName(choice.name, app.id), app, all, agreed = emptySet())
    }

    /** The user agreed to what [NamesState.replacement] asks. */
    fun replace() {
        val asked = state.value.replacement ?: return
        dismiss()
        give(asked.new, asked.app, asked.installed, agreed = asked.taken.map { it.named }.toSet())
    }

    /** The user chose no app, or did not agree. Nothing changes. */
    fun dismiss() {
        choosing?.cancel()
        mutableState.update { it.copy(appChoice = null, replacement = null) }
    }

    /**
     * Saves [new] unless it would replace names of other apps that the user has not [agreed] to replace. It is looked
     * for them while saving, because a name can be learned by voice at any time.
     */
    private fun give(new: AppName, app: App, all: List<App>, agreed: Set<AppName>) {
        scope.launch {
            withContext(NonCancellable) {
                var taken = emptyList<AppName>()
                val result = appNames.update { names ->
                    taken = names.sameAs(new.name).filter { all.meantBy(it) != app }
                    if (agreed.containsAll(taken)) names.replace(new) else names
                }
                if (result == SaveResult.SAVED && !agreed.containsAll(taken)) {
                    choosing?.cancel()
                    val named = taken.map { NamedApp(it, all.stateOf(it)) }
                    mutableState.update {
                        it.copy(message = null, appChoice = null, replacement = Replacement(new, app, named, all))
                    }
                } else {
                    ended(result, NamesMessage.ADDED)
                }
            }
            loadApps()
        }
    }

    /** Android has no list to choose a contact from. */
    fun contactListMissing() = mutableState.update { it.copy(message = NamesMessage.NO_CONTACT_LIST) }

    private fun ended(result: SaveResult, success: NamesMessage) {
        mutableState.update {
            if (result == SaveResult.SAVED) {
                it.copy(message = success, additions = it.additions + if (success == NamesMessage.ADDED) 1 else 0)
            } else {
                it.copy(message = NamesMessage.SAVE_FAILED)
            }
        }
    }

    private fun loadContacts() {
        loadingContacts?.cancel()
        loadingContacts = scope.launch {
            val names = contactNames.read()
            val read = contacts.read(names.orEmpty().map { it.contact })
            // Results from before a later change are outdated.
            ensureActive()
            contactNamesFailed = names == null
            mutableState.update { state ->
                state.copy(
                    names = names?.map { NamedContact(it, read.stateOf(it)) }
                        ?.sortedBy { nameWords(it.remembered.name).joinToString(" ") },
                    message = messageAfterReading(state),
                    contactsAllowed = read != ContactsResult.PermissionMissing,
                )
            }
        }
    }

    /** Apart from the contacts, which need not wait for the list of apps. */
    private fun loadApps() {
        loadingApps?.cancel()
        loadingApps = scope.launch {
            val names = appNames.read()
            // Reading all apps takes a while, so it is done once, and only if there is a name.
            val all = if (names.isNullOrEmpty()) emptyList() else installed ?: apps.read()
            ensureActive()
            if (!names.isNullOrEmpty()) installed = all
            appNamesFailed = names == null
            mutableState.update { state ->
                state.copy(
                    appNames = names?.map { NamedApp(it, all.stateOf(it)) }
                        ?.sortedBy { nameWords(it.named.name).joinToString(" ") },
                    message = messageAfterReading(state),
                )
            }
        }
    }

    private fun messageAfterReading(state: NamesState) = when {
        contactNamesFailed || appNamesFailed -> NamesMessage.UNREADABLE
        state.message == NamesMessage.UNREADABLE -> null
        else -> state.message
    }

    private fun ContactsResult.stateOf(name: RememberedName): ContactState = when (this) {
        is ContactsResult.Read -> referenced[name.contact]?.let { ContactState.Found(it.name) } ?: ContactState.Gone
        ContactsResult.PermissionMissing, ContactsResult.Unreadable -> ContactState.Unknown
    }

    /** Null apps could not be read. */
    private fun List<App>?.stateOf(name: AppName): AppState {
        if (this == null) return AppState.Unknown
        val app = meantBy(name)
        return when {
            app != null -> AppState.Found(app.name)
            any { it.packageName == name.packageName } -> AppState.Unknown
            else -> AppState.Gone
        }
    }

    private companion object {
        val WITH_PREPOSITION = Regex("""(do|z|ze)\s+(.*[\p{L}\p{N}].*)""", RegexOption.IGNORE_CASE)
    }
}
