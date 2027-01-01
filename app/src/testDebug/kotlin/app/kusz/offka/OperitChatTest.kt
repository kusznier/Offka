package app.kusz.offka

import android.content.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OperitChatTest {
    private val target = ComponentName("com.ai.assistance.operit", "Receiver")
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        var active: BroadcastReceiver? = null
        val requests = mutableListOf<Intent>()
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? {
            assertNull(active)
            assertEquals(1, filter.countActions())
            assertEquals("com.ai.assistance.operit.EXTERNAL_CHAT_RESULT", filter.getAction(0))
            assertEquals(Context.RECEIVER_EXPORTED, flags)
            active = receiver
            return null
        }
        override fun unregisterReceiver(receiver: BroadcastReceiver) {
            assertSame(active, receiver)
            active = null
        }
        override fun sendBroadcast(intent: Intent) {
            assertNotNull(active)
            requests += intent
        }
    }

    @Test fun optInAndMissingReceiver() = runTest {
        context.chatPrefs.edit().clear().apply()
        val chat = OperitChat(context) { target }
        assertEquals(40, chat.words)
        assertNull(chat.ask("test", null, 40))
        context.chatPrefs.edit().putBoolean("enabled", true).putInt("words", 80).apply()
        val missing = OperitChat(context)
        assertTrue(missing.enabled)
        assertEquals(80, missing.words)
        assertNull(missing.ask("test", null, 80))
        assertTrue(context.requests.isEmpty())
        assertNull(context.active)
    }

    @Test fun correlationLimitsAndCleanup() = runTest {
        context.chatPrefs.edit().putBoolean("enabled", true).apply()
        val pm = shadowOf(context.packageManager)
        val info = pm.addReceiverIfNotPresent(target)
        info.exported = true
        info.enabled = true
        pm.addOrUpdateReceiver(info)
        pm.addIntentFilterForReceiver(target, IntentFilter("com.ai.assistance.operit.EXTERNAL_CHAT"))
        val chat = OperitChat(context)
        val ids = mutableSetOf<String>()
        repeat(4) { index ->
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                chat.ask("test", if (index == 1) "thread" else null, 20)
            }
            val request = context.requests.last()
            assertEquals("com.ai.assistance.operit.EXTERNAL_CHAT", request.action)
            assertEquals("com.ai.assistance.operit", request.`package`)
            assertFalse(request.getBooleanExtra("return_tool_status", true))
            assertFalse(request.getBooleanExtra("show_floating", true))
            assertTrue(request.getStringExtra("message")!!.endsWith(" test"))
            assertEquals(target, request.component)
            assertEquals(context.packageName, request.getStringExtra("reply_package"))
            assertEquals(index != 1, request.getBooleanExtra("create_new_chat", false))
            assertEquals(if (index == 1) "thread" else null, request.getStringExtra("chat_id"))
            assertTrue(request.getStringExtra("message")!!.contains("20 słów"))
            val id = request.getStringExtra("request_id")!!
            assertTrue(ids.add(id))
            val receiver = context.active!!
            val result = Intent("com.ai.assistance.operit.EXTERNAL_CHAT_RESULT").putExtra("request_id", "wrong")
                .putExtra("chat_id", "returned")
            receiver.onReceive(context, result)
            result.putExtra("request_id", id)
            receiver.onReceive(context, Intent(result).setAction("wrong"))
            yield()
            assertFalse(pending.isCompleted)
            result.putExtra("success", index != 1).putExtra("ai_response", if (index == 2) "" else "x".repeat(5000))
            if (index == 3) pending.cancelAndJoin() else {
                receiver.onReceive(context, result)
                receiver.onReceive(context, result.putExtra("success", false))
                if (index == 0) {
                    val reply = assertNotNull(pending.await())
                    assertEquals(4000, reply.text.length)
                    assertEquals("returned", reply.chatId)
                } else assertNull(pending.await())
            }
            assertNull(context.active)
            receiver.onReceive(context, result)
        }
    }
}
