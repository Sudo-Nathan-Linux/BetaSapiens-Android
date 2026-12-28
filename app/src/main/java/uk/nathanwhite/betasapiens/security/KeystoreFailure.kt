package uk.nathanwhite.betasapiens.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The Keystore entry protecting a value is absent. A new key could never decrypt it. */
class MissingSecretKeyException : GeneralSecurityException("Keystore key was invalidated or removed")

/**
 * Tells a busy Android Keystore from a lost key. The Keystore is a separate system service that can
 * fail for a moment (after boot, under load, right after an update); only a definitive error may
 * lead the user to sign in again, and none of them erases anything here.
 */
internal object KeystoreFailure {
    private fun chain(error: Throwable): Sequence<Throwable> = generateSequence(error) { it.cause }.take(8)

    private fun isDefinitive(error: Throwable) = chain(error).any {
        it is AEADBadTagException || it is KeyPermanentlyInvalidatedException || it is IllegalArgumentException
    }

    /** Older Android versions also report an unreachable Keystore as an absent key, hence one more look. */
    fun isRetryable(error: Throwable): Boolean = !isDefinitive(error)

    fun isPermanent(error: Throwable): Boolean = isDefinitive(error) || chain(error).any { it is MissingSecretKeyException }
}

private val RETRY_DELAYS_MS = longArrayOf(60L, 250L, 800L)

/** Runs a Keystore operation off the main thread, retrying a passing failure about one second in total. */
internal suspend fun <T> withKeystoreRetry(block: () -> T): T {
    for (wait in RETRY_DELAYS_MS) {
        try {
            return withContext(Dispatchers.Default) { block() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!KeystoreFailure.isRetryable(error)) throw error
        }
        delay(wait)
    }
    return withContext(Dispatchers.Default) { block() }
}

/** Same policy for the database passphrase, which Room needs synchronously. Never on the main thread. */
internal fun <T> blockingKeystoreRetry(block: () -> T): T {
    for (wait in RETRY_DELAYS_MS) {
        try {
            return block()
        } catch (error: Exception) {
            if (!KeystoreFailure.isRetryable(error)) throw error
        }
        Thread.sleep(wait)
    }
    return block()
}
