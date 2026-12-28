package uk.nathanwhite.betasapiens.security

import android.content.Context
import android.util.Base64
import java.security.SecureRandom

/** Persists only an AES-GCM envelope; the SQLCipher passphrase is recoverable solely through Android Keystore. */
class EncryptedDatabaseKeyStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("betasapiens_database_key", Context.MODE_PRIVATE)
    private val cipher: SecretCipher = KeystoreAesGcmCipher("betasapiens.database.v1")

    @Synchronized
    fun passphrase(): ByteArray {
        val encrypted = preferences.getString(KEY, null)
        val encoded = if (encrypted == null) {
            val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
            val created = Base64.encodeToString(bytes, Base64.NO_WRAP)
            check(preferences.edit().putString(KEY, blockingKeystoreRetry { cipher.encrypt(created) }).commit())
            created
        } else blockingKeystoreRetry { cipher.decrypt(encrypted) }
        return Base64.decode(encoded, Base64.NO_WRAP)
    }

    @Synchronized
    fun reset() {
        preferences.edit().remove(KEY).commit()
    }

    private companion object { const val KEY = "encrypted_sqlcipher_passphrase" }
}
