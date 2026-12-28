package app.kusz.offka.core.turn

import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.AppOpener
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.OpeningResult
import app.kusz.offka.core.port.SaveResult
import kotlin.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/** The phone's apps, and what opens them on the phone or in the car. Opening waits for an answer. */
internal class FakeApps(private val log: MutableList<String>) : Apps {
    var apps: List<App>? = emptyList()
    var locked = false

    /** Reading waits for it. */
    var reading = CompletableDeferred(Unit)
    val onPhone = Opener("phone") { locked }

    /** The user's own. They are not noted in the log. */
    val names = Names()

    class Names : AppNames {
        var stored: List<AppName>? = emptyList()

        /** How long reading them takes. */
        var delay = Duration.ZERO

        override suspend fun read(): List<AppName>? {
            delay(delay)
            return stored
        }

        override suspend fun update(change: (List<AppName>) -> List<AppName>): SaveResult {
            stored = change(stored.orEmpty())
            return SaveResult.SAVED
        }
    }
    val inCar = Opener("car") { false }

    override suspend fun read(): List<App>? {
        log += "apps"
        reading.await()
        return apps
    }

    inner class Opener(private val name: String, private val lock: () -> Boolean) : AppOpener {
        val opened = mutableListOf<App>()
        lateinit var answer: CompletableDeferred<OpeningResult>
        override val needsUnlock get() = lock()

        override suspend fun open(app: App): OpeningResult {
            opened += app
            log += "open on $name"
            return CompletableDeferred<OpeningResult>().also { answer = it }.await()
        }
    }
}
