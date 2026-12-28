package uk.nathanwhite.betasapiens.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseRecoveryPolicyTest {
    @Test
    fun `only encrypted cache failures permit recreation`() {
        assertTrue(DatabaseRecoveryPolicy.shouldRecreate("file is not a database"))
        assertTrue(DatabaseRecoveryPolicy.shouldRecreate("android keystore key was invalidated"))
        assertTrue(DatabaseRecoveryPolicy.shouldRecreate("file is encrypted or is not a database"))
        assertTrue(DatabaseRecoveryPolicy.shouldRecreate("javax.crypto.AEADBadTagException: Tag mismatch!"))
        assertTrue(DatabaseRecoveryPolicy.shouldRecreate("Signature/MAC verification failed"))
        assertTrue(DatabaseRecoveryPolicy.shouldRecreate("Unsupported encrypted value"))
        assertFalse(DatabaseRecoveryPolicy.shouldRecreate("Room cannot verify the data integrity"))
        assertFalse(DatabaseRecoveryPolicy.shouldRecreate("no such table: grades"))
    }

    /** Goals, homework tracking, notes and scenarios exist nowhere else: a busy Keystore must not erase them. */
    @Test
    fun `a temporary Keystore error never erases the database`() {
        assertFalse(DatabaseRecoveryPolicy.shouldRecreate("java.security.ProviderException: Keystore operation failed"))
        assertFalse(DatabaseRecoveryPolicy.shouldRecreate("android.security.KeyStoreException: System error (internal Keystore code: 4)"))
        assertFalse(DatabaseRecoveryPolicy.shouldRecreate("android.security.keystore.UserNotAuthenticatedException: User not authenticated"))
        assertTrue(
            "a key that is really gone still allows a fresh cache",
            DatabaseRecoveryPolicy.shouldRecreate("android.security.keystore.KeyPermanentlyInvalidatedException: "),
        )
    }
}
