package app.kusz.offka

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import app.kusz.offka.core.port.ChatReply
import app.kusz.offka.core.port.ExternalChat
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val PACKAGE = "com.ai.assistance.operit"
private const val ASK = "$PACKAGE.EXTERNAL_CHAT"
private const val RESULT = "${ASK}_RESULT"

private fun Context.receiver(request: Intent): ComponentName? =
    packageManager.queryBroadcastReceivers(request, PackageManager.ResolveInfoFlags.of(0))
        .mapNotNull { it.activityInfo }
        .firstOrNull { it.packageName == PACKAGE && it.exported && it.enabled }
        ?.let { ComponentName(PACKAGE, it.name) }

internal class OperitChat(
    private val context: Context,
    private val resolve: (Intent) -> ComponentName? = context::receiver,
) : ExternalChat {
    override val enabled get() = context.chatPrefs.getBoolean("enabled", false)
    override val words get() = context.chatPrefs.getInt("words", 40).takeIf { it in lengths } ?: 40

    override suspend fun ask(question: String, chatId: String?, words: Int): ChatReply? {
        if (!enabled || question.isBlank()) return null
        val request = Intent(ASK).setPackage(PACKAGE)
        request.component = resolve(request) ?: return null
        val id = UUID.randomUUID().toString()
        request.putExtra("request_id", id)
            .putExtra("reply_package", context.packageName)
            .putExtra("message", "Odpowiedz prostym tekstem po polsku, bez formatowania, do $words słów. $question")
            .putExtra("return_tool_status", false)
            .putExtra("show_floating", false)
            .putExtra("create_new_chat", chatId.isNullOrBlank())
        if (!chatId.isNullOrBlank()) request.putExtra("chat_id", chatId)

        val answer = CompletableDeferred<ChatReply?>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != RESULT || answer.isCompleted) return
                try {
                    // The ID correlates replies; it cannot authenticate their sender.
                    if (intent.getStringExtra("request_id") != id) return
                    val text = intent.getStringExtra("ai_response")?.take(4000)
                    answer.complete(
                        if (intent.getBooleanExtra("success", false) && !text.isNullOrBlank())
                            ChatReply(text, intent.getStringExtra("chat_id")) else null,
                    )
                } catch (_: RuntimeException) {
                    // Ignore unparcelable broadcasts. The caller bounds waiting.
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(RESULT), Context.RECEIVER_EXPORTED)
        try {
            currentCoroutineContext().ensureActive()
            if (!enabled) return null
            context.sendBroadcast(request)
            return answer.await()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }
}
