package app.kusz.offka.action

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.kusz.offka.FakeOptionsStore
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.port.SendResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationListenerService
import org.robolectric.shadows.ShadowTelephony

class ReplyApplication : OffkaApplication() {
    override val optionsStore = FakeOptionsStore()
}

@Implements(NotificationListenerService::class)
class CountingListener : ShadowNotificationListenerService() {
    var queries = 0

    @Implementation
    override fun getActiveNotifications(keys: Array<String>?, trim: Int): Array<StatusBarNotification> {
        queries++
        return super.getActiveNotifications(keys, trim)
    }
}

@RunWith(RobolectricTestRunner::class)
class NotificationRepliesTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private var enabled = true
    private var reads = 0
    private var open = emptyArray<StatusBarNotification>()
    private val replies = NotificationReplies(app, { enabled }) {
        reads++
        open
    }

    private fun pending(id: Int) = PendingIntent.getBroadcast(
        app, id, Intent("reply.$id").setPackage(app.packageName), PendingIntent.FLAG_MUTABLE,
    )

    @Suppress("DEPRECATION")
    private fun item(id: Int, name: String, time: Long, button: Int = id): StatusBarNotification {
        val n = Notification()
        n.extras.putString(Notification.EXTRA_TEMPLATE, Notification.MessagingStyle::class.java.name)
        n.extras.putCharSequence(Notification.EXTRA_TITLE, name)
        n.extras.putBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        n.actions = arrayOf(
            Notification.Action.Builder(null, "Reply", pending(button))
                .addRemoteInput(RemoteInput.Builder("answer").build())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .build(),
        )
        return StatusBarNotification(
            app.packageName, app.packageName, id, null, Process.myUid(), Process.myPid(),
            0, n, Process.myUserHandle(), time,
        )
    }

    @Test
    fun `reading needs no button and selects latest message without touching other apps`() = runBlocking {
        val group = item(1, "Karola", 20)
        group.notification.actions = null
        val sender = android.app.Person.Builder().setName("Karola").build()
        val style = Notification.MessagingStyle(sender).setGroupConversation(true).setConversationTitle("Rodzina")
            .addMessage("Nowa", 30, sender).addMessage("Stara", 10, sender)
        group.notification.extras.putAll(Notification.Builder(app, "messages").setStyle(style).build().extras)
        val summary = item(2, "Summary", 40)
        summary.notification.flags = Notification.FLAG_GROUP_SUMMARY
        val unrelated = item(3, "Mail", 50)
        unrelated.notification.extras.remove(Notification.EXTRA_TEMPLATE)
        open = arrayOf(group, summary, unrelated)
        val chosen = setOf(app.packageName)
        enabled = false
        assertNull(replies.notifications(chosen))
        assertEquals(0, reads)
        enabled = true
        val excluded = replies.notifications(setOf("other"))!!
        assertTrue(excluded.hasMessaging)
        assertTrue(excluded.chosen.isEmpty())
        val message = replies.notifications(chosen)!!.chosen.single()
        assertEquals("Rodzina", message.conversation.name)
        assertEquals("Nowa", message.text)
        assertEquals("Karola", message.sender)
        group.notification.extras.remove(Notification.EXTRA_MESSAGES)
        assertNull(replies.notifications(chosen)!!.chosen.single().text)
        open = arrayOf(summary, unrelated)
        assertEquals(false, replies.notifications(chosen)!!.hasMessaging)
        assertTrue(sent.isEmpty())
    }

    private val sent get() = shadowOf(app).broadcastIntents.filter { it.action?.startsWith("reply.") == true }

    @Test
    @Config(application = ReplyApplication::class, shadows = [CountingListener::class])
    fun `default queries require both switch and access`() = runBlocking {
        val listener = PlaybackAccessService()
        val shadow = Shadow.extract<CountingListener>(listener)
        shadow.addActiveNotification(item(1, "Karola", 1))
        val manager = shadowOf(app.getSystemService(NotificationManager::class.java))
        val component = PlaybackAccessService.component(app)
        val real = NotificationReplies(app)
        listener.onListenerConnected()
        try {
            manager.setNotificationListenerAccessGranted(component, true)
            assertNull(real.conversations())
            (app as ReplyApplication).optionsStore.options = Options(messages = true)
            manager.setNotificationListenerAccessGranted(component, false)
            assertNull(real.conversations())
            assertNull(real.notifications(setOf(app.packageName)))
            assertEquals(0, shadow.queries)
            manager.setNotificationListenerAccessGranted(component, true)
            assertEquals("Karola", real.conversations()!!.single().name)
            assertEquals(1, shadow.queries)
        } finally {
            listener.onListenerDisconnected()
        }
    }

    @Test
    fun `app label or default SMS is used for discovery and handoff and blank labels are skipped`() = runBlocking {
        open = arrayOf(item(1, "Karola", 1))
        val info = app.applicationInfo
        fun label(value: String) {
            info.nonLocalizedLabel = value
            shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
                packageName = app.packageName
                applicationInfo = info
            })
        }
        label(" ")
        assertTrue(replies.conversations()!!.isEmpty())
        label("Signal")
        for (expected in listOf("Signal", "SMS")) {
            if (expected == "SMS") ShadowTelephony.ShadowSms.setDefaultSmsPackage(app.packageName)
            val target = replies.conversations()!!.single()
            assertEquals(expected, target.app)
            assertEquals(expected, assertIs<SendResult.Passed>(replies.send(target, "OK")).app)
        }
    }

    @Test
    fun `blank conversation title falls back to the individual title`() = runBlocking {
        val entry = item(1, "Karola", 1)
        entry.notification.extras.remove(Notification.EXTRA_IS_GROUP_CONVERSATION)
        entry.notification.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, "  ")
        open = arrayOf(entry)
        val target = replies.conversations()!!.single()
        assertEquals("Karola", target.name)
        assertEquals(false, target.group)
    }

    @Test
    fun `invalid semantic actions are skipped before choosing a valid reply or unique fallback`() = runBlocking {
        val entry = item(1, "Karola", 1)
        val valid = entry.notification.actions.single()
        val immutable = PendingIntent.getBroadcast(app, 2, Intent("reply.2"), PendingIntent.FLAG_IMMUTABLE)
        val invalid = arrayOf(
            Notification.Action.Builder(null, "Missing input", pending(3))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build(),
            Notification.Action.Builder(null, "Immutable", immutable).addRemoteInput(valid.remoteInputs.single())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build(),
        )
        val fallback = Notification.Action.Builder(null, "Fallback", pending(4))
            .addRemoteInput(valid.remoteInputs.single()).build()
        open = arrayOf(entry)
        entry.notification.actions = invalid + fallback + valid
        val target = replies.conversations()!!.single()
        replies.send(target, "Yes")
        entry.notification.actions = invalid + fallback
        replies.send(target, "OK")
        assertEquals(listOf("reply.1", "reply.4"), sent.map { it.action })
        entry.notification.actions = invalid + fallback + fallback
        assertTrue(replies.conversations()!!.isEmpty())
    }

    @Test
    fun `disabled before lookup or confirmation never queries notifications`() = runBlocking {
        open = arrayOf(item(1, "Karola", 1))
        val target = replies.conversations()!!.single()
        enabled = false
        assertNull(replies.conversations())
        assertEquals(SendResult.NoAccess, replies.send(target, "OK"))
        assertEquals(1, reads)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `hidden body is unnecessary but name style and reply action are required`() = runBlocking {
        open = arrayOf(
            item(1, "Karola", 1),
            item(2, "", 2),
            item(3, "Jan", 3).also { it.notification.actions = null },
            item(4, "Jan", 4).also { it.notification.extras.remove(Notification.EXTRA_TEMPLATE) },
            item(5, "Jan", 5).also { it.notification.flags = Notification.FLAG_GROUP_SUMMARY },
        )
        assertEquals("Karola", replies.conversations()!!.single().name)
    }

    @Test
    fun `dismissal or key reuse never reaches a similar conversation`() = runBlocking {
        open = arrayOf(item(1, "Karola", 1))
        val target = replies.conversations()!!.single()
        open = arrayOf(item(2, "Karola", 2), item(3, "Karola Praca", 3))
        assertEquals(SendResult.Gone, replies.send(target, "OK"))
        open += item(1, "Karola Praca", 4)
        assertEquals(SendResult.Gone, replies.send(target, "OK"))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `renewed button receives the text once even with a newer sender`() = runBlocking {
        open = arrayOf(item(1, "Karola", 1))
        val target = replies.conversations()!!.single()
        open = arrayOf(item(1, "Karola", 2, 42), item(2, "Jan", 3))
        assertIs<SendResult.Passed>(replies.send(target, "Już jadę"))
        assertEquals("reply.42", sent.single().action)
        assertEquals("Już jadę", RemoteInput.getResultsFromIntent(sent.single()).getCharSequence("answer"))
    }

    @Test
    fun `unmarked free form action works and group status cannot change before confirmation`() = runBlocking {
        val group = item(1, "Karola", 1)
        group.notification.extras.putBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, true)
        group.notification.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, "Rodzina")
        group.notification.actions = arrayOf(
            Notification.Action.Builder(null, "Reply", pending(7))
                .addRemoteInput(RemoteInput.Builder("answer").build()).build(),
        )
        open = arrayOf(group)
        val target = replies.conversations()!!.single()
        assertTrue(target.group)
        assertEquals("Rodzina", target.name)
        open = arrayOf(item(1, "Rodzina", 2))
        assertEquals(SendResult.Gone, replies.send(target, "OK"))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `cancelled pending intent fails without a fallback`() = runBlocking {
        open = arrayOf(item(1, "Karola", 1))
        val target = replies.conversations()!!.single()
        open.single().notification.actions.single().actionIntent.cancel()
        assertEquals(SendResult.ReplyFailed, replies.send(target, "OK"))
        assertTrue(sent.isEmpty())
    }
}
