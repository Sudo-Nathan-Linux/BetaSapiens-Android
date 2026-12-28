package uk.nathanwhite.betasapiens.ui

import kotlinx.coroutines.CancellationException

/** Result of reading what the student typed as a general-average goal. */
sealed interface GoalInput {
    data class Valid(val value: Double) : GoalInput
    data class Invalid(val message: String) : GoalInput
}

/** What the objective screen tells the student after pressing "Enregistrer". */
sealed interface GoalFeedback {
    data object Saving : GoalFeedback
    /** Only emitted after the Room write returned. */
    data class Saved(val target: Double) : GoalFeedback
    data class Invalid(val message: String) : GoalFeedback
    data class Failed(val message: String) : GoalFeedback
}

/**
 * French-style decimal input on the /20 scale: "15", "15,5", "15.5" and "15,25" are accepted;
 * empty, non-numeric, NaN/Infinity, exponent forms, inner spaces, more than two decimals and
 * anything outside 0–20 are refused with a reason. Nothing is ever clamped or rewritten silently;
 * only surrounding blanks (including the French non-breaking spaces) are ignored.
 */
object GoalInputParser {
    private val NUMBER = Regex("^[+-]?\\d{1,3}(?:[.,]\\d+)?$")
    private const val FORMAT = "Format attendu : un nombre comme 14 ou 15,5."

    private fun isBlankChar(c: Char) = c.isWhitespace() || c == ' ' || c == ' ' || c == ' '

    fun parse(raw: String): GoalInput {
        val text = raw.trim(::isBlankChar)
        if (text.isEmpty()) return GoalInput.Invalid("Saisis un objectif entre 0 et 20.")
        if (!NUMBER.matches(text)) return GoalInput.Invalid(FORMAT)
        val separator = text.indexOfFirst { it == ',' || it == '.' }
        if (separator >= 0 && text.length - separator - 1 > 2) return GoalInput.Invalid("Deux décimales au maximum.")
        val value = text.replace(',', '.').toDoubleOrNull()
        if (value == null || !value.isFinite()) return GoalInput.Invalid(FORMAT)
        if (value < 0.0 || value > 20.0) return GoalInput.Invalid("L’objectif doit être compris entre 0 et 20.")
        return GoalInput.Valid(value)
    }

    /** Display form of a stored goal, French decimal comma, no trailing zeros. */
    fun format(value: Double): String = schoolNumber(value)
}

object GoalHydration {
    /** The user's draft wins while they edit; otherwise the value read back from Room. */
    fun text(draft: String?, stored: StoredGoal): String? =
        draft ?: (stored as? StoredGoal.Loaded)?.target?.takeIf(Double::isFinite)?.let(GoalInputParser::format)
}

object GoalSaver {
    suspend fun save(input: String, persist: suspend (Double) -> Unit): GoalFeedback = when (val parsed = GoalInputParser.parse(input)) {
        is GoalInput.Invalid -> GoalFeedback.Invalid(parsed.message)
        is GoalInput.Valid -> try {
            persist(parsed.value)
            GoalFeedback.Saved(parsed.value)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            GoalFeedback.Failed("L’objectif n’a pas pu être enregistré. Réessaie.")
        }
    }

    fun message(feedback: GoalFeedback): String = when (feedback) {
        GoalFeedback.Saving -> "Enregistrement…"
        is GoalFeedback.Saved -> "Objectif enregistré : ${GoalInputParser.format(feedback.target)} / 20"
        is GoalFeedback.Invalid -> feedback.message
        is GoalFeedback.Failed -> feedback.message
    }
}
