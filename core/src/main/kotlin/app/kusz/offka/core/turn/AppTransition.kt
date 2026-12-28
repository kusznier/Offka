package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.Topic
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.normalize
import app.kusz.offka.core.interpret.spokenChoice
import app.kusz.offka.core.interpret.withoutYes
import app.kusz.offka.core.names.meantBy
import app.kusz.offka.core.names.recall
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.OpeningResult
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.resolve.Resolution
import app.kusz.offka.core.resolve.certain
import app.kusz.offka.core.resolve.resolveApp

// The part of [transition] that opens an app, from the Command until the app has been opened.

/** What OFFKA has to know before it opens an app. Apps of one name count as one until only they are left. */
sealed interface AppQuestion : Question {
    /** Apps of two or three names, all of which are named. */
    data class WhichApp(val options: List<App>) : AppQuestion

    /** Only this name is similar to the spoken one. All [options] have it. */
    data class IsItApp(val options: List<App>) : AppQuestion

    /** All [options] have one name, so that only their positions tell them apart. */
    data class WhichNamesake(val options: List<App>) : AppQuestion

    /** Apps of too many names to name them. */
    data class WhichOfManyApps(val options: List<App>) : AppQuestion
}

/** A spoken name that is only similar to that of an app. Printing it reveals nothing. */
data class SimilarAppName(val name: String) {
    override fun toString() = "SimilarAppName"
}

internal val AppQuestion.text: String
    get() = when (this) {
        is AppQuestion.WhichApp -> "Którą aplikację: ${alternatives(namesakes(options).map { it.first().name })}?"
        is AppQuestion.IsItApp -> "Czy chodzi o aplikację ${options.first().name}?"
        is AppQuestion.WhichNamesake -> {
            val count = options.size
            val apps = if (isFew(count)) "Są $count aplikacje" else "Jest $count aplikacji"
            // Of more than three only the first ones can be chosen, because no answer means a later one.
            val positions = alternatives(listOf("pierwsza", "druga", "trzecia").take(count))
            "$apps ${options.first().name}. ${positions.replaceFirstChar(Char::uppercase)}?"
        }
        is AppQuestion.WhichOfManyApps ->
            "${fitting(options.size, few = "aplikacje", many = "aplikacji")}. Powiedz pełną nazwę."
    }

/** The apps by their names, in the order in which the names come. */
private fun namesakes(apps: List<App>): List<List<App>> = apps.groupBy { normalize(it.name) }.values.toList()

/** On a locked phone nothing is asked either, which would tell anyone what is installed. */
internal fun searchApps(state: TurnState.InSession, event: AdapterEvent.AppsRead): Transition {
    if (event.needsUnlock) return say(state, Answer.NeedsUnlock, state.heard)
    val apps = event.apps ?: return say(state, Answer.OpeningFailed(FailureReason.APPS_UNREADABLE), state.heard)
    // AARE is told nothing but the name, so in the car namesakes are one.
    fun distinct(apps: List<App>) = if (state.inCar) namesakes(apps).map { it.first() } else apps
    val own = event.names?.recall(event.command).orEmpty()
    val found = if (own.isEmpty()) {
        resolveApp(event.command.name, distinct(apps), event.command.nameWithMi, nameOf = App::name)
    } else {
        // The user's own name means its app and no other, even if that is no longer installed.
        certain(distinct(own.mapNotNull(apps::meantBy).distinct())) ?: Resolution.None
    }
    // The phrase may be a name of the user's that could not be read, or one whose app is gone.
    val unsure = event.names == null || own.any { apps.meantBy(it) == null }
    if (unsure) {
        val asked = if (found is Resolution.Unique) Resolution.Ambiguous(listOf(found.option), similar = true) else found
        val missing =
            if (event.names == null) Answer.OpeningFailed(FailureReason.APPS_UNREADABLE) else Answer.NoSuchApp
        return follow(state.copy(similarAppName = null), asked) ?: say(state, missing, state.heard)
    }
    val asking = state.copy(similarAppName = nameToLearn(state, event.command, apps, found))
    return follow(asking, found) ?: say(state, Answer.NoSuchApp, state.heard)
}

/** What to remember of [command] if the user says yes to the one name that was [found] to be similar. */
private fun nameToLearn(
    state: TurnState.InSession,
    command: Command.OpenApp,
    apps: List<App>,
    found: Resolution<App>,
): SimilarAppName? {
    if (found !is Resolution.Ambiguous || !found.similar || state.heard?.cutOff == true) return null
    val app = namesakes(found.options).singleOrNull()?.first() ?: return null
    // In the car nobody is asked which of the namesakes is meant.
    if (state.inCar && apps.count { normalize(it.name) == normalize(app.name) } > 1) return null
    // "Mi" is kept only if the app was found with it.
    val withMi = command.nameWithMi?.takeIf {
        val without = resolveApp(command.name, apps, nameOf = App::name)
        without !is Resolution.Ambiguous || app !in without.options
    }
    return SimilarAppName(withMi ?: command.name)
}

/**
 * [heard] is the answer to [question], which [open] holds. With [needsUnlock] the phone has been locked since, and
 * then nothing more is asked.
 */
