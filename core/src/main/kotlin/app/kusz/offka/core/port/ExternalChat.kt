package app.kusz.offka.core.port

class ChatReply(val text: String, val chatId: String?)

interface ExternalChat {
    val enabled: Boolean get() = false
    val words: Int get() = 40
    suspend fun ask(question: String, chatId: String?, words: Int): ChatReply? = null

    object Disabled : ExternalChat
}
