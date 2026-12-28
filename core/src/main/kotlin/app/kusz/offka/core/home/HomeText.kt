package app.kusz.offka.core.home

import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.LocationResult
import kotlin.math.ceil

/** The Polish texts of the "Dom" screen that never change. */
object HomeText {
    /** Also the label of the button that opens the screen. */
    const val TITLE = "Dom"
    const val SAVE_CURRENT_LOCATION = "Zapisz bieżącą lokalizację"
    const val COORDINATES_LABEL = "Współrzędne, np. 50.0614, 19.9366"
    const val SAVE_COORDINATES = "Zapisz współrzędne"
    /** Names the choice in Vela's share menu as Vela's Polish version does. */
    const val SHARE_HINT =
        "Możesz też wziąć miejsce z Veli: wybierz tam Udostępnij, „Pinezka mapy (geo:)” i OFFKA."
    const val ACCEPT_OFFER = "Zapisz jako dom"
    const val DECLINE_OFFER = "Nie zapisuj"
    const val OPEN_APP_SETTINGS = "Otwórz ustawienia aplikacji"
}

/** Whether home is saved, and where. */
val HomeState.homeText: String?
    get() = when (val home = home) {
        null -> null
        is HomeResult.Saved -> "Zapisany dom: ${home.home.displayText}"
        HomeResult.NotSaved -> "Dom nie jest jeszcze zapisany."
        HomeResult.Unreadable -> "Nie udało się odczytać zapisanego domu."
    }

/** The question about a shared place. */
val HomeState.offerText: String?
    get() = offer?.let { "Zapisać to miejsce jako dom? ${it.displayText}" }

/** What is going on, or how it ended. */
val HomeState.statusText: String?
    get() = when (work) {
        HomeWork.LOCATING -> "Ustalam lokalizację…"
        HomeWork.SAVING -> "Zapisuję…"
        null -> message?.text
    }

/** Whether the app's settings are where the user can fix the problem. */
val HomeState.needsAppSettings: Boolean
    get() = (message as? HomeMessage.NotLocated)?.reason.let {
        it == LocationResult.PermissionMissing || it == LocationResult.ApproximateOnly
    }

private val HomeMessage.text: String
    get() = when (this) {
        HomeMessage.Saved -> "Dom zapisany."
        is HomeMessage.LocationSaved -> when (val meters = accuracyMeters) {
            null -> "Dom zapisany. Dokładność nie jest znana."
            else -> "Dom zapisany z dokładnością do około ${ceil(meters).toInt()} m."
        }
        HomeMessage.SaveFailed -> "Nie udało się zapisać domu."
        HomeMessage.BadCoordinates ->
            "To nie są poprawne współrzędne. Wpisz szerokość i długość geograficzną, np. 50.0614, 19.9366."
        HomeMessage.BadShare ->
            "W udostępnionym tekście nie ma współrzędnych. W Veli wybierz Udostępnij, " +
                "a potem „Pinezka mapy (geo:)”."
        is HomeMessage.NotLocated -> reason.failureText
        HomeMessage.LocatingStopped -> "Przerwano ustalanie lokalizacji."
    }

private val LocationResult.failureText: String
    get() = when (this) {
        LocationResult.PermissionMissing ->
            "OFFKA nie ma dostępu do lokalizacji. Zezwól na dokładną lokalizację w ustawieniach aplikacji."
        LocationResult.ApproximateOnly ->
            "OFFKA ma dostęp tylko do przybliżonej lokalizacji. Zezwól na dokładną w ustawieniach aplikacji."
        LocationResult.TurnedOff -> "Lokalizacja w telefonie jest wyłączona. Włącz ją i spróbuj ponownie."
        is LocationResult.Found, LocationResult.NoFix ->
            "Nie udało się ustalić lokalizacji. Spróbuj ponownie, najlepiej na zewnątrz."
    }

private val Coordinates.displayText get() = "$latitudeText, $longitudeText"
