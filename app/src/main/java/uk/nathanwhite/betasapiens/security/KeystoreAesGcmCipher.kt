package uk.nathanwhite.betasapiens.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(plainText: String): String
    fun decrypt(envelope: String): String
}

/** AES-256-GCM envelope backed by a non-exportable Android Keystore key. */
class KeystoreAesGcmCipher(
    private val alias: String = "betasapiens.preferences.v1"
) : SecretCipher {
    override fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, synchronized(KEY_CREATION) { existingKey() ?: createKey() })
        val ciphertext = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return "v1.${encode(cipher.iv)}.${encode(ciphertext)}"
    }

    override fun decrypt(envelope: String): String {
        val parts = envelope.split('.')
        require(parts.size == 3 && parts[0] == "v1") { "Unsupported encrypted value" }
        val iv = decode(parts[1])
        require(iv.size == IV_BYTES) { "Invalid encrypted value" }
        // Never create a key here: it would take the alias of the one that protects this value and
        // turn a passing Keystore failure into a definitive loss.
        val key = existingKey() ?: throw MissingSecretKeyException()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(decode(parts[2])), StandardCharsets.UTF_8)
    }

    private fun existingKey(): SecretKey? =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.getKey(alias, null) as? SecretKey

    private fun createKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)

    private companion object {
        /** Two first writes must not each create a key: the second would orphan the first value. */
        val KEY_CREATION = Any()
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}
