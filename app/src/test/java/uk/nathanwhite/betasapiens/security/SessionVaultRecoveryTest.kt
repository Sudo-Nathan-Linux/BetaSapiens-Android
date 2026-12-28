package uk.nathanwhite.betasapiens.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.security.ProviderException
import java.util.Base64
import javax.crypto.AEADBadTagException
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.preferences.AppPreferencesStore
import uk.nathanwhite.betasapiens.data.remote.ApiException
import uk.nathanwhite.betasapiens.data.remote.DirectSession
import uk.nathanwhite.betasapiens.data.remote.EcoleDirecteSessionClient
import uk.nathanwhite.betasapiens.data.remote.EdTransport
import uk.nathanwhite.betasapiens.data.remote.RememberedDevice
import uk.nathanwhite.betasapiens.data.remote.SessionNotice
import uk.nathanwhite.betasapiens.data.remote.SessionStamp
import uk.nathanwhite.betasapiens.data.remote.StoredSession
import uk.nathanwhite.betasapiens.data.remote.VaultState

/**
 * Root cause: any Keystore error while reading the session was reported as "no session", so a
 * passing hiccup at launch asked for the password although the session was intact on disk.
 */
class SessionVaultRecoveryTest {
    /** Reversible stand-in for Android Keystore; each queued error is thrown once. */
    private class ScriptedCipher : SecretCipher {
        val decryptErrors = ArrayDeque<Exception>()
        val encryptErrors = ArrayDeque<Exception>()

        override fun encrypt(plainText: String): String {
            encryptErrors.removeFirstOrNull()?.let { throw it }
            return "v1." + Base64.getUrlEncoder().encodeToString(plainText.toByteArray())
        }

        override fun decrypt(envelope: String): String {
            decryptErrors.removeFirstOrNull()?.let { throw it }
            return String(Base64.getUrlDecoder().decode(envelope.removePrefix("v1.")))
        }
    }

    private val cipher = ScriptedCipher()
    private val stamp = SessionStamp("epoch-1", 3)
    private val session = StoredSession(
        stamp, DirectSession(4242, "Camille", "token-0001", "", RememberedDevice("camille", "device-1", "access-1")), null,
    )

    private fun busy() = ProviderException("Keystore operation failed")

    private fun withVault(block: suspend TestScope.(DataStoreSessionVault, AppPreferencesStore) -> Unit) =
        runTest(timeout = 5.minutes) {
            val file = File.createTempFile("betasapiens-vault", ".preferences_pb").also { it.delete() }
            try {
                val preferences = AppPreferencesStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
                val vault = DataStoreSessionVault(preferences, cipher)
                vault.replace(session)
                block(vault, preferences)
            } finally {
                file.delete()
            }
        }

    @Test fun `a passing Keystore error at launch is not a sign-out`() = withVault { vault, _ ->
        repeat(2) { cipher.decryptErrors += busy() }
        assertEquals("token-0001", vault.read()?.session?.xToken)
    }

    @Test fun `a Keystore that stays busy leaves the session in place and usable later`() = withVault { vault, preferences ->
        repeat(20) { cipher.decryptErrors += busy() }
        val state = vault.inspect()
        assertTrue(state is VaultState.Unreadable && !state.permanent)
        assertTrue("startup keeps the session route", state.usable)
        assertNotNull("nothing is erased", preferences.schoolSessionRecord())
        cipher.decryptErrors.clear()
        assertEquals("token-0001", vault.read()?.session?.xToken)
    }

    @Test fun `a busy Keystore is a temporary problem for a sync, without any request`() = withVault { vault, _ ->
        repeat(20) { cipher.decryptErrors += busy() }
        val client = EcoleDirecteSessionClient(EdTransport { error("no request without a readable session") }, vault)
        val error = runCatching { client.grades() }.exceptionOrNull() as ApiException
        assertFalse(error.sessionRejected)
        assertTrue(error.retryable)
        assertEquals(SessionNotice.STORE_BUSY, error.message)
    }

    @Test fun `a lost key asks for a reconnection but still erases nothing by itself`() = withVault { vault, preferences ->
        cipher.decryptErrors += AEADBadTagException("Tag mismatch!")
        val state = vault.inspect()
        assertTrue(state is VaultState.Unreadable && state.permanent)
        assertFalse(state.usable)
        assertNotNull(preferences.schoolSessionRecord())

        repeat(20) { cipher.decryptErrors += MissingSecretKeyException() }
        val client = EcoleDirecteSessionClient(EdTransport { error("no request without a readable session") }, vault)
        val error = runCatching { client.grades() }.exceptionOrNull() as ApiException
        assertTrue(error.sessionRejected)
        assertEquals(SessionNotice.KEY_LOST, error.message)
    }

    @Test fun `a rotation is written despite a passing Keystore error`() = withVault { vault, _ ->
        cipher.encryptErrors += busy()
        val next = StoredSession(stamp.next(), session.session.rotated("token-0002", ""), null)
        assertTrue(vault.swapIf(stamp, next))
        assertEquals("token-0002", vault.read()?.session?.xToken)
    }

    @Test fun `the stamp is known without decrypting anything`() = withVault { vault, _ ->
        repeat(20) { cipher.decryptErrors += busy() }
        assertEquals(stamp, vault.stamp())
        assertEquals("no Keystore call was spent", 20, cipher.decryptErrors.size)
        vault.replace(null)
        assertNull(vault.stamp())
        assertTrue(vault.inspect() is VaultState.Empty)
    }

    @Test fun `only definitive failures are treated as a lost key`() {
        assertFalse(KeystoreFailure.isPermanent(busy()))
        assertFalse(KeystoreFailure.isPermanent(RuntimeException("system error", busy())))
        assertTrue(KeystoreFailure.isPermanent(AEADBadTagException()))
        assertTrue(KeystoreFailure.isPermanent(RuntimeException(AEADBadTagException())))
        assertTrue(KeystoreFailure.isPermanent(MissingSecretKeyException()))
        assertTrue("an absent key may only be a slow Keystore: look again first", KeystoreFailure.isRetryable(MissingSecretKeyException()))
        assertFalse(KeystoreFailure.isRetryable(AEADBadTagException()))
    }
}
