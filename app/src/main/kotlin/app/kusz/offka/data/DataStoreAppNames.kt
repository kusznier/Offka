package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.data.StoredNames.Companion.SEPARATOR

/** The user's names for apps in the settings of OFFKA. Of the apps only the IDs are kept. */
class DataStoreAppNames(settings: DataStore<Preferences>) : AppNames {
    private val stored = StoredNames(settings, "AppNames", "app_names", ::encode, ::decode)

    override suspend fun read(): List<AppName>? = stored.read()

    override suspend fun update(change: (List<AppName>) -> List<AppName>): SaveResult = stored.update(change)
}

private fun encode(name: AppName) = name.appId + SEPARATOR + name.name

private fun decode(text: String): AppName? {
    val parts = text.split(SEPARATOR, limit = 2)
    return if (parts.size < 2) null else AppName(name = parts[1], appId = parts[0])
}
