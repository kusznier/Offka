package app.kusz.offka.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.preferencesDataStoreFile
import java.io.File

/** Everything OFFKA stores but its log. Open it once per process. */
fun openSettings(context: Context): DataStore<Preferences> =
    openSettings { context.preferencesDataStoreFile("settings") }

internal fun openSettings(file: () -> File): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    // A damaged file would refuse new values too. Replacing it leaves a trace, so that a lost home is not taken for
    // one that was never saved, no other calendar is used in place of a chosen one, and lost options are reported.
    corruptionHandler = ReplaceFileCorruptionHandler {
        preferencesOf(HOME_LOST to true, CALENDAR_LOST to true, OPTIONS_LOST to true)
    },
    produceFile = file,
)

/** The storage was damaged, and no home has been saved since. */
internal val HOME_LOST = booleanPreferencesKey("home_lost")

/** The storage was damaged, and no calendar has been chosen since. */
internal val CALENDAR_LOST = booleanPreferencesKey("calendar_lost")

/** The storage was damaged, and no option has been saved since. */
internal val OPTIONS_LOST = booleanPreferencesKey("options_lost")
