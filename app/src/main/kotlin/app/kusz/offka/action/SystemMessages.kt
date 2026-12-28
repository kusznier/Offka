package app.kusz.offka.action

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import app.kusz.offka.ExternalApps.WhatsApp
import app.kusz.offka.Log
import app.kusz.offka.core.port.Messages
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.turn.ConfirmedMessage
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.time.TimeSource
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Has Android send SMS messages through the SIM card chosen for them. Android itself keeps what was sent, so the messaging
 * app shows it. Main thread only.
 */
class SystemMessages internal constructor(
    private val context: Context,
    /** Null when Android has none. */
    private val smsManager: () -> SmsManager?,
) : Messages {
    constructor(context: Context) : this(context, { chosenManager(context) })

    override val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    /** A phone for one card needs no choice. With room for two, Android asks each time unless one is chosen. */
    override val simChosen: Boolean
        get() = SubscriptionManager.getDefaultSmsSubscriptionId() != SubscriptionManager.INVALID_SUBSCRIPTION_ID ||
            (context.getSystemService(TelephonyManager::class.java)?.activeModemCount ?: 1) <= 1

    private val replies = NotificationReplies(context)

    override suspend fun conversations() = replies.conversations()
    override suspend fun notifications(apps: Set<String>) = replies.notifications(apps)

    override fun draftProblem(inCar: Boolean): SendResult.DraftFailure? = when {
        context.getSystemService(KeyguardManager::class.java).isKeyguardLocked -> SendResult.DraftFailure.LOCKED
        !context.isInstalled(WhatsApp.PACKAGE) -> SendResult.DraftFailure.MISSING
        inCar && !context.mayDisplayOverApps() -> SendResult.DraftFailure.OVERLAY
        else -> null
    }

    private fun openDraft(message: ConfirmedMessage): SendResult {
        draftProblem(message.inCar)?.let { return it }
        val uri = Uri.parse(WhatsApp.LINK).buildUpon()
            .appendPath(requireNotNull(message.number))
            .appendQueryParameter("text", message.text)
            .build()
        return try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).setPackage(WhatsApp.PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            SendResult.DraftOpened
        } catch (_: RuntimeException) {
            // Android's exception can include the entire URI.
            SendResult.DraftFailure.FAILED
        }
    }

    override suspend fun send(message: ConfirmedMessage): SendResult {
        if (message.draft) return openDraft(message)
        val conversation = message.conversation
        if (conversation != null) return replies.send(conversation, message.text)
        return send(requireNotNull(message.number), message.text)
    }

    /** Sends [text] to [number] once, and waits until every part is reported or one has failed. */
    internal suspend fun send(number: String, text: String): SendResult {
        val started = TimeSource.Monotonic.markNow()
        var parts = 0
        val result = when {
            !allowed -> SendResult.NotAllowed
            !simChosen -> SendResult.NoSimChosen
            else -> {
                val manager = smsManager()
                val divided = manager?.let { divide(it, text) }
                if (manager == null || divided.isNullOrEmpty()) {
                    SendResult.Refused
                } else {
                    parts = divided.size
                    sendParts(manager, number, divided)
                }
            }
        }
        // Never the number or the text.
        Log.i(TAG, "SMS: $result, $parts parts, after ${started.elapsedNow().inWholeMilliseconds} ms")
        return result
    }

    private fun divide(manager: SmsManager, text: String): List<String>? = try {
        manager.divideMessage(text)
    } catch (e: SecurityException) {
        // Android reads the SIM card for a long text, which needs the phone-state permission OFFKA does not have.
        Log.w(TAG, "The SMS is divided by OFFKA: ${e.javaClass.simpleName}")
        divideText(text)
    } catch (e: RuntimeException) {
        Log.w(TAG, "The SMS could not be divided: ${e.javaClass.simpleName}")
        null
    }

    /**
     * Each part reports through its own intent. Only all of them reported as sent make it sent; the first failure ends
     * the waiting. Cancelling stops only the waiting: what Android has taken is not undone, and nothing is sent again.
     */
    private suspend fun sendParts(manager: SmsManager, number: String, parts: List<String>): SendResult =
        suspendCancellableCoroutine { caller ->
            // Its own for every sending, also after a restart, so that late reports of an earlier one are not counted.
            val action = "${context.packageName}.SMS_SENT.${UUID.randomUUID()}"
            val reported = BooleanArray(parts.size)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (!caller.isActive) return
                    val part = intent.getIntExtra(EXTRA_PART, -1)
                    if (part !in reported.indices) return
                    val outcome = when (resultCode) {
                        Activity.RESULT_OK -> null
                        SmsManager.RESULT_ERROR_NO_SERVICE, SmsManager.RESULT_ERROR_RADIO_OFF -> SendResult.NoNetwork
                        else -> {
                            Log.w(TAG, "SMS part refused: $resultCode")
                            SendResult.Refused
                        }
                    }
                    reported[part] = true
                    when {
                        outcome != null -> finish(outcome)
                        reported.all { it } -> finish(SendResult.Sent(parts.size))
                    }
                }

                fun finish(result: SendResult) {
                    forget(this)
                    caller.resume(result)
                }
            }
            context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
            caller.invokeOnCancellation { forget(receiver) }
            val sentIntents = ArrayList(
                parts.indices.map { part ->
                    // Explicit and immutable, each with its own request code, so that no part's report replaces another's.
                    val intent = Intent(action).setPackage(context.packageName).putExtra(EXTRA_PART, part)
                    PendingIntent.getBroadcast(
                        context, part, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                    )
                },
            )
            val failed = try {
                manager.sendMultipartTextMessage(number, null, ArrayList(parts), sentIntents, null)
                null
            } catch (_: SecurityException) {
                // The permission was withdrawn in the meantime.
                SendResult.NotAllowed
            } catch (e: RuntimeException) {
                // The message can hold the number.
                Log.w(TAG, "The SMS could not be sent: ${e.javaClass.simpleName}")
                SendResult.Refused
            }
            if (failed != null) {
                forget(receiver)
                caller.resume(failed)
            }
        }

    private fun forget(receiver: BroadcastReceiver) {
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already forgotten.
        }
    }

    private companion object {
        const val TAG = "SystemMessages"
        const val EXTRA_PART = "part"
    }
}

