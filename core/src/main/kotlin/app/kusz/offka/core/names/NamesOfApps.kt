package app.kusz.offka.core.names

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.interpret
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.resolve.allForms
import app.kusz.offka.core.resolve.fitsEach
import app.kusz.offka.core.resolve.nameWords
import app.kusz.offka.core.resolve.spellings

/**
 * The names that [command] says in full, also in another form. Usually one, but "Franka" can mean both "Franek" and
 * "Frank".
 */
internal fun List<AppName>.recall(command: Command.OpenApp): List<AppName> =
    command.nameWithMi?.let(::sameAs).orEmpty().ifEmpty { sameAs(command.name) }

/** Those that cannot be told from [name] when they are said. */
internal fun List<AppName>.sameAs(name: String): List<AppName> = filter { isSameName(it.name, name) }

/** With [new] instead of an earlier one of the same name. */
internal fun List<AppName>.replace(new: AppName): List<AppName> = this - sameAs(new.name).toSet() + new

/** With [new], unless there is such a name by now: only the user replaces one. */
internal fun List<AppName>.learn(new: AppName): List<AppName> = if (sameAs(new.name).isEmpty()) this + new else this

/** The app that [name] means. Null if it is not installed. */
internal fun List<App>.meantBy(name: AppName): App? = find { it.id == name.appId }
    // An update can change what Android starts. Then the app is the only one of its package.
    ?: filter { it.packageName == name.packageName }.singleOrNull()

internal val App.packageName get() = id.substringBefore('/')

internal val AppName.packageName get() = appId.substringBefore('/')

/**
 * What the Command that opens an app will take for the name if [typed] is said after its verb: without "aplikacja" or
 * "proszę". Null if nothing is left.
 */
internal fun spokenAppName(typed: String): String? =
    (interpret("Otwórz ${typed.trim()}") as? Command.OpenApp)?.let { it.nameWithMi ?: it.name }

/** Either can be inflected, because a name learned by voice is kept as it was said: "książkę". */
private fun isSameName(a: String, b: String): Boolean {
    val others = spellings(nameWords(b))
    return spellings(nameWords(a)).any { words ->
        others.any { other ->
            words.size == other.size && fitsEach(words, other) { x, y -> x in allForms(y) || y in allForms(x) }
        }
    }
}
