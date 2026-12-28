package app.kusz.offka.core.names

import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.resolve.NameCase
import app.kusz.offka.core.resolve.bases
import app.kusz.offka.core.resolve.fitsEach
import app.kusz.offka.core.resolve.forms
import app.kusz.offka.core.resolve.nameWords

/**
 * The remembered name that [name], said after [preposition], is in full, also in another form. Null if different
 * contacts fit: "do Franka" can mean both Franek and Frank.
 */
internal fun List<RememberedName>.recall(preposition: String?, name: String): RememberedName? =
    filter { it.isSameName(preposition, name) }.distinctBy { it.contact }.singleOrNull()

/** With [new] instead of an earlier contact of the same name. */
internal fun List<RememberedName>.remember(new: RememberedName): List<RememberedName> =
    filterNot { it.isSameName(new.preposition, new.name) } + new

/**
 * Stricter than the search among contacts, because it leads to a call without a question: "do Karola" and "do Karoli"
 * are different people, although "Karola" is a name too. That is why the grammatical forms are compared.
 */
private fun RememberedName.isSameName(otherPreposition: String?, otherName: String): Boolean {
    val case = nameCase(preposition)
    val otherCase = nameCase(otherPreposition)
    val words = nameWords(name)
    val otherWords = nameWords(otherName)
    return words.size == otherWords.size && fitsEach(otherWords, words) { other, word ->
        (case == otherCase && word == other) || bases(word, case).any { other in forms(it, otherCase) }
    }
}

private fun nameCase(preposition: String?) = when (preposition) {
    null -> NameCase.BASE
    "do" -> NameCase.GENITIVE
    else -> NameCase.INSTRUMENTAL
}
