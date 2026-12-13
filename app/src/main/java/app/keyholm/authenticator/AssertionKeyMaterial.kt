package app.keyholm.authenticator

import android.security.keystore.KeyPermanentlyInvalidatedException
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.keystore.KeySecurityLevel
import app.keyholm.keystore.PasskeyKeyManager
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.util.logger
import arrow.core.Either
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature
import java.security.UnrecoverableKeyException
import javax.crypto.Mac

class AssertionKeyMaterial(
    private val passkeyRepo: PasskeyRepository,
    private val dispatcher: CoroutineDispatcher,
) {
    private val keyManager by lazy { PasskeyKeyManager() }
    private val log = logger()

    suspend fun signatureFor(record: PasskeyRecord): Either<KeyFailure, Signature> =
        try {
            Either.Right(withContext(dispatcher) { keyManager.signatureFor(record.credentialId, record.keystore.coseAlgorithm) })
        } catch (e: KeyPermanentlyInvalidatedException) {
            log.e(e) { "signatureFor failed" }
            markLikelyInvalid(record)
            Either.Left(KeyFailure.KeyInvalidated)
        } catch (e: UnrecoverableKeyException) {
            log.e(e) { "signatureFor failed" }
            Either.Left(KeyFailure.KeyMissing)
        } catch (e: GeneralSecurityException) {
            log.e(e) { "signatureFor failed" }
            Either.Left(KeyFailure.SecurityError)
        }

    suspend fun macFor(record: PasskeyRecord): Either<KeyFailure, Mac> =
        try {
            Either.Right(withContext(dispatcher) { keyManager.macFor(record.credentialId) })
        } catch (e: KeyPermanentlyInvalidatedException) {
            log.e(e) { "macFor failed" }
            markLikelyInvalid(record)
            Either.Left(KeyFailure.KeyInvalidated)
        } catch (e: UnrecoverableKeyException) {
            log.e(e) { "macFor failed" }
            Either.Left(KeyFailure.KeyMissing)
        } catch (e: GeneralSecurityException) {
            log.e(e) { "macFor failed" }
            Either.Left(KeyFailure.SecurityError)
        }

    suspend fun authenticatorsFor(record: PasskeyRecord): Either<KeyFailure, AuthenticatorPolicy> =
        try {
            Either.Right(
                withContext(dispatcher) { keyManager.allowedAuthenticatorsFor(record.credentialId, record.keystore.coseAlgorithm) },
            )
        } catch (e: UnrecoverableKeyException) {
            log.e(e) { "authenticatorsFor failed" }
            Either.Left(KeyFailure.KeyMissing)
        } catch (e: GeneralSecurityException) {
            log.e(e) { "authenticatorsFor failed" }
            Either.Left(KeyFailure.SecurityError)
        } catch (e: ProviderException) {
            log.e(e) { "authenticatorsFor failed" }
            Either.Left(KeyFailure.HardwareError(e))
        }

    suspend fun hmacAuthenticatorsFor(record: PasskeyRecord): Either<KeyFailure, AuthenticatorPolicy> =
        try {
            Either.Right(withContext(dispatcher) { keyManager.allowedAuthenticatorsForHmac(record.credentialId) })
        } catch (e: UnrecoverableKeyException) {
            log.e(e) { "hmacAuthenticatorsFor failed" }
            Either.Left(KeyFailure.KeyMissing)
        } catch (e: GeneralSecurityException) {
            log.e(e) { "hmacAuthenticatorsFor failed" }
            Either.Left(KeyFailure.SecurityError)
        }

    suspend fun generatePrfKey(record: PasskeyRecord): Either<KeyFailure, KeySecurityLevel> =
        try {
            val generation =
                withContext(dispatcher) { keyManager.generateHmacKeyFor(record.credentialId, record.keystore.coseAlgorithm) }
            when (generation) {
                is PasskeyKeyManager.HmacKeyGeneration.Generated -> {
                    Either.Right(generation.securityLevel)
                }

                PasskeyKeyManager.HmacKeyGeneration.NoSecureHardware -> {
                    log.e { "failed to generate prf key: no secure hardware" }
                    Either.Left(KeyFailure.SecureElementUnavailable.Prf)
                }
            }
        } catch (e: GeneralSecurityException) {
            log.e(e) { "failed to generate prf key" }
            Either.Left(KeyFailure.SecurityError)
        } catch (e: ProviderException) {
            log.e(e) { "failed to generate prf key" }
            Either.Left(KeyFailure.HardwareError(e))
        }

    private suspend fun markLikelyInvalid(record: PasskeyRecord) {
        if (record.likelyInvalid) return
        passkeyRepo.update(record.copy(likelyInvalid = true)).onFailure {
            log.e(it) { "marking the passkey likely-invalid failed" }
        }
    }
}
