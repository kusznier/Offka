package app.kusz.offka.surface

import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CompletableDeferred

/** Apps and the user's names for them in memory. */
class FakeAppNames(private val apps: List<App> = emptyList()) : AppNames {
    var names = emptyList<AppName>()

    /** Reading the apps waits for it. */
    var reading = CompletableDeferred(Unit)

    val installed = object : Apps {
        override suspend fun read(): List<App> {
            reading.await()
            return apps
        }
    }

    override suspend fun read(): List<AppName> = names

    override suspend fun update(change: (List<AppName>) -> List<AppName>): SaveResult {
        names = change(names)
        return SaveResult.SAVED
    }
}
