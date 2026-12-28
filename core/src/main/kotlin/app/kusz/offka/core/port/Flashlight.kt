package app.kusz.offka.core.port

/** Sets the phone's torch and reports the state read back from the phone. Null if it cannot be set or read. */
interface Flashlight {
    suspend fun set(on: Boolean): Boolean?
}
