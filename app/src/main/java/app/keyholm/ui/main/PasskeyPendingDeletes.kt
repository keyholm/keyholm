package app.keyholm.ui.main

import androidx.biometric.BiometricPrompt
import app.keyholm.authenticator.AssertionKeyMaterial
import app.keyholm.authenticator.KeyFailure
import app.keyholm.ctap.CredentialId
import app.keyholm.keystore.PasskeyKeyManager
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.store.RecordLifecycle
import app.keyholm.ui.common.ErrorMessages
import arrow.core.getOrElse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow

class PasskeyPendingDeletes(
    private val repo: PasskeyRepository,
    dispatcher: CoroutineDispatcher,
) : PendingDeleteStore<CredentialId, PasskeyRecord> {
    private val keyManager = PasskeyKeyManager()
    private val keys = AssertionKeyMaterial(repo, dispatcher)

    override val records: Flow<List<PasskeyRecord>> = repo.passkeys

    override fun id(record: PasskeyRecord) = record.credentialId

    override fun lifecycle(record: PasskeyRecord) = record.lifecycle

    override fun withLifecycle(
        record: PasskeyRecord,
        lifecycle: RecordLifecycle,
    ) = record.copy(lifecycle = lifecycle)

    override suspend fun update(record: PasskeyRecord) = repo.update(record)

    override suspend fun delete(id: CredentialId) = repo.delete(id)

    override suspend fun planDelete(record: PasskeyRecord): DeletePlan {
        val allowedAuthenticators =
            keys.authenticatorsFor(record).getOrElse { failure ->
                return when (failure) {
                    KeyFailure.KeyMissing -> DeletePlan.Orphaned
                    else -> DeletePlan.Failed(ErrorMessages.DELETE_KEY_UNAVAILABLE)
                }
            }
        val cryptoObject = keys.signatureFor(record).getOrNull()?.let { BiometricPrompt.CryptoObject(it) }
        return DeletePlan.Confirm(cryptoObject, allowedAuthenticators)
    }

    override fun deleteKeyMaterial(record: PasskeyRecord) = keyManager.deleteKeys(record.credentialId)
}
