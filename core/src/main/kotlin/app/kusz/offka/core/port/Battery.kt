package app.kusz.offka.core.port

/** How much battery is left and whether the phone is charging. Printing it reveals no numbers. */
data class BatteryReading(val percent: Int, val charging: Boolean) {
    override fun toString() = "BatteryReading"
}

/** Reads the battery state from the phone. Never throws. */
interface Battery {
    suspend fun read(): BatteryReading?
}
