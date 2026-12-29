package app.kusz.offka.core.interpret

import app.kusz.offka.core.answer.Conversion
import app.kusz.offka.core.answer.Sum
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenAlarm
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.SpokenDuration
import app.kusz.offka.core.time.SpokenReminderTime
import app.kusz.offka.core.time.SpokenTime
import java.time.Duration

/** What a phrase means. */
sealed interface Interpretation

sealed interface NewMessage : Command {
    val address: SpokenAddress
}

/** Something the Assistant can carry out. Printing it never reveals what was said. */
sealed interface Command : Interpretation {
    data class Navigate(val destination: Destination) : Command

    /** For what is playing, whatever it is. */
    data class Playback(val action: PlaybackAction) : Command

    /** For music by an artist, title or album, in the user's own words. */
    data class PlayMusic(val name: String) : Command {
        override fun toString() = "PlayMusic"
    }

    /** For a contact, in the user's own words: "Zadzwoń do Karoli" gives "do" and "Karoli". */
    data class Call(val preposition: String, val name: String) : Command {
        override fun toString() = "Call"
    }

    /** For the latest missed or rejected call, or for a person named after "oddzwoń do". */
    data class CallBack(val name: String? = null) : Command {
        override fun toString() = "CallBack"
    }

    /** A reply to an active notification. Groups require an explicit name. */
    data class ReadNotifications(val read: Boolean) : Command

    class Reply(val address: SpokenAddress, val group: Boolean) : Command {
        override fun toString() = "Reply"
    }

    /** For a new SMS: "Wyślij SMS do Karoli: będę za 5 minut", "Napisz do Karoli będę później". */
    data class SendSms(override val address: SpokenAddress) : NewMessage {
        override fun toString() = "SendSms"
    }

    data class SendWhatsApp(
        override val address: SpokenAddress,
        /** Without a colon the marker can instead be part of an SMS body. */
        val atMarker: SpokenAddress.Split? = null,
    ) : NewMessage {
        override fun toString() = "SendWhatsApp"
    }

    /**
     * For an app, in the user's own words. [nameWithMi] is there if "mi" came before the name, of which it may be a
     * part: "Otwórz mi Spotify", but also "Otwórz Mi Home".
     */
    data class OpenApp(val name: String, val nameWithMi: String? = null) : Command {
        override fun toString() = "OpenApp"
    }

    /** For a timer. [length] can also be zero or longer than the clock allows. */
    data class SetTimer(val length: Said<Duration>) : Command {
        override fun toString() = "SetTimer"
    }

    /** For an alarm, once or on certain days of the week. */
    data class SetAlarm(val alarm: SpokenAlarm) : Command {
        override fun toString() = "SetAlarm"
    }

    /** For what OFFKA does not do: turning off or removing a timer or an alarm. */
    data object CancelClock : Command

    /** For a new event in the calendar. [name] is in the user's own words, null if none was said. */
    data class AddEvent(
        val name: String?,
        val time: SpokenTime,
        val alert: AlertWish = AlertWish.Usual,
    ) : Command {
        override fun toString() = "AddEvent"
    }

    /** For a reminder. [content] is in the user's own words, null if none was said. */
    data class Remind(val content: String?, val time: SpokenReminderTime) : Command {
        override fun toString() = "Remind"
    }

    /** For what is in the calendar on one day, today if none was said. */
    data class ReadPlan(val days: List<SpokenDay>) : Command {
        override fun toString() = "ReadPlan"
    }

    /** Quick answers from the phone alone. */
    data object AskTime : Command

    data object AskDate : Command

    data class AskWeekday(val day: SpokenDay) : Command {
        override fun toString() = "AskWeekday"
    }

    data object AskBattery : Command

    /** For the kinds of Commands that OFFKA understands. */
    data object Help : Command

    /** For what the noted player plays: its title and artist, or only the artist when [artistOnly]. */
    data class AskPlaying(val artistOnly: Boolean = false) : Command {
        override fun toString() = "AskPlaying"
    }

    /** A sum with two numbers. */
    data class Calculate(val sum: Sum) : Command {
        override fun toString() = "Calculate"
    }

    /** A conversion between two units of one kind. */
    data class Convert(val conversion: Conversion) : Command {
        override fun toString() = "Convert"
    }

    /** Change the music or OFFKA's own voice. */
    data class ChangeVolume(val change: VolumeChange) : Command {
        override fun toString() = "ChangeVolume"
    }

    data class SetFlashlight(val on: Boolean) : Command {
        override fun toString() = "SetFlashlight"
    }

    data class SetDoNotDisturb(val on: Boolean) : Command {
        override fun toString() = "SetDoNotDisturb"
    }
}

/** Kinds alone, for the log, written out so that nothing said or named can get into it. */
internal val Command.kind: String
    get() = when (this) {
        is Command.Navigate -> "Navigate"
        is Command.Playback -> "Playback"
        is Command.PlayMusic -> "PlayMusic"
        is Command.Call -> "Call"
        is Command.CallBack -> "CallBack"
        is Command.ReadNotifications -> "ReadNotifications"
        is Command.Reply -> "Reply"
        is Command.SendSms -> "SendSms"
        is Command.SendWhatsApp -> "SendWhatsApp"
        is Command.OpenApp -> "OpenApp"
        is Command.AddEvent -> "AddEvent"
        is Command.Remind -> "Remind"
        is Command.SetTimer -> "SetTimer"
        is Command.SetAlarm -> "SetAlarm"
        Command.CancelClock -> "CancelClock"
        is Command.ReadPlan -> "ReadPlan"
        Command.AskTime -> "AskTime"
        Command.AskDate -> "AskDate"
        is Command.AskWeekday -> "AskWeekday"
        Command.AskBattery -> "AskBattery"
        Command.Help -> "Help"
        is Command.AskPlaying -> "AskPlaying"
        is Command.Calculate -> "Calculate"
        is Command.Convert -> "Convert"
        is Command.ChangeVolume -> "ChangeVolume"
        is Command.SetFlashlight -> "SetFlashlight"
        is Command.SetDoNotDisturb -> "SetDoNotDisturb"
    }

/** What the user said about the alert of an event. */
sealed interface AlertWish {
    /** Nothing. */
    data object Usual : AlertWish

    /** That there be one, but not when. */
    data object Wanted : AlertWish

    data object Unwanted : AlertWish

    data class Before(val duration: SpokenDuration) : AlertWish
}

data object NotUnderstood : Interpretation

/** Who a message is for and what it says, as said after "do". Printing it reveals nothing. */
sealed interface SpokenAddress {
    /**
     * The name and the text apart, as a colon told them. [text] is as recognized, with a capital first letter, and null
     * if nothing was said.
     */
    data class Split(val name: String, val text: String?) : SpokenAddress {
        override fun toString() = "Split"
    }

    /** The name perhaps followed by the text, without a colon. Only the contacts tell where the name ends. */
    data class Unsplit(val words: String) : SpokenAddress {
        override fun toString() = "Unsplit"
    }
}

sealed interface Destination {
    /** The home saved in OFFKA. */
    data object Home : Destination

    /** A place in the user's own words: "Nawiguj na lotnisko" gives "na" and "lotnisko". */
    data class Place(val preposition: String, val name: String) : Destination {
        override fun toString() = "Place"
    }
}
