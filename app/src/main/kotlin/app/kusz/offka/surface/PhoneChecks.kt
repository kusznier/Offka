package app.kusz.offka.surface

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.kusz.offka.ExternalApps
import app.kusz.offka.action.isInstalled
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.options.readOrFirst

/** Whether the assistant gesture starts OFFKA. */
class AssistantCheck(private val context: Context) : ReadinessCheck {
    override suspend fun check(): CheckResult =
        ready(context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT))
}

/** Only reads the permission. The main screen asks for it. */
class MicrophoneCheck(private val context: Context) : ReadinessCheck {
    override suspend fun check(): CheckResult = ready(context.microphoneAllowed())
}

/** Whether the button of a headset starts OFFKA, and a Bluetooth headset can then be listened through. */
class HeadsetCheck(private val context: Context) : ReadinessCheck {
    override suspend fun check(): CheckResult =
        // First, because without it the permission would be of no use.
        when {
            !AssistSignal.FROM_HEADSETS.all(::startsOffka) -> CheckResult.OTHER_APP_USED
            !context.isAllowed(Manifest.permission.BLUETOOTH_CONNECT) ->
                CheckResult.Missing(MissingPermission.BLUETOOTH_CONNECT)
            else -> CheckResult.READY
        }

    /** Several apps without a chosen one resolve to Android's own question. */
    private fun startsOffka(action: String): Boolean {
        val flags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
        val used = context.packageManager.resolveActivity(Intent(action), flags)
        return used?.activityInfo?.packageName == context.packageName
    }
}

/** Calling a contact needs the function on and both permissions. They are given only in the app's settings. */
class CallsCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult {
        if (!optionsStore.readOrFirst().calls) return CheckResult.OFF
        return when {
            !context.isAllowed(Manifest.permission.READ_CONTACTS) -> CheckResult.Missing(MissingPermission.CONTACTS)
            !context.isAllowed(Manifest.permission.CALL_PHONE) -> CheckResult.Missing(MissingPermission.PHONE)
            else -> CheckResult.READY
        }
    }
}

/** Calling back needs the function on, calling on, the phone's log of calls and the phone permission. */
class CallBackCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult {
        val options = optionsStore.readOrFirst()
        if (!options.callback || !options.calls) return CheckResult.OFF
        return when {
            !context.isAllowed(Manifest.permission.READ_CALL_LOG) -> CheckResult.Missing(MissingPermission.CALL_LOG)
            !context.isAllowed(Manifest.permission.CALL_PHONE) -> CheckResult.Missing(MissingPermission.PHONE)
            else -> CheckResult.READY
        }
    }
}

/** Both permissions belong to one group. They are given only in the app's settings. */
class CalendarCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult {
        if (!optionsStore.readOrFirst().calendarAndReminders) return CheckResult.OFF
        return if (context.isAllowed(Manifest.permission.READ_CALENDAR) &&
            context.isAllowed(Manifest.permission.WRITE_CALENDAR)
        ) {
            CheckResult.READY
        } else {
            CheckResult.Missing(MissingPermission.CALENDAR)
        }
    }
}

/**
 * Sending SMS messages needs the function on, the permission, which Android may give by itself, and the contacts, in which
 * the recipient is found.
 */
class MessagesCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult = when {
        !optionsStore.readOrFirst().messages -> CheckResult.OFF
        !context.isAllowed(Manifest.permission.SEND_SMS) -> CheckResult.Missing(MissingPermission.SEND_SMS)
        !context.isAllowed(Manifest.permission.READ_CONTACTS) -> CheckResult.Missing(MissingPermission.CONTACTS)
        else -> CheckResult.READY
    }
}

class WhatsAppCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult = when {
        !optionsStore.readOrFirst().messages -> CheckResult.OFF
        !context.isInstalled(ExternalApps.WhatsApp.PACKAGE) -> CheckResult.OPTIONAL_APP_MISSING
        !context.isAllowed(Manifest.permission.READ_CONTACTS) -> CheckResult.Missing(MissingPermission.CONTACTS)
        else -> CheckResult.READY
    }
}

/** Opening apps needs no permission, so only its switch is looked at. */
class AppsCheck(private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult =
        if (optionsStore.readOrFirst().apps) CheckResult.READY else CheckResult.OFF
}

internal fun Context.microphoneAllowed() = isAllowed(Manifest.permission.RECORD_AUDIO)

internal fun Context.isAllowed(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun ready(yes: Boolean) = if (yes) CheckResult.READY else CheckResult.NOT_SET_UP
