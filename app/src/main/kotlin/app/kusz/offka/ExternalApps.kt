package app.kusz.offka

/** Identifiers of the other apps OFFKA works with, and the versions they were taken from. */
object ExternalApps {
    /** Documented click-to-chat link. No version tested on a phone yet. */
    object WhatsApp {
        const val PACKAGE = "com.whatsapp"
        const val LINK = "https://wa.me"
    }

    /** Opens Android's choice of the speech engine, for which there is no public name. Seen on Android 17. */
    const val SPEECH_SETTINGS_ACTION = "com.android.settings.TTS_SETTINGS"

    /** Marmalade STT, speech recognition. From the source of 1.3.1; not yet tried on the phone. */
    object Marmalade {
        /** Also named in the manifest's `<queries>`. */
        const val PACKAGE = "app.marmalade.stt"
        const val RECOGNITION_SERVICE = "app.marmalade.stt.recognizer.MarmaladeRecognitionService"
    }

    /** Vela, navigation. Tried on the phone with 0.5.3874. */
    object Vela {
        /** Also named in the manifest's `<queries>`. */
        const val PACKAGE = "app.vela"

        /** `q=<latitude>,<longitude>` opens the route, both with a decimal point. `q=<text>` searches first. */
        const val NAVIGATION_URI_PREFIX = "google.navigation:q="
    }

    /** ArchiveTune, music. Tried on the phone with 16.1.0. */
    object ArchiveTune {
        /** Also named in the manifest's `<queries>`. */
        const val PACKAGE = "moe.rukamori.archivetune"

        /** Gives its media session to a `MediaBrowser`, also when the app is closed. */
        const val PLAYBACK_SERVICE = "moe.rukamori.archivetune.playback.MusicService"
    }

    /** AARE, the car's screen. Tried with 1.6.0 and its desktop head unit, not in a car. */
    object Aare {
        /** Also named in the manifest's `<queries>`. */
        const val PACKAGE = "net.prototux.aare"

        /** Takes commands from the chosen assistant. This and all below is from the source of 1.6.0. */
        const val CAR_PROVIDER_URI = "content://net.prototux.aare.car"

        /** The provider's method that lists the tools. It carries out nothing and, like all of them, refuses others. */
        const val TOOLS_METHOD = "tools"

        /**
         * The provider's method that uses a tool. Its argument is the name of the tool, and its extras hold
         * [ARGUMENTS] as JSON.
         */
        const val RUN_METHOD = "run"
        const val ARGUMENTS = "args"

        /** Holds JSON with [OK], which is true together with [OK_RESULT], and false together with [ERROR]. */
        const val RESULT = "result"
        const val OK = "ok"
        const val OK_RESULT = "result"
        const val ERROR = "error"

        /**
         * Opens [DESTINATION] in the car's navigation app: words, or bare `<latitude>,<longitude>`. With anything
         * added to the coordinates, AARE would no longer take them for a point. [OK] says only whether the navigation
         * app was called.
         */
        const val NAVIGATE_TOOL = "car_navigate"
        const val DESTINATION = "destination"

        /**
         * Shows the app named [WHAT] on the car's screen. Without one of just that name AARE takes one whose name
         * contains it or is contained in it. The result is the name of the opened app and [OPENED_SUFFIX].
         */
        const val OPEN_TOOL = "car_open"
        const val WHAT = "what"
        const val OPENED_SUFFIX = " is on the car screen"

        /** How the error begins if AARE offers no such app. The names of all the others follow. */
        const val NO_APP_PREFIX = "no app called "

        /** As [WHAT], in any case, these open AARE's own screens. */
        val OWN_SCREENS = setOf("home", "dashboard", "map", "apps", "app list", "launcher")
    }
}
