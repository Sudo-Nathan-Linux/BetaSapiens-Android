package uk.nathanwhite.betasapiens.data.local

/**
 * Restricts destructive cache recovery to failures that prove the local encrypted cache is
 * unreadable for good. Merely mentioning the Keystore is not a proof: goals, homework tracking,
 * notes and scenarios exist nowhere else, so a temporary failure must leave the file alone.
 */
object DatabaseRecoveryPolicy {
    private val recoverableMarkers = listOf(
        "file is not a database",
        "file is encrypted",
        "key was invalidated",
        "keypermanentlyinvalidated",
        "mac check failed",
        "aeadbadtagexception",
        "tag mismatch",
        "signature/mac verification failed",
        "unsupported encrypted value",
        "invalid encrypted value",
    )

    fun shouldRecreate(message: String?): Boolean {
        val normalized = message.orEmpty().lowercase()
        return recoverableMarkers.any(normalized::contains)
    }
}
