package app.kusz.offka.action

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService

/** No posted-notification callbacks or cache. Only an enabled reply command queries the connected listener. */
class PlaybackAccessService : NotificationListenerService() {
    override fun onListenerConnected() {
        connected = this
    }

    override fun onListenerDisconnected() {
        if (connected === this) connected = null
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    companion object {
        internal var connected: PlaybackAccessService? = null
            private set

        /** How Android knows this access of OFFKA. */
        fun component(context: Context) = ComponentName(context, PlaybackAccessService::class.java)
    }
}
