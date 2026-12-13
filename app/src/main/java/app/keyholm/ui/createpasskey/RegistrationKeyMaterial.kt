package app.keyholm.ui.createpasskey

import android.content.Context
import android.widget.Toast
import app.keyholm.authenticator.AssertionKeyMaterial
import app.keyholm.authenticator.CredentialKeyCreation
import app.keyholm.authenticator.CredentialKeyMaterial
import app.keyholm.ctap.AuthenticatorData
import app.keyholm.ctap.ClientDataHash
import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.KEYHOLM_AAGUID
import app.keyholm.ctap.ZERO_AAGUID
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.keystore.PasskeyKeyManager
import app.keyholm.store.MigrationRepository
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.ui.common.AuthenticatorsResolution
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.ui.common.message
import app.keyholm.ui.common.resolveCreateAuthenticators
import app.keyholm.util.logger
import app.keyholm.webauthn.SigningInput
import arrow.core.Either
import arrow.core.raise.either
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal class RegistrationKeyMaterial(
    private val context: Context,
    private val passkeyRepo: PasskeyRepository,
    private val migrationRepo: MigrationRepository,
    private val dispatcher: CoroutineDispatcher,
) {
    private val keys = CredentialKeyMaterial(dispatcher)
    val assertionKeys = AssertionKeyMaterial(passkeyRepo, dispatcher)
    private val log = logger()

    suspend fun discard(credentialId: CredentialId) = keys.discard(credentialId)

    suspend fun resolveAuthenticators(policy: AuthenticatorPolicy): Either<RegistrationFailure, AuthenticatorPolicy> =
        when (val r = withContext(dispatcher) { resolveCreateAuthenticators(context, policy) }) {
            is AuthenticatorsResolution.Ready -> Either.Right(r.value)
            is AuthenticatorsResolution.Unavailable -> Either.Left(RegistrationFailure.NoCreateOption(r.message))
        }

    suspend fun create(
        registration: RegistrationContext,
        credentialId: CredentialId,
        clientDataHash: ClientDataHash,
        createAuthenticators: AuthenticatorPolicy,
        invalidateOnBiometricEnrollment: Boolean,
    ): Either<RegistrationFailure, KeyCreation> =
        either {
            val authenticators = resolveAuthenticators(createAuthenticators).bind()
            val request =
                PasskeyKeyManager.CredentialKeyRequest(
                    credentialId = credentialId,
                    attestationChallenge = clientDataHash,
                    algorithm = registration.algorithm,
                    authenticators = authenticators,
                    invalidateOnBiometricEnrollment = invalidateOnBiometricEnrollment,
                    includeDeviceProperties = registration.includeDeviceProperties,
                )
            when (val created = keys.create(request, registration.info.prfRequested)) {
                is CredentialKeyCreation.Created -> {
                    val aaguid = if (registration.identifyAsKeyholm) KEYHOLM_AAGUID else ZERO_AAGUID
                    val authData =
                        AuthenticatorData.forRegistration(
                            registration.info.rp.id,
                            credentialId,
                            created.keys.generated.publicKey,
                            aaguid,
                            request.algorithm,
                        )
                    KeyCreation.Created(
                        KeyMaterial(
                            authenticators = request.authenticators,
                            generated = created.keys.generated,
                            authData = authData,
                            toSign = SigningInput(authData.bytes + clientDataHash.bytes),
                            signature = created.keys.signature,
                            prfSecurityLevel = created.keys.prfSecurityLevel,
                        ),
                    )
                }

                CredentialKeyCreation.DevicePropertiesUnavailable -> {
                    KeyCreation.DevicePropertiesUnavailable
                }

                is CredentialKeyCreation.Failed -> {
                    raise(RegistrationFailure.Internal(created.failure.message(ErrorMessages.SECURITY_ERROR_CREATE)))
                }
            }
        }

    suspend fun persist(record: PasskeyRecord): Either<RegistrationFailure, Unit> =
        passkeyRepo.put(record).fold(
            onSuccess = {
                migrationRepo.delete(record.rp.id, record.user.name).onFailure { error ->
                    log.e(error) { "placeholder cleanup failed" }
                    Toast.makeText(context, ErrorMessages.PLACEHOLDER_CLEANUP_FAILED, Toast.LENGTH_LONG).show()
                }
                Either.Right(Unit)
            },
            onFailure = {
                log.e(it) { "saving passkey failed" }
                Either.Left(RegistrationFailure.Interrupted(ErrorMessages.SAVE_FAILED))
            },
        )
}
