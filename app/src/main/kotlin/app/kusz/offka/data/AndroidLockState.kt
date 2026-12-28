package app.kusz.offka.data

import android.app.KeyguardManager
import android.content.Context
import app.kusz.offka.core.port.LockState

/** Android's lock screen, including one without a PIN or other credential. */
class AndroidLockState(context: Context) : LockState {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    override fun isLocked(): Boolean = keyguard?.isKeyguardLocked == true
}
