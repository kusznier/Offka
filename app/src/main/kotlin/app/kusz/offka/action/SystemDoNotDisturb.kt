package app.kusz.offka.action

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.app.NotificationManager.INTERRUPTION_FILTER_ALL
import android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.service.notification.Condition
import app.kusz.offka.Log
import app.kusz.offka.core.port.DoNotDisturb
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.DoNotDisturbOwnership
import app.kusz.offka.core.port.DoNotDisturbReading
import app.kusz.offka.surface.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Turns Do Not Disturb on with [NotificationManager.INTERRUPTION_FILTER_PRIORITY] and off only what OFFKA turned on. */
class SystemDoNotDisturb(
    private val context: Context,
    private val ownership: DoNotDisturbOwnership,
) : DoNotDisturb {
    private val lock = Mutex()
    private var activation: Activation? = null

    /** OFFKA has turned the mode on since its process started, so [activation] tells whether it is still its own. */
    private var activatedHere = false

    override suspend fun read(): DoNotDisturbReading = lock.withLock {
        when (filter()) {
            Filter.OFF -> DoNotDisturbReading.State(false)
            Filter.PRIORITY, Filter.OTHER -> DoNotDisturbReading.State(true)
            Filter.DENIED -> DoNotDisturbReading.NoAccess
            else -> DoNotDisturbReading.Unavailable
        }
    }

    override suspend fun set(on: Boolean): DoNotDisturbOutcome {
        val outcome = try {
            lock.withLock { if (on) enable() else disable() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            DoNotDisturbOutcome.NO_ACCESS
        } catch (_: Exception) {
            DoNotDisturbOutcome.FAILED
        }
        when (outcome) {
            DoNotDisturbOutcome.ENABLED -> Log.i(TAG, "Do Not Disturb on: enabled")
            DoNotDisturbOutcome.DISABLED -> Log.i(TAG, "Do Not Disturb off: disabled")
            DoNotDisturbOutcome.ALREADY_OFF -> Log.i(TAG, "Do Not Disturb off: already off")
            DoNotDisturbOutcome.USER_CONTROLLED -> Log.i(TAG, "Do Not Disturb off: user controlled")
            DoNotDisturbOutcome.NO_ACCESS -> Log.i(TAG, "Do Not Disturb no access")
            DoNotDisturbOutcome.FAILED ->
                if (on) Log.i(TAG, "Do Not Disturb on: failed") else Log.i(TAG, "Do Not Disturb off: failed")
        }
        return outcome
    }

    private suspend fun enable(): DoNotDisturbOutcome {
        when (filter()) {
            Filter.DENIED -> return DoNotDisturbOutcome.NO_ACCESS
            Filter.UNKNOWN -> return DoNotDisturbOutcome.FAILED
            Filter.PRIORITY, Filter.OTHER -> return DoNotDisturbOutcome.ENABLED
            Filter.OFF -> Unit
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return DoNotDisturbOutcome.FAILED
        val current = Activation(manager)
        context.registerReceiver(
            current, IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED), Context.RECEIVER_NOT_EXPORTED,
        )
        activation = current
        activatedHere = true
        var saved = false
        try {
            current.start()
            when (filter()) {
                Filter.DENIED -> return DoNotDisturbOutcome.NO_ACCESS
                Filter.PRIORITY -> Unit
                else -> return DoNotDisturbOutcome.FAILED
            }
            if (!current.valid) return DoNotDisturbOutcome.FAILED
            if (!ownership.set(true)) {
                Log.w(TAG, "Do Not Disturb ownership was not stored")
                if (filter() == Filter.PRIORITY && current.valid) current.stop()
                return DoNotDisturbOutcome.FAILED
            }
            saved = filter() == Filter.PRIORITY && current.valid
            if (!saved) ownership.set(false)
            return if (saved) DoNotDisturbOutcome.ENABLED else DoNotDisturbOutcome.FAILED
        } finally {
            if (!saved) forget()
        }
    }

    private suspend fun disable(): DoNotDisturbOutcome {
        when (filter()) {
            Filter.DENIED -> return DoNotDisturbOutcome.NO_ACCESS
            Filter.UNKNOWN -> return DoNotDisturbOutcome.FAILED
            Filter.OFF -> {
                if (!ownership.set(false)) Log.w(TAG, "Do Not Disturb ownership was not cleared")
                return DoNotDisturbOutcome.ALREADY_OFF
            }
            Filter.OTHER -> return userControlled()
            Filter.PRIORITY -> Unit
        }
        val current = activation
        if (current == null && !activatedHere) return disableFromEarlierProcess()
        if (current == null || !current.valid) return userControlled()
        if (!ownership.read()) {
            forget()
            return DoNotDisturbOutcome.USER_CONTROLLED
        }
        if (!ownership.set(false)) {
            Log.w(TAG, "Do Not Disturb ownership was not cleared")
            return DoNotDisturbOutcome.FAILED
        }
        // Storage suspended. Recheck the phone and consume the claim before attempting the change.
        val before = filter()
        forget()
        when (before) {
            Filter.DENIED -> return DoNotDisturbOutcome.NO_ACCESS
            Filter.UNKNOWN -> return DoNotDisturbOutcome.FAILED
            Filter.OFF -> return DoNotDisturbOutcome.ALREADY_OFF
            Filter.OTHER -> return DoNotDisturbOutcome.USER_CONTROLLED
            Filter.PRIORITY -> if (!current.valid) return DoNotDisturbOutcome.USER_CONTROLLED
        }
        current.stop()
        return when (filter()) {
            Filter.OFF -> DoNotDisturbOutcome.DISABLED
            Filter.DENIED -> DoNotDisturbOutcome.NO_ACCESS
            Filter.UNKNOWN -> DoNotDisturbOutcome.FAILED
            Filter.PRIORITY, Filter.OTHER -> DoNotDisturbOutcome.USER_CONTROLLED
        }
    }

    /**
     * Ends the mode that OFFKA turned on before its process ended, as in a restart of the phone. Nobody watched the
     * mode since, so the user may have turned it on again. That one stays on, because [Activation.stop] ends only
     * OFFKA's own rule.
     */
    private suspend fun disableFromEarlierProcess(): DoNotDisturbOutcome {
        if (!ownership.read()) return DoNotDisturbOutcome.USER_CONTROLLED
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return DoNotDisturbOutcome.FAILED
        Activation(manager).apply { adopt() }.stop()
        val outcome = when (filter()) {
            Filter.OFF -> DoNotDisturbOutcome.DISABLED
            Filter.PRIORITY, Filter.OTHER -> DoNotDisturbOutcome.USER_CONTROLLED
            // The claim is kept, so that the user can try again.
            Filter.DENIED -> return DoNotDisturbOutcome.NO_ACCESS
            Filter.UNKNOWN -> return DoNotDisturbOutcome.FAILED
        }
        if (!ownership.set(false)) Log.w(TAG, "Do Not Disturb ownership was not cleared")
        return outcome
    }

    private suspend fun userControlled(): DoNotDisturbOutcome {
        forget()
        if (ownership.read()) ownership.set(false)
        return DoNotDisturbOutcome.USER_CONTROLLED
    }

    private fun forget() {
        val current = activation ?: return
        activation = null
        context.unregisterReceiver(current)
    }

    private enum class Filter { OFF, PRIORITY, OTHER, DENIED, UNKNOWN }

    private fun filter(): Filter {
        val result = try {
            if (!context.notificationAccessGranted()) Filter.DENIED else {
                when (context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter) {
                    INTERRUPTION_FILTER_ALL -> Filter.OFF
                    INTERRUPTION_FILTER_PRIORITY -> Filter.PRIORITY
                    NotificationManager.INTERRUPTION_FILTER_ALARMS, NotificationManager.INTERRUPTION_FILTER_NONE -> Filter.OTHER
                    else -> Filter.UNKNOWN
                }
            }
        } catch (_: SecurityException) {
            Filter.DENIED
        } catch (_: RuntimeException) {
            Filter.UNKNOWN
        }
        if (result != Filter.PRIORITY) forget()
        return result
    }

    // Only the live receiver can vouch for continuity.
    private inner class Activation(private val manager: NotificationManager) : BroadcastReceiver() {
        @Volatile
        var valid = true
            private set
        private var awaitingEnable = true
        private var ruleId: String? = null
        private val conditionId = Condition.newId(context).appendPath("voice").build()

        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED) return
            // The first notification can be our own transition from ALL to PRIORITY.
            val priority = runCatching { manager.currentInterruptionFilter }.getOrNull() == INTERRUPTION_FILTER_PRIORITY
            if (!awaitingEnable || !priority) valid = false
            awaitingEnable = false
        }

        fun start() {
            if (Build.VERSION.SDK_INT >= 35) {
                manager.setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
                return
            }
            // Before Android 15 setInterruptionFilter(ALL) is global. Address only our rule,
            // even if the user's OFF and ON broadcasts are delayed or coalesced.
            val existing = ownRules()
            val id = if (existing.isEmpty()) {
                manager.addAutomaticZenRule(
                    AutomaticZenRule(
                        "OFFKA", null, ComponentName(context, MainActivity::class.java), conditionId,
                        null, INTERRUPTION_FILTER_PRIORITY, true,
                    ),
                )
            } else {
                val (key, rule) = existing.entries.single()
                check(rule.isEnabled && rule.interruptionFilter == INTERRUPTION_FILTER_PRIORITY)
                manager.setAutomaticZenRuleState(key, condition(Condition.STATE_FALSE))
                key
            }
            checkNotNull(id)
            ruleId = id
            manager.setAutomaticZenRuleState(id, condition(Condition.STATE_TRUE))
        }

        /** Takes over the rule of an earlier process. From Android 15 the system knows by itself which one is ours. */
        fun adopt() {
            if (Build.VERSION.SDK_INT < 35) ruleId = ownRules().keys.singleOrNull()
        }

        private fun ownRules() = manager.automaticZenRules.filterValues { it.conditionId == conditionId }

        /** Ends only the rule of OFFKA. A mode turned on by the user stays on. */
        fun stop() {
            val id = ruleId
            if (id != null) {
                manager.setAutomaticZenRuleState(id, condition(Condition.STATE_FALSE))
            } else if (Build.VERSION.SDK_INT >= 35) {
                manager.setInterruptionFilter(INTERRUPTION_FILTER_ALL)
            }
        }

        private fun condition(state: Int) = Condition(conditionId, "OFFKA", state)
    }

    private companion object {
        const val TAG = "DoNotDisturb"
    }
}