internal fun answerAppQuestion(
    state: TurnState.InSession,
    open: OpenQuestion,
    question: AppQuestion,
    heard: RecognitionResult.Recognized,
    needsUnlock: Boolean,
): Transition {
    val phrase = heard.text
    val answered = state.copy(heard = heard)
    if (isRefusal(phrase)) return say(answered, Answer.NotOpening, heard)
    if (needsUnlock) return say(answered, Answer.NeedsUnlock, heard)
    val next = when (question) {
        is AppQuestion.IsItApp -> {
            // Its own name is as good as a yes, a merely similar one is not.
            val named = choose(withoutYes(phrase), question.options, App::name)
            if (isConsent(phrase, Topic.APP) || named.isCertain) openOne(answered, question.options) else null
        }
        is AppQuestion.WhichApp -> {
            val options = namesakes(question.options)
            when (val chosen = pick(phrase, Topic.APP, options, choose(phrase, options) { it.first().name })) {
                is Resolution.Unique -> openOne(answered, chosen.option)
                is Resolution.Ambiguous -> ask(answered, AppQuestion.WhichApp(chosen.options.flatten()))
                Resolution.None -> null
            }
        }
        is AppQuestion.WhichNamesake ->
            when (val chosen = pick(phrase, Topic.APP, question.options, Resolution.None)) {
                is Resolution.Unique -> open(answered, chosen.option)
                else -> null
            }
        is AppQuestion.WhichOfManyApps ->
            // An answer that tells nothing new would be asked about forever.
            follow(answered, choose(phrase, question.options, App::name))?.takeIf { it.state.openQuestion != question }
    }
    return next ?: askAgain(answered, open, heard)
}

internal fun appOpened(state: TurnState.InSession, event: AdapterEvent.OpeningEnded): Transition {
    val said = sayOpened(state, event)
    val opened = when (val result = event.result) {
        is OpeningResult.Opened -> result.isOf(event.app)
        // Nothing speaks against the user's yes.
        OpeningResult.OpenedUnknown -> true
        OpeningResult.NeedsUnlock, is OpeningResult.Failed -> false
    }
    // Without a yes no app is opened after such a name.
    val learned = state.similarAppName?.takeIf { opened } ?: return said
    return said.copy(effects = said.effects + TurnEffect.RememberAppName(AppName(learned.name, event.app.id)))
}

private fun OpeningResult.Opened.isOf(app: App) = normalize(name.trim()) == normalize(app.name.trim())

private fun sayOpened(state: TurnState.InSession, event: AdapterEvent.OpeningEnded): Transition {
    val name = event.app.name
    return when (val result = event.result) {
        is OpeningResult.Opened -> say(
            state.copy(appOpened = true),
            if (result.isOf(event.app)) Answer.OpeningApp(name) else Answer.OtherAppOpened(result.name),
            state.heard,
        )
        OpeningResult.OpenedUnknown -> say(state.copy(appOpened = true), Answer.UnknownAppOpened, state.heard)
        OpeningResult.NeedsUnlock -> say(state, Answer.NeedsUnlock, state.heard)
        is OpeningResult.Failed -> say(
            state,
            if (result.reason == FailureReason.NOT_IN_CAR) Answer.AppNotInCar(name) else Answer.OpeningFailed(result.reason),
            state.heard,
        )
    }
}

/** What follows from the apps [found]. Null if there are none, or too many that are merely similar. */
private fun follow(state: TurnState.InSession, found: Resolution<App>): Transition? = when (found) {
    is Resolution.Unique -> open(state, found.option)
    is Resolution.Ambiguous -> questionAbout(
        Resolution.Ambiguous(namesakes(found.options), found.similar),
        isIt = AppQuestion::IsItApp,
        which = { if (it.size == 1) AppQuestion.WhichNamesake(it.single()) else AppQuestion.WhichApp(it.flatten()) },
        whichOfMany = { AppQuestion.WhichOfManyApps(it.flatten()) },
    )?.let { ask(state, it) }
    Resolution.None -> null
}

/** The one of [options] that the answer [phrase] names. */
private fun <T> choose(phrase: String, options: List<T>, nameOf: (T) -> String): Resolution<T> =
    spokenChoice(phrase, Topic.APP).let { resolveApp(it.name, options, it.nameWithMi, nameOf = nameOf) }

private val Resolution<*>.isCertain
    get() = this is Resolution.Unique || (this is Resolution.Ambiguous && !similar)

/** Opens the app of a chosen name, or asks which one if several have it. */
private fun openOne(state: TurnState.InSession, namesakes: List<App>): Transition =
    namesakes.singleOrNull()?.let { open(state, it) } ?: ask(state, AppQuestion.WhichNamesake(namesakes))

/** As with navigation, AARE can open the app before it answers. */
private fun open(state: TurnState.InSession, app: App) = Transition(
    state.copy(
        phase = Phase.ACTING,
        // A question that has been answered.
        answer = null,
        question = null,
        appOpened = state.appOpened || state.inCar,
    ),
    listOf(TurnEffect.OpenApp(state.id, app, state.inCar)),
)

internal val TurnState.openQuestion get() = (this as? TurnState.InSession)?.question?.question
