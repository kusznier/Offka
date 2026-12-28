package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.port.ContactReference
import java.time.Instant
import java.time.ZonedDateTime

/** How far a request to call back has got. Printing it reveals nothing. */
data class CallBackRequest(
    val command: Command.CallBack,
    val now: ZonedDateTime,
    val callsAllowed: Boolean = true,
    /** The contact called by a name saved for this person. */
    val remembered: ContactReference? = null,
    val target: CallBackTarget? = null,
    val placed: Boolean = false,
) {
    override fun toString() = "CallBackRequest"
}

/** The very number that called, and how OFFKA calls its owner while saying it aloud. */
data class CallBackTarget(val number: String, val caller: String) {
    override fun toString() = "CallBackTarget"
}

/** What OFFKA tells about the newest call to call back. Printing it reveals nothing. */
data class CallBackNews(
    /** The kind of the newest call, always missed or rejected. */
    val kind: CallLogKind,
    val count: Int,
    val latest: Instant,
    val now: ZonedDateTime,
    val caller: String,
) {
    override fun toString() = "CallBackNews"
}

/** What OFFKA has to know before it calls back. */
sealed interface CallBackQuestion : Question {
    data class Confirm(val news: CallBackNews) : CallBackQuestion {
        override fun toString() = "ConfirmCallBack"
    }
}

internal val CallBackQuestion.text: String
    get() = when (this) {
        is CallBackQuestion.Confirm -> "${news.newsText} Oddzwonić?"
    }

/** "Nieodebrane od: Karola, dziś o 14:20." also with a count and for rejected calls. */
internal val CallBackNews.newsText: String
    get() {
        val at = callBackTime(latest, now)
        return when {
            count > 1 -> {
                val kind = if (kind == CallLogKind.REJECTED) "Odrzucone" else "Nieodebrane"
                "$kind $count razy, ostatnio $at, od: $caller."
            }
            kind == CallLogKind.REJECTED -> "Odrzucone od: $caller, $at."
            else -> "Nieodebrane od: $caller, $at."
        }
    }

internal fun hiddenCallBackText(latest: Instant, now: ZonedDateTime): String =
    "Dzwonił ktoś z ukrytego numeru, ${callBackTime(latest, now)}. Nie da się oddzwonić."

/** "dziś o 14:20", "wczoraj o 14:20" or "w piątek 25 grudnia o 14:20". */
private fun callBackTime(latest: Instant, now: ZonedDateTime): String {
    val local = latest.atZone(now.zone)
    val day = local.toLocalDate()
    val today = now.toLocalDate()
    val dayText = when (day) {
        today -> "dziś"
        today.minusDays(1) -> "wczoraj"
        else -> day.textAfterIn(today).replaceFirstChar(Char::lowercase)
    }
    return "$dayText o ${local.toLocalTime().hourText}"
}
