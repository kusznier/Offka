package app.kusz.offka.core.port

/** Whether Android currently shows the phone's lock screen, including one without a PIN. */
fun interface LockState {
    fun isLocked(): Boolean
}
