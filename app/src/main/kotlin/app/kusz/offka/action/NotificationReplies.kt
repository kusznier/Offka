package app.kusz.offka.action

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.Incoming
import app.kusz.offka.core.port.Notifications
import app.kusz.offka.core.port.SendResult

internal class NotificationReplies(
    private val context: Context,
    private val enabled: suspend () -> Boolean = {
        val store = (context.applicationContext as OffkaApplication).optionsStore
        (store.read() as? OptionsResult.Read)?.options?.messages == true
    },
    private val active: (Array<String>?) -> Array<StatusBarNotification>? = { keys ->
        if (context.notificationAccessGranted()) PlaybackAccessService.connected?.getActiveNotifications(keys) else null
    },
) {
    private suspend fun query(key: String? = null): Array<StatusBarNotification>? {
        if (!enabled()) return null
        return try {
            active(key?.let { arrayOf(it) })
        } catch (_: RuntimeException) {
            null
        }
    }

    private suspend fun current(key: String? = null): List<Button>? =
        query(key)?.mapNotNull { item ->
            try {
                button(item)
            } catch (_: Exception) {
                // A missing package or malformed extras cannot identify a safe destination.
                null
            }
        }

    suspend fun notifications(apps: Set<String>): Notifications? {
        if (apps.isEmpty()) return Notifications(emptyList())
        var messaging = false
        val chosen = query()?.mapNotNull { item ->
            try {
                val n = item.notification
                if (!n.isMessaging()) return@mapNotNull null
                messaging = true
                if (item.packageName !in apps) return@mapNotNull null
                val conversation = conversation(item) ?: return@mapNotNull null
                val latest = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
                    ?.let { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                    ?.sortedBy { it.timestamp }?.lastOrNull()
                Incoming(
                    conversation, item.packageName,
                    latest?.senderPerson?.name?.toString()?.takeIf { it.isNotBlank() },
                    latest?.text?.toString()?.takeIf { it.isNotBlank() }, n.shortcutId,
                )
            } catch (_: Exception) {
                null
            }
        } ?: return null
        return Notifications(chosen, messaging)
    }

    suspend fun conversations() = current()?.map { it.conversation }

    suspend fun send(target: Conversation, text: String): SendResult {
        val buttons = current(target.key) ?: return SendResult.NoAccess
        val button = buttons.singleOrNull { it.conversation.copy(time = target.time) == target }
            ?: return SendResult.Gone
        return try {
            val intent = Intent()
            val results = Bundle().apply { putCharSequence(button.input.resultKey, text) }
            RemoteInput.addResultsToIntent(arrayOf(button.input), intent, results)
            button.pending.send(context, 0, intent)
            SendResult.Passed(target.app)
        } catch (_: Exception) {
            SendResult.ReplyFailed
        }
    }

    private class Button(val conversation: Conversation, val input: RemoteInput, val pending: PendingIntent)

    private fun Notification.isMessaging() = flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
        extras.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name

    private fun conversation(item: StatusBarNotification): Conversation? {
        val notification = item.notification
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.takeIf { it.isNotBlank() }
        val group = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, title != null)
        val name = (title ?: if (!group) extras.getCharSequence(Notification.EXTRA_TITLE) else null)
            ?.toString()?.takeIf { it.isNotBlank() } ?: return null
        return Conversation(item.key, name, appName(item) ?: return null, group, item.postTime)
    }

    private fun button(item: StatusBarNotification): Button? {
        if (!item.notification.isMessaging()) return null
        val actions = item.notification.actions?.filter { action ->
            action.actionIntent?.isImmutable == false &&
                action.remoteInputs?.singleOrNull { it.allowFreeFormInput } != null
        } ?: return null
        val action = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
            ?: actions.singleOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_NONE } ?: return null
        val input = action.remoteInputs.single { it.allowFreeFormInput }
        val pending = action.actionIntent
        return Button(conversation(item) ?: return null, input, pending)
    }

    private fun appName(item: StatusBarNotification): String? {
        val pm = context.packageManager
        val app = if (item.packageName == Telephony.Sms.getDefaultSmsPackage(context)) "SMS"
        else pm.getApplicationLabel(
            pm.getApplicationInfo(item.packageName, android.content.pm.PackageManager.ApplicationInfoFlags.of(0)),
        ).toString()
        if (app.isBlank()) return null
        return app
    }
}
