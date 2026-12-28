package app.kusz.offka.core.names

import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class NamesSetupTest {
    private val karola = Contact(ContactReference(1, "k"), "Karola Nowak", emptyList())
    private val karo = RememberedName("do", "Karo", karola.reference)
    private val lost = RememberedName(null, "Ala", ContactReference(9, "x"))
    private val store = Store()
    private val ofApps = StoreOfApps()
    private val shelf = App("org.shelf/.Main", "Audiobookshelf")
    private val spotify = App("com.spotify/.Main", "Spotify")
    private val phone = Phone()
    private lateinit var setup: NamesSetup
    private val state get() = setup.state.value
    private val lines get() = state.names?.map { it.remembered.title to it.contactText }

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        setup = NamesSetup(backgroundScope, store, store, ofApps, phone)
        body()
    }

    private fun TestScope.show() {
        setup.shown()
        runCurrent()
    }

    @Test
    fun `names are listed in order with their contacts`() = test {
        assertNull(state.names)
        show()
        assertEquals("Nie ma jeszcze żadnych nazw.", state.emptyText)
        store.names = listOf(karo, lost)
        show()
        assertEquals(listOf("Ala" to "Tego kontaktu już nie ma.", "do Karo" to "Karola Nowak"), lines)
        assertNull(state.emptyText)
        assertFalse("Karo" in state.toString())
    }

    @Test
    fun `a name is removed`() = test {
        store.names = listOf(karo, lost)
        show()
        setup.remove(karo)
        runCurrent()
        assertEquals(listOf(lost), store.names)
        assertEquals(listOf("Ala"), lines?.map { it.first })
        assertEquals("Nazwa usunięta.", state.statusText)
    }

    @Test
    fun `a typed name replaces the same one learned before`() = test {
        store.names = listOf(karo)
        show()
        setup.add(" Karo ", "address")
        runCurrent()
        assertEquals(listOf(RememberedName(null, "Karo", karola.reference)), store.names)
        assertEquals(listOf("Karo" to "Karola Nowak"), lines)
        assertEquals("Nazwa zapisana.", state.statusText)
    }

    @Test
    fun `a name typed with a preposition works like a learned one`() = test {
        show()
        setup.add("Do Karoli", "address")
        runCurrent()
        assertEquals(listOf(RememberedName("do", "Karoli", karola.reference)), store.names)
        assertNotNull(store.names.recall("do", "Karoli"))
        store.names = emptyList()
        setup.add("Do", "address")
        runCurrent()
        assertEquals(listOf(RememberedName(null, "Do", karola.reference)), store.names)
    }

    @Test
    fun `a failed save is shown and stays after the names are read again`() = test {
        store.names = listOf(karo)
        store.failsUpdates = true
        show()
        setup.remove(karo)
        runCurrent()
        assertEquals("Nie udało się zapisać zmiany.", state.statusText)
        assertEquals(listOf("do Karo" to "Karola Nowak"), lines)
    }

    @Test
    fun `nothing is added without a usable name or contact`() = test {
        show()
        setup.add("...", "address")
        runCurrent()
        assertEquals("Nazwa musi zawierać litery lub cyfry.", state.statusText)
        setup.add("Karo", "elsewhere")
        runCurrent()
        assertEquals("Nie udało się odczytać wybranego kontaktu.", state.statusText)
        assertEquals(emptyList(), store.names)
    }

    @Test
    fun `failures are shown`() = test {
        store.names = listOf(karo)
        store.contacts = ContactsResult.PermissionMissing
        show()
        assertFalse(state.contactsAllowed)
        assertEquals(listOf("do Karo" to "Nie udało się odczytać kontaktu."), lines)
        store.fails = true
        setup.remove(karo)
        runCurrent()
        assertNull(state.names)
        assertEquals("Nie udało się odczytać nazw.", state.statusText)
        store.fails = false
        show()
        assertNull(state.statusText)
        assertEquals(1, lines?.size)
    }

    private val appLines get() = state.appNames?.map { it.named.name to it.appText }

    private fun TestScope.give(name: String, app: App) {
        setup.chooseApp(name)
        runCurrent()
        assertEquals(phone.apps?.toSet(), state.appChoice?.apps?.toSet())
        setup.appChosen(app)
        runCurrent()
        assertNull(state.appChoice)
    }

    @Test
    fun `names are given to apps, several to one, and removed`() = test {
        show()
        give(" audiobooki ", shelf)
        assertEquals("Nazwa zapisana.", state.statusText)
        assertNull(state.emptyText)
        // What is said before a name is no part of it.
        give("aplikacja książki", shelf)
        give("Mi Home", spotify)
        assertEquals(
            listOf("audiobooki" to "Audiobookshelf", "książki" to "Audiobookshelf", "Mi Home" to "Spotify"),
            appLines,
        )
        assertEquals(3, state.additions)
        setup.remove(AppName("audiobooki", shelf.id))
        runCurrent()
        assertEquals("Nazwa usunięta.", state.statusText)
        assertEquals(listOf("książki", "Mi Home"), ofApps.names?.map { it.name })
        assertFalse("Home" in state.toString(), state.toString())
    }

    @Test
    fun `a name of another app is replaced only after a yes`() = test {
        val old = AppName("Audiobooki", spotify.id)
        ofApps.names = listOf(old)
        show()
        give("audio booki", shelf)
        assertEquals(
            "Nazwę „Audiobooki” ma już aplikacja Spotify. Czy nazwa „audio booki” ma teraz oznaczać aplikację Audiobookshelf?",
            state.replacement?.text,
        )
        assertFalse("ooki" in state.toString(), state.toString())
        setup.dismiss()
        runCurrent()
        assertNull(state.replacement)
        assertEquals(listOf(old), ofApps.names)
        assertEquals(0, state.additions)
        give("audio booki", shelf)
        assertEquals(listOf(old), ofApps.names, "not before the yes")
        setup.replace()
        runCurrent()
        assertEquals(listOf(AppName("audio booki", shelf.id)), ofApps.names)
        // The same app needs no question.
        give("audiobooki", shelf)
        assertNull(state.replacement)
        assertEquals(listOf(AppName("audiobooki", shelf.id)), ofApps.names)
    }

    @Test
    fun `the name of a removed app is marked, and is also replaced only after a yes`() = test {
        ofApps.names = listOf(AppName("audiobooki", "org.gone/.Main"))
        show()
        assertEquals(listOf("audiobooki" to "Tej aplikacji nie ma w telefonie."), appLines)
        give("audiobooki", shelf)
        assertEquals(
            "Nazwę „audiobooki” ma już aplikacja, której nie ma w telefonie. " +
                "Czy nazwa „audiobooki” ma teraz oznaczać aplikację Audiobookshelf?",
            state.replacement?.text,
        )
        setup.dismiss()
        phone.apps = listOf(App("org.gone/.Main", "Dawna"))
        show()
        assertEquals(listOf("audiobooki" to "Dawna"), appLines)
        // An update can start it in another way.
        phone.apps = listOf(App("org.gone/.New", "Dawna"), shelf)
        show()
        assertEquals(listOf("audiobooki" to "Dawna"), appLines)
        // Then it is unclear which one was meant.
        phone.apps = listOf(App("org.gone/.New", "Dawna"), App("org.gone/.Other", "Inna"))
        show()
        assertEquals(listOf("audiobooki" to "Nie udało się rozpoznać aplikacji."), appLines)
        phone.apps = phone.apps.orEmpty() + shelf
        give("audiobooki", shelf)
        assertEquals(
            "Nazwa „audiobooki” jest już zapisana, ale nie udało się rozpoznać jej aplikacji. " +
                "Czy nazwa „audiobooki” ma teraz oznaczać aplikację Audiobookshelf?",
            state.replacement?.text,
        )
    }

    @Test
    fun `apps of one name are told apart in the list, which is in order`() {
        val clocks = listOf(App("a.clock/.Main", "Zegar"), App("b.clock/.Main", "zegar"))
        assertEquals(
            listOf("Spotify", "Zegar (a.clock)", "zegar (b.clock)"),
            AppChoice("x", listOf(spotify) + clocks).labels().map { it.second },
        )
        val choice = AppChoice("x", listOf(spotify, App("c/.Main", "Żabka")) + clocks)
        assertEquals(listOf("Żabka"), choice.labels(" zab").map { it.second })
        assertEquals("Wybierz aplikację dla nazwy „x”", choice.title)
    }

    @Test
    fun `failures with apps are shown, and nothing is added`() = test {
        show()
        listOf("...", "aplikacja").forEach {
            setup.chooseApp(it)
            runCurrent()
            assertEquals("Wpisz samą nazwę, z literami lub cyframi. Słowa takie jak „aplikacja” i „proszę” OFFKA pomija.", state.statusText)
            assertNull(state.appChoice)
        }
        give("audiobooki", shelf)
        phone.apps = null
        setup.chooseApp("inna")
        runCurrent()
        assertEquals("Nie udało się odczytać listy aplikacji.", state.statusText)
        assertNull(state.appChoice)
        show()
        assertEquals(listOf("audiobooki" to "Nie udało się rozpoznać aplikacji."), appLines)
        phone.apps = listOf(shelf, spotify)
        ofApps.failsUpdates = true
        give("inna", spotify)
        assertEquals("Nie udało się zapisać zmiany.", state.statusText)
        ofApps.names = null
        give("inna", spotify)
        assertEquals("Nie udało się odczytać nazw.", state.statusText)
        assertNull(ofApps.names)
        show()
        assertEquals("Nie udało się odczytać nazw.", state.statusText)
    }

    private inner class Phone : Apps {
        var apps: List<App>? = listOf(spotify, shelf)

        var reads = 0

        /** Reading waits for it. */
        var answer = CompletableDeferred(Unit)

        override suspend fun read(): List<App>? {
            reads++
            answer.await()
            return apps
        }
    }

    @Test
    fun `apps are read once for each choice, and a late answer opens no list again`() = test {
        show()
        phone.answer = CompletableDeferred()
        setup.chooseApp("audiobooki")
        runCurrent()
        assertEquals(AppChoice("audiobooki", null), state.appChoice, "waiting is shown")
        setup.dismiss()
        phone.answer.complete(Unit)
        runCurrent()
        assertNull(state.appChoice)
        assertEquals(1, phone.reads)
        // Tapped twice before the list was there.
        phone.answer = CompletableDeferred()
        repeat(2) {
            setup.chooseApp("audiobooki")
            runCurrent()
        }
        phone.answer.complete(Unit)
        runCurrent()
        assertEquals(3, phone.reads)
        setup.appChosen(shelf)
        runCurrent()
        assertNull(state.appChoice)
        assertEquals(1, ofApps.names?.size)
        assertEquals(3, phone.reads, "saving reads them no more")
    }

    @Test
    fun `the question about another app's name closes a list that is still awaited`() = test {
        ofApps.names = listOf(AppName("audiobooki", spotify.id))
        show()
        setup.chooseApp("audiobooki")
        runCurrent()
        ofApps.saving = CompletableDeferred()
        setup.appChosen(shelf)
        runCurrent()
        phone.answer = CompletableDeferred()
        setup.chooseApp("inna")
        runCurrent()
        ofApps.saving.complete(Unit)
        runCurrent()
        assertNotNull(state.replacement)
        phone.answer.complete(Unit)
        runCurrent()
        assertNull(state.appChoice)
        assertNotNull(state.replacement)
    }

    @Test
    fun `a name learned meanwhile is replaced only after a question about it`() = test {
        val first = AppName("audiobooki", spotify.id)
        val learned = AppName("audio booki", "org.gone/.Main")
        show()
        setup.chooseApp("audiobooki")
        runCurrent()
        // Learned while the list was open.
        ofApps.names = listOf(first)
        setup.appChosen(shelf)
        runCurrent()
        assertEquals(listOf(first), state.replacement?.taken?.map { it.named })
        // And another one during the question.
        ofApps.names = listOf(learned)
        setup.replace()
        runCurrent()
        assertEquals(listOf(learned), state.replacement?.taken?.map { it.named })
        assertEquals(listOf(learned), ofApps.names)
        assertEquals(0, state.additions)
        setup.replace()
        runCurrent()
        assertNull(state.replacement)
        assertEquals(listOf(AppName("audiobooki", shelf.id)), ofApps.names)
    }

    @Test
    fun `names of contacts do not wait for the apps, and changing one does not read the apps`() = test {
        store.names = listOf(karo)
        ofApps.names = listOf(AppName("audiobooki", shelf.id))
        phone.answer = CompletableDeferred()
        show()
        assertEquals(listOf("do Karo" to "Karola Nowak"), lines)
        assertNull(state.appNames)
        phone.answer.complete(Unit)
        runCurrent()
        assertEquals(listOf("audiobooki" to "Audiobookshelf"), appLines)
        setup.remove(karo)
        runCurrent()
        setup.add("Karo", "address")
        runCurrent()
        assertEquals(1, phone.reads)
        assertEquals(1, lines?.size)
    }

    @Test
    fun `both lists are in the order of their names`() = test {
        store.names = listOf("Żaneta", "ala", "Celina").map { RememberedName(null, it, karola.reference) }
        ofApps.names = listOf("Żółw", "burza", "Ćma").map { AppName(it, shelf.id) }
        phone.apps = listOf(spotify, App("c/.Main", "budzik"), shelf)
        show()
        assertEquals(listOf("ala", "Celina", "Żaneta"), lines?.map { it.first })
        assertEquals(listOf("burza", "Ćma", "Żółw"), appLines?.map { it.first })
        setup.chooseApp("x")
        runCurrent()
        assertEquals(listOf("Audiobookshelf", "budzik", "Spotify"), state.appChoice?.apps?.map { it.name })
    }

    private class StoreOfApps : AppNames {
        var names: List<AppName>? = emptyList()
        var failsUpdates = false

        /** Saving waits for it. */
        var saving = CompletableDeferred(Unit)

        override suspend fun read() = names

        override suspend fun update(change: (List<AppName>) -> List<AppName>): SaveResult {
            saving.await()
            if (failsUpdates || names == null) return SaveResult.FAILED
            names = change(names.orEmpty())
            return SaveResult.SAVED
        }
    }

    private inner class Store : ContactNames, Contacts {
        var names = emptyList<RememberedName>()
        var fails = false
        var failsUpdates = false
        var contacts: ContactsResult? = null

        override suspend fun read() = names.takeUnless { fails }

        override suspend fun update(change: (List<RememberedName>) -> List<RememberedName>): SaveResult {
            if (fails || failsUpdates) return SaveResult.FAILED
            names = change(names)
            return SaveResult.SAVED
        }

        override suspend fun read(references: Collection<ContactReference>) = contacts ?: ContactsResult.Read(
            listOf(karola),
            references.filter { it == karola.reference }.associateWith { karola },
        )

        override suspend fun reference(address: String) = karola.reference.takeIf { address == "address" }
    }
}
