package uk.nathanwhite.betasapiens.security

import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import uk.nathanwhite.betasapiens.data.preferences.AppPreferencesStore
import uk.nathanwhite.betasapiens.data.preferences.SessionRecord
import uk.nathanwhite.betasapiens.data.remote.AccountState
import uk.nathanwhite.betasapiens.data.remote.CredentialVault
import uk.nathanwhite.betasapiens.data.remote.SavedCredentials
import uk.nathanwhite.betasapiens.data.remote.SessionCodec
import uk.nathanwhite.betasapiens.data.remote.SessionStamp
import uk.nathanwhite.betasapiens.data.remote.SessionVault
import uk.nathanwhite.betasapiens.data.remote.StoredSession
import uk.nathanwhite.betasapiens.data.remote.VaultState

/**
 * Direct ÉcoleDirecte session, AES-GCM encrypted with its own Android Keystore alias. Epoch and
 * sequence stay in clear so that [swapIf] is a single atomic DataStore transaction.
 */
internal class DataStoreSessionVault(
    private val preferences: AppPreferencesStore,
    private val cipher: SecretCipher = KeystoreAesGcmCipher(ALIAS),
) : SessionVault {
    override suspend fun read(): StoredSession? = (inspect() as? VaultState.Present)?.stored

    /** A record that cannot be decrypted is reported as such: it is not the absence of a session. */
    override suspend fun inspect(): VaultState {
        val record = preferences.schoolSessionRecord() ?: return VaultState.Empty
        val stamp = SessionStamp(record.epoch, record.seq)
        val json = try {
            withKeystoreRetry { cipher.decrypt(record.encrypted) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return VaultState.Unreadable(stamp, permanent = KeystoreFailure.isPermanent(error))
        }
        val stored = SessionCodec.decode(json, stamp) ?: return VaultState.Unreadable(stamp, permanent = true)
        return VaultState.Present(stored)
    }

    override suspend fun stamp(): SessionStamp? = preferences.schoolSessionRecord()?.let { SessionStamp(it.epoch, it.seq) }

    override suspend fun swapIf(expected: SessionStamp, next: StoredSession?): Boolean =
        preferences.swapSchoolSession(expected.epoch, expected.seq, next?.let { record(it) })

    override suspend fun replace(next: StoredSession?) = preferences.replaceSchoolSession(next?.let { record(it) })

    private suspend fun record(stored: StoredSession): SessionRecord {
        val json = SessionCodec.encode(stored)
        return SessionRecord(stored.stamp.epoch, stored.stamp.seq, withKeystoreRetry { cipher.encrypt(json) })
    }

    companion object { const val ALIAS = "betasapiens.school.session.v1" }
}

/**
 * Identifiers kept only on explicit, informed opt-in after a successful sign-in. Encrypted with a
 * dedicated Keystore alias, excluded from backup and device transfer by the manifest rules. They
 * only pre-fill the form when the user asks: no renewal ever reads them.
 */
internal class KeystoreCredentialVault(
    private val preferences: AppPreferencesStore,
    private val cipher: SecretCipher = KeystoreAesGcmCipher(ALIAS),
) : CredentialVault {
    override suspend fun save(identifier: String, password: CharArray) {
        val json = JSONObject().put("identifier", identifier.trim()).put("password", String(password)).toString()
        preferences.setEncryptedSchoolCredentials(withKeystoreRetry { cipher.encrypt(json) })
    }

    override suspend fun load(): SavedCredentials? {
        val envelope = preferences.encryptedSchoolCredentials() ?: return null
        return try {
            val json = JSONObject(withKeystoreRetry { cipher.decrypt(envelope) })
            SavedCredentials(json.getString("identifier"), json.getString("password").toCharArray())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) { null }
    }

    override suspend fun forget() = preferences.setEncryptedSchoolCredentials(null)

    companion object { const val ALIAS = "betasapiens.school.credentials.v1" }
}

internal class PreferencesAccountState(private val preferences: AppPreferencesStore) : AccountState {
    override suspend fun fence(): String? = preferences.accountFence()
    override suspend fun deviceId(): String = preferences.deviceId()
    override suspend fun completeLogin(at: Long, secondFactor: Boolean, fence: String) =
        preferences.completeDirectLogin(at, secondFactor, fence)
}
