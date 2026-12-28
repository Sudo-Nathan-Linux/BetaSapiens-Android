package uk.nathanwhite.betasapiens.domain

data class HomeworkTrackingState(val status: HomeworkStatus, val progress: Int)

/** How the personal steps of a homework drive its progress, without ever deciding it is finished. */
object HomeworkTracking {
    /**
     * State after a step was added, ticked or removed. Finishing every step is not finishing the
     * homework: only the student marks it as done, so progress stops at 99 % until then. Work
     * already done or ignored keeps its state.
     */
    fun afterSteps(status: HomeworkStatus, completed: Int, total: Int): HomeworkTrackingState = when {
        status == HomeworkStatus.DONE -> HomeworkTrackingState(status, 100)
        status == HomeworkStatus.IGNORED -> HomeworkTrackingState(status, 0)
        total <= 0 || completed <= 0 -> HomeworkTrackingState(status, 0)
        else -> HomeworkTrackingState(HomeworkStatus.STARTED, (completed.coerceAtMost(total) * 100 / total).coerceIn(1, 99))
    }

    const val MAX_STEP_CHARS = 120
    const val MAX_NOTES_CHARS = 4_000

    /** Trimmed step title, or null when there is nothing to add. */
    fun stepTitle(input: String): String? = input.trim().take(MAX_STEP_CHARS).ifBlank { null }
}
