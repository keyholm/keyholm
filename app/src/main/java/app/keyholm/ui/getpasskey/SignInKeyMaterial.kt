package app.keyholm.ui.getpasskey

import app.keyholm.authenticator.AssertionKeyMaterial
import app.keyholm.authenticator.KeyFailure
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.ui.common.message
import app.keyholm.util.logger
import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import kotlinx.coroutines.CoroutineDispatcher
import java.security.Signature

internal data class KeyAccessFailure(
    val toastMessage: String?,
)

private fun <T> Either<KeyFailure, T>.orKeyAccessFailure(): Either<KeyAccessFailure, T> =
    mapLeft { KeyAccessFailure(it.message(ErrorMessages.SECURITY_ERROR_GET)) }

internal class SignInKeyMaterial(
    private val passkeyRepo: PasskeyRepository,
    dispatcher: CoroutineDispatcher,
) {
    val keys = AssertionKeyMaterial(passkeyRepo, dispatcher)
    private val log = logger()

    suspend fun signFor(record: PasskeyRecord): Either<KeyAccessFailure, Signature> = keys.signatureFor(record).orKeyAccessFailure()

    suspend fun setUpPrf(record: PasskeyRecord): Either<KeyAccessFailure, PasskeyRecord> =
        either {
            val securityLevel =
                keys.generatePrfKey(record).getOrElse { failure ->
                    val message =
                        when (failure) {
                            is KeyFailure.SecureElementUnavailable -> failure.message(ErrorMessages.PRF_SETUP_FAILED)
                            else -> ErrorMessages.PRF_SETUP_FAILED
                        }
                    raise(KeyAccessFailure(message))
                }
            val updated = record.copy(keystore = record.keystore.copy(prfSecurityLevel = securityLevel))
            updateRecord(updated).mapLeft { KeyAccessFailure(ErrorMessages.PRF_SETUP_FAILED) }.bind()
            updated
        }

    suspend fun authenticatorsFor(record: PasskeyRecord): Either<KeyAccessFailure, AuthenticatorPolicy> =
        keys.authenticatorsFor(record).orKeyAccessFailure()

    suspend fun updateRecord(record: PasskeyRecord): Either<KeyAccessFailure, Unit> =
        passkeyRepo.update(record).fold(
            onSuccess = { Either.Right(Unit) },
            onFailure = {
                log.e(it) { "updateRecord failed" }
                Either.Left(KeyAccessFailure(ErrorMessages.UPDATE_FAILED))
            },
        )
}
