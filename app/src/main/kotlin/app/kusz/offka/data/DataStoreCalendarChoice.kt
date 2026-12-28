package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.kusz.offka.Log
import app.kusz.offka.core.port.CalendarChoice
import app.kusz.offka.core.port.CalendarReference
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.SaveResult
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The ID and the mark of the chosen calendar in the app's settings. */
class DataStoreCalendarChoice(private val settings: DataStore<Preferences>) : CalendarChoice {
    override suspend fun read(): ChoiceResult {
        val stored = attempt("read") { settings.data.first() } ?: return ChoiceResult.Unreadable
        val id = stored[CALENDAR]
        val mark = stored[CALENDAR_MARK]
        return when {
            id != null && mark != null -> ChoiceResult.Chosen(CalendarReference(id, mark))
            id != null || stored[CALENDAR_LOST] == true -> ChoiceResult.Unreadable
            else -> ChoiceResult.NotChosen
        }
    }

    override suspend fun save(calendar: CalendarReference): SaveResult {
        val saved = attempt("saved") {
            settings.edit {
                it[CALENDAR] = calendar.id
                it[CALENDAR_MARK] = calendar.mark
                it.remove(CALENDAR_LOST)
            }
        }
        return if (saved == null) SaveResult.FAILED else SaveResult.SAVED
    }

    /** Null if the storage fails or takes too long. */
    private suspend fun <T : Any> attempt(what: String, access: suspend () -> T): T? = try {
        withTimeoutOrNull(TIMEOUT) { access() }.also {
            if (it == null) Log.w(TAG, "The choice could not be $what in time")
        }
    } catch (e: IOException) {
        Log.w(TAG, "The choice could not be $what: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "CalendarChoice"
        val CALENDAR = longPreferencesKey("calendar")
        val CALENDAR_MARK = stringPreferencesKey("calendar_mark")
        val TIMEOUT = 5.seconds
    }
}
