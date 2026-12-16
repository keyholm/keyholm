package app.keyholm.authenticator

import android.security.keystore.KeyPermanentlyInvalidatedException
import app.keyholm.ctap.CredentialId
import app.keyholm.keystore.KeySecurityLevel
import app.keyholm.keystore.PasskeyKeyManager
import app.keyholm.util.logger
import arrow.core.Either
import arrow.core.raise.either
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature

class CredentialKeys(
    val generated: PasskeyKeyManager.GeneratedCredential,
    val signature: Signature,
    val prfSecurityLevel: KeySecurityLevel?,
)

sealed interface CredentialKeyCreationFailure {
    data object DevicePropertiesUnavailable : CredentialKeyCreationFailure

    data class Failed(
        val failure: KeyFailure,
    ) : CredentialKeyCreationFailure
}

class CredentialKeyMaterial(
    private val dispatcher: CoroutineDispatcher,
) {
    private val keyManager by lazy { PasskeyKeyManager() }
    private val log = logger()

    suspend fun create(
        request: PasskeyKeyManager.CredentialKeyRequest,
        prfRequested: Boolean,
    ): Either<CredentialKeyCreationFailure, CredentialKeys> =
        either {
            val generation =
                try {
                    withContext(dispatcher) { keyManager.generateCredentialKey(request) }
                } catch (e: GeneralSecurityException) {
                    log.e(e) { "failed to generate key" }
                    raise(CredentialKeyCreationFailure.Failed(KeyFailure.SecurityError))
                } catch (e: ProviderException) {
                    log.e(e) { "failed to generate key" }
                    raise(CredentialKeyCreationFailure.Failed(KeyFailure.HardwareError(e)))
                }
            val generated =
                generation
                    .mapLeft {
                        when (it) {
                            PasskeyKeyManager.CredentialKeyGenerationFailure.DevicePropertiesUnavailable -> {
                                CredentialKeyCreationFailure.DevicePropertiesUnavailable
                            }

                            PasskeyKeyManager.CredentialKeyGenerationFailure.NoSecureHardware -> {
                                CredentialKeyCreationFailure.Failed(
                                    KeyFailure.SecureElementUnavailable.Credential(request.algorithm),
                                )
                            }
                        }
                    }.bind()
            keysFor(request, generated, prfRequested).bind()
        }

    suspend fun discard(credentialId: CredentialId) = withContext(dispatcher) { keyManager.deleteKeys(credentialId) }

    private suspend fun keysFor(
        request: PasskeyKeyManager.CredentialKeyRequest,
        generated: PasskeyKeyManager.GeneratedCredential,
        prfRequested: Boolean,
    ): Either<CredentialKeyCreationFailure, CredentialKeys> {
        var keys: Either<CredentialKeyCreationFailure, CredentialKeys>? = null
        try {
            keys =
                either {
                    val signature =
                        try {
                            withContext(dispatcher) { keyManager.signatureFor(request.credentialId, request.algorithm) }
                        } catch (e: KeyPermanentlyInvalidatedException) {
                            log.e(e) { "failed to sign" }
                            raise(CredentialKeyCreationFailure.Failed(KeyFailure.KeyInvalidated))
                        } catch (e: GeneralSecurityException) {
                            log.e(e) { "failed to sign" }
                            raise(CredentialKeyCreationFailure.Failed(KeyFailure.SecurityError))
                        }
                    val prfSecurityLevel =
                        if (prfRequested) {
                            val generation =
                                try {
                                    withContext(dispatcher) {
                                        keyManager.generateHmacKey(
                                            request.credentialId,
                                            request.authenticators,
                                            request.invalidateOnBiometricEnrollment,
                                        )
                                    }
                                } catch (e: GeneralSecurityException) {
                                    log.e(e) { "failed to generate prf key" }
                                    raise(CredentialKeyCreationFailure.Failed(KeyFailure.SecurityError))
                                } catch (e: ProviderException) {
                                    log.e(e) { "failed to generate prf key" }
                                    raise(CredentialKeyCreationFailure.Failed(KeyFailure.HardwareError(e)))
                                }
                            generation
                                .mapLeft { CredentialKeyCreationFailure.Failed(KeyFailure.SecureElementUnavailable.Prf) }
                                .bind()
                                .securityLevel
                        } else {
                            null
                        }
                    CredentialKeys(generated, signature, prfSecurityLevel)
                }
        } finally {
            if (keys !is Either.Right) withContext(NonCancellable) { discard(request.credentialId) }
        }
        return keys
    }
}