/**
 * [text] in parts as Android would make them without its carrier settings: 160 characters of the GSM alphabet, 153 each
 * of several, where a character of its extension counts twice; with any other character, such as a Polish letter, 70
 * UTF-16 units, 67 each of several. A pair of surrogates is never split.
 */
internal fun divideText(text: String): List<String> {
    val gsm = text.all { it in GSM_BASIC || it in GSM_EXTENSION }
    fun cost(char: Char) = if (gsm && char in GSM_EXTENSION) 2 else 1
    val single = if (gsm) 160 else 70
    if (text.sumOf { cost(it) } <= single) return listOf(text)
    val limit = if (gsm) 153 else 67
    val parts = mutableListOf<String>()
    var start = 0
    var used = 0
    var index = 0
    while (index < text.length) {
        val length = if (text[index].isHighSurrogate() && index + 1 < text.length) 2 else 1
        val needed = (index until index + length).sumOf { cost(text[it]) }
        if (used + needed > limit) {
            parts += text.substring(start, index)
            start = index
            used = 0
        }
        used += needed
        index += length
    }
    parts += text.substring(start)
    return parts
}

private const val GSM_BASIC =
    "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§" +
        "¿abcdefghijklmnopqrstuvwxyzäöñüà"
private const val GSM_EXTENSION = "\u000C^{}\\[~]|€"

internal fun chosenManager(context: Context): SmsManager? {
    val manager = context.getSystemService(SmsManager::class.java) ?: return null
    val chosen = SubscriptionManager.getDefaultSmsSubscriptionId()
    return if (chosen == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
        manager
    } else {
        manager.createForSubscriptionId(chosen)
    }
}
