package app.kusz.offka.action

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import app.kusz.offka.FakeOptionsStore
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.turn.ConfirmedMessage
import app.kusz.offka.surface.WhatsAppCheck
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSmsManager
import org.robolectric.shadows.ShadowSubscriptionManager
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemMessagesTest.ShadowSmsSubscription::class])
class SystemMessagesTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val smsManager: SmsManager = application.getSystemService(SmsManager::class.java)
    private val messages = SystemMessages(application) { smsManager }

    private val long = "Będę za pięć minut, bo jeszcze stoję w korku na moście, ale już widzę zjazd. Zaczekaj proszę."

    init {
        ShadowSmsSubscription.smsService = true
        ShadowSmsSubscription.phoneStateNeeded = false
        ShadowSmsSubscription.sendFailure = null
        shadowOf(application).grantPermissions(Manifest.permission.SEND_SMS)
        shadowOf(application.packageManager)
            .setSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING, true)
    }

    private fun CoroutineScope.send(text: String = "Będę za 5 minut"): Deferred<SendResult> =
        async(start = CoroutineStart.UNDISPATCHED) { messages.send("600100200", text) }

    private val sentIntents: List<PendingIntent>
        get() = shadowOf(smsManager).lastSentMultipartTextMessageParams.sentIntents

    private fun report(part: Int, result: Int) {
        sentIntents[part].send(application, result, null)
        ShadowLooper.idleMainLooper()
    }

    @Test
    @Config(application = ReplyApplication::class)
    fun `notification reading delegates to the connected listener only with access`() = runBlocking {
        val apps = setOf(application.packageName)
        (application as ReplyApplication).optionsStore.options = Options(messages = true, notificationApps = apps)
        val manager = shadowOf(application.getSystemService(NotificationManager::class.java))
        val component = PlaybackAccessService.component(application)
        val listener = PlaybackAccessService()
        shadowOf(listener).addActiveNotification(application.packageName, 1, Notification().apply {
            extras.putString(Notification.EXTRA_TEMPLATE, Notification.MessagingStyle::class.java.name)
            extras.putCharSequence(Notification.EXTRA_TITLE, "Karola")
        })
        listener.onListenerConnected()
        try {
            manager.setNotificationListenerAccessGranted(component, true)
            assertEquals("Karola", messages.notifications(apps)!!.chosen.single().conversation.name)
            manager.setNotificationListenerAccessGranted(component, false)
            assertNull(messages.notifications(apps))
        } finally {
            listener.onListenerDisconnected()
        }
    }

    @Test
    @Config(application = ReplyApplication::class)
    fun `public send routes the captured conversation only to its reply action`() = runBlocking {
        (application as ReplyApplication).optionsStore.options = Options(messages = true)
        shadowOf(application.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(PlaybackAccessService.component(application), true)
        val listener = PlaybackAccessService()
        val pending = PendingIntent.getBroadcast(
            application, 1, Intent("reply").setPackage(application.packageName), PendingIntent.FLAG_MUTABLE,
        )
        val notification = Notification().apply {
            extras.putString(Notification.EXTRA_TEMPLATE, Notification.MessagingStyle::class.java.name)
            extras.putCharSequence(Notification.EXTRA_TITLE, "Karola")
            actions = arrayOf(Notification.Action.Builder(null, "Reply", pending)
                .addRemoteInput(RemoteInput.Builder("answer").build()).build())
        }
        shadowOf(listener).addActiveNotification(application.packageName, 1, notification)
        listener.onListenerConnected()
        try {
            val target = messages.conversations()!!.single()
            val result = assertIs<SendResult.Passed>(messages.send(confirmed(target)))
            assertEquals(target.app, result.app)
            val intent = shadowOf(application).broadcastIntents.single { it.action == "reply" }
            assertEquals("OK", RemoteInput.getResultsFromIntent(intent).getCharSequence("answer"))
            assertNull(shadowOf(smsManager).lastSentMultipartTextMessageParams)
        } finally {
            listener.onListenerDisconnected()
        }
    }

    // Keep the production confirmation constructor private to the state machine.
    private fun confirmed(
        target: Conversation? = null, draft: Boolean = false, text: String = "OK", inCar: Boolean = false,
    ): ConfirmedMessage {
        val constructor = Class.forName("app.kusz.offka.core.turn.ReadBackMessage").declaredConstructors.single()
        constructor.isAccessible = true
        val number = if (draft) "48600100200" else if (target == null) "600100200" else null
        return constructor.newInstance("Karola", number, target, text, draft, inCar) as ConfirmedMessage
    }

    private fun installWhatsApp(enabled: Boolean = true) {
        shadowOf(application.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.whatsapp"
            applicationInfo = ApplicationInfo().also {
                it.packageName = packageName
                it.enabled = enabled
            }
        })
    }

    @Test
    fun `only ordinary WhatsApp receives the exact confirmed text without checking registration`() = runBlocking {
        installWhatsApp()
        val text = "Żółć & # + %20?\nDruga linia 🇵🇱"
        assertEquals(SendResult.DraftOpened, messages.send(confirmed(draft = true, text = text)))
        val intent = shadowOf(application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertEquals("https://wa.me/48600100200", intent.dataString!!.substringBefore('?'))
        assertEquals(text, intent.data!!.getQueryParameter("text"))
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `car permission lets a confirmed draft open on the phone`() = runBlocking {
        installWhatsApp()
        ShadowSettings.setCanDrawOverlays(true)
        assertEquals(SendResult.DraftOpened, messages.send(confirmed(draft = true, inCar = true)))
        val intent = shadowOf(application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals("https://wa.me/48600100200?text=OK", intent.dataString)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
    }

    @Test
    fun `draft checks installation car permission and lock and never falls back to SMS`() = runBlocking {
        val draft = confirmed(draft = true)
        assertEquals(SendResult.DraftFailure.MISSING, messages.send(draft))
        installWhatsApp(false)
        assertEquals(SendResult.DraftFailure.MISSING, messages.draftProblem(false))
        installWhatsApp()
        assertEquals(SendResult.DraftFailure.OVERLAY, messages.draftProblem(true))
        assertNull(messages.draftProblem(false))
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertEquals(SendResult.DraftFailure.LOCKED, messages.send(draft))
        assertNull(shadowOf(application).nextStartedActivity)
        assertNull(shadowOf(smsManager).lastSentMultipartTextMessageParams)
    }

    @Test
    fun `optional WhatsApp readiness needs contacts but no SMS permission`() = runBlocking {
        val options = FakeOptionsStore(Options(messages = true))
        val check = WhatsAppCheck(application, options)
        assertEquals(CheckResult.OPTIONAL_APP_MISSING, check.check())
        installWhatsApp(false)
        assertEquals(CheckResult.OPTIONAL_APP_MISSING, check.check())
        installWhatsApp()
        shadowOf(application).denyPermissions(Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS)
        assertEquals(CheckResult.Missing(MissingPermission.CONTACTS), check.check())
        shadowOf(application).grantPermissions(Manifest.permission.READ_CONTACTS)
        assertEquals(CheckResult.READY, check.check())
        options.options = Options()
        assertEquals(CheckResult.OFF, check.check())
    }

    @Test
    fun `Android launch errors end the draft`() = runBlocking {
        installWhatsApp()
        val context = object : ContextWrapper(application) {
            override fun startActivity(intent: Intent) = throw SecurityException(intent.dataString)
        }
        assertEquals(SendResult.DraftFailure.FAILED, SystemMessages(context).send(confirmed(draft = true)))
    }

    @Test
    fun `public send routes a number to the SMS manager`() = runBlocking {
        val sending = async(start = CoroutineStart.UNDISPATCHED) { messages.send(confirmed()) }
        val sms = shadowOf(smsManager).lastSentMultipartTextMessageParams
        assertEquals("600100200", sms.destinationAddress)
        assertEquals(listOf("OK"), sms.parts)
        report(0, Activity.RESULT_OK)
        assertEquals(SendResult.Sent(1), sending.await())
    }

    @Test
    fun `a short text is sent once, in one part, and is sent when it is reported so`() = runBlocking {
        val sending = send()
        val sent = shadowOf(smsManager).lastSentMultipartTextMessageParams
        assertEquals("600100200", sent.destinationAddress)
        assertEquals(listOf("Będę za 5 minut"), sent.parts)
        assertFalse(sending.isCompleted)
        report(0, Activity.RESULT_OK)
        assertEquals(SendResult.Sent(1), sending.await())
    }

    @Test
    fun `a Polish text longer than 70 characters goes in several parts, sent only when all are reported`() =
        runBlocking {
            assertTrue(long.length > 70)
            val sending = send(long)
            val parts = shadowOf(smsManager).lastSentMultipartTextMessageParams.parts
            assertEquals(2, parts.size)
            assertEquals(long, parts.joinToString(""))
            assertEquals(2, sentIntents.size)
            report(1, Activity.RESULT_OK)
            assertFalse(sending.isCompleted, "one part is not all of them")
            report(0, Activity.RESULT_OK)
            assertEquals(SendResult.Sent(2), sending.await())
        }

    @Test
    fun `without the phone-state permission OFFKA divides a long text itself and sends it`() = runBlocking {
        ShadowSmsSubscription.phoneStateNeeded = true
        val sending = send(long)
        val parts = shadowOf(smsManager).lastSentMultipartTextMessageParams.parts
        assertEquals(divideText(long), parts)
        assertEquals(long, parts.joinToString(""))
        parts.indices.forEach { report(it, Activity.RESULT_OK) }
        assertEquals(SendResult.Sent(parts.size), sending.await())
    }

    @Test
    fun `one part that fails is not sent, however the others went`() = runBlocking {
        val sending = send(long)
        report(0, Activity.RESULT_OK)
        report(1, SmsManager.RESULT_ERROR_GENERIC_FAILURE)
        assertEquals(SendResult.Refused, sending.await())
    }

    @Test
    fun `no service and the radio off are no network`() = runBlocking {
        listOf(SmsManager.RESULT_ERROR_NO_SERVICE, SmsManager.RESULT_ERROR_RADIO_OFF).forEach { error ->
            val sending = send()
            report(0, error)
            assertEquals(SendResult.NoNetwork, sending.await())
        }
    }

    @Test
    fun `a generic failure is refused`() = runBlocking {
        val sending = send()
        report(0, SmsManager.RESULT_ERROR_GENERIC_FAILURE)
        assertEquals(SendResult.Refused, sending.await())
    }

    @Test
    fun `a late report of an earlier sending is not counted for the next`() = runBlocking {
        val first = send(long)
        val earlier = sentIntents[1]
        report(0, SmsManager.RESULT_ERROR_NO_SERVICE)
        assertEquals(SendResult.NoNetwork, first.await())

        val second = send()
        earlier.send(application, Activity.RESULT_OK, null)
        ShadowLooper.idleMainLooper()
        assertFalse(second.isCompleted)
        report(0, Activity.RESULT_OK)
        assertEquals(SendResult.Sent(1), second.await())
    }

    @Test
    fun `cancelled waiting forgets its receiver and sends nothing again`() = runBlocking {
        val receivers = shadowOf(application).registeredReceivers.size
        val sending = send()
        val sentIntent = sentIntents[0]
        assertEquals(receivers + 1, shadowOf(application).registeredReceivers.size)
        sending.cancel()
        ShadowLooper.idleMainLooper()
        assertEquals(receivers, shadowOf(application).registeredReceivers.size)
        shadowOf(smsManager).clearLastSentMultipartTextMessageParams()
        sentIntent.send(application, Activity.RESULT_OK, null)
        ShadowLooper.idleMainLooper()
        assertNull(shadowOf(smsManager).lastSentMultipartTextMessageParams)
    }

    @Test
    fun `without the permission nothing is sent`() = runBlocking {
        shadowOf(application).denyPermissions(Manifest.permission.SEND_SMS)
        assertFalse(messages.allowed)
        assertEquals(SendResult.NotAllowed, send().await())
        assertNull(shadowOf(smsManager).lastSentMultipartTextMessageParams)
    }

    @Test
    fun `a phone for one card needs no choice`() {
        assertTrue(SystemMessages(application).simChosen)
    }

    @Test
    fun `two cards without one chosen for SMS messages send nothing`() = runBlocking {
        shadowOf(application.getSystemService(TelephonyManager::class.java)).setActiveModemCount(2)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        assertFalse(messages.simChosen)
        assertEquals(SendResult.NoSimChosen, send().await())
        assertNull(shadowOf(smsManager).lastSentMultipartTextMessageParams)
    }

    @Test
    fun `two cards with one chosen for SMS messages send through the chosen one`() {
        shadowOf(application.getSystemService(TelephonyManager::class.java)).setActiveModemCount(2)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(2)
        assertTrue(messages.simChosen)
        assertEquals(2, chosenManager(application)?.subscriptionId)
    }

    @Test
    fun `a permission withdrawn while sending is not allowed`() = runBlocking {
        ShadowSmsSubscription.sendFailure = SecurityException("SEND_SMS")
        val receivers = shadowOf(application).registeredReceivers.size
        assertEquals(SendResult.NotAllowed, send().await())
        assertEquals(receivers, shadowOf(application).registeredReceivers.size)
    }

    @Test
    fun `any other failure while sending is refused`() = runBlocking {
        ShadowSmsSubscription.sendFailure = IllegalArgumentException("Invalid destinationAddress")
        val receivers = shadowOf(application).registeredReceivers.size
        assertEquals(SendResult.Refused, send().await())
        assertEquals(receivers, shadowOf(application).registeredReceivers.size)
    }

    @Test
    fun `without an SMS manager nothing is sent`() = runBlocking {
        val none = SystemMessages(application) { null }
        assertEquals(SendResult.Refused, none.send("600100200", "Będę za 5 minut"))
    }

    @Test
    fun `a text that cannot be divided into parts is not sent`() = runBlocking {
        ShadowSmsSubscription.smsService = false
        assertEquals(SendResult.Refused, send().await())
        assertNull(shadowOf(smsManager).lastSentMultipartTextMessageParams)
    }

    /** Android's own division into parts asks the SMS service only for the card, which Robolectric does not have. */
    @Implements(SmsManager::class)
    class ShadowSmsSubscription : ShadowSmsManager() {
        @RealObject
        private lateinit var real: SmsManager

        @Implementation
        protected fun getSubscriptionId(): Int {
            if (!smsService) throw UnsupportedOperationException("Sms is not supported")
            if (phoneStateNeeded) throw SecurityException("READ_PHONE_STATE")
            val id = ReflectionHelpers.getField<Int>(real, "mSubId")
            return if (id == SubscriptionManager.DEFAULT_SUBSCRIPTION_ID) 1 else id
        }

        @Implementation
        override fun sendMultipartTextMessage(
            destinationAddress: String?,
            scAddress: String?,
            parts: ArrayList<String>?,
            sentIntents: ArrayList<PendingIntent>?,
            deliveryIntents: ArrayList<PendingIntent>?,
        ) {
            sendFailure?.let { throw it }
            super.sendMultipartTextMessage(destinationAddress, scAddress, parts, sentIntents, deliveryIntents)
        }

        companion object {
            var smsService = true

            /** As on a Pixel, where dividing a long text reads the SIM card. */
            var phoneStateNeeded = false
            var sendFailure: RuntimeException? = null
        }
    }
}
