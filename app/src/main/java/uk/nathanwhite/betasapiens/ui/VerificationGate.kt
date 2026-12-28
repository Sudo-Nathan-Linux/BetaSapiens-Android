package uk.nathanwhite.betasapiens.ui

/**
 * One verification, one submission. The answer leaves on the tap itself, so the lock is taken here,
 * synchronously, before any coroutine or recomposition: a double tap or a callback kept from an
 * earlier verification finds it closed. It holds the verification id, never the answer.
 */
internal class VerificationGate {
    private var submittedId: String? = null

    /** The state to show while the answer travels, or null when nothing may be sent. */
    @Synchronized
    fun submit(state: AuthUiState, challengeId: String, index: Int): AuthUiState.Challenge? {
        val challenge = state as? AuthUiState.Challenge ?: return null
        if (challenge.id != challengeId || challenge.loading || submittedId == challengeId || index !in challenge.choices.indices) return null
        submittedId = challengeId
        return challenge.copy(submitted = index, error = null)
    }

    /** Only when nothing was sent: the same question may be answered again. */
    @Synchronized
    fun reopen(challenge: AuthUiState.Challenge, error: String): AuthUiState.Challenge {
        if (submittedId == challenge.id) submittedId = null
        return challenge.copy(submitted = null, error = error)
    }
}
