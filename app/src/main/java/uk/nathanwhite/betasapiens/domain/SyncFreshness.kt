package uk.nathanwhite.betasapiens.domain

/** Decides whether opening the app deserves a quiet refresh. Pure, so the clock can be simulated. */
object SyncFreshness {
    /** Younger data is shown as is: reopening the app between two courses costs no request. */
    const val MIN_AGE_MS = 60 * 60_000L

    /** After an attempt, successful or not, wait before trying again on our own. */
    const val MIN_RETRY_MS = 15 * 60_000L

    fun shouldRefresh(enabled: Boolean, lastSyncAt: Long?, lastAttemptAt: Long?, now: Long): Boolean {
        if (!enabled) return false
        if (lastAttemptAt != null && now - lastAttemptAt in 0 until MIN_RETRY_MS) return false
        // A clock moved backwards makes the age meaningless: refresh rather than trust it.
        return lastSyncAt == null || now - lastSyncAt !in 0 until MIN_AGE_MS
    }
}
