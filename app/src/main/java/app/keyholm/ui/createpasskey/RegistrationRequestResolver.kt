package app.keyholm.ui.createpasskey

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.exceptions.domerrors.DataError
import androidx.credentials.exceptions.domerrors.EncodingError
import androidx.credentials.provider.PendingIntentHandler
import app.keyholm.ctap.ClientDataHash
import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.CredentialUser
import app.keyholm.ctap.RelyingParty
import app.keyholm.ctap.RpId
import app.keyholm.ctap.UserHandle
import app.keyholm.provider.CreationOffer
import app.keyholm.store.DeniedNativeAppRepository
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.store.Requester
import app.keyholm.store.anyExcluded
import app.keyholm.store.readStore
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.util.B64
import app.keyholm.webauthn.Caller
import app.keyholm.webauthn.CreationOptions
import app.keyholm.webauthn.InvalidOptionsException
import app.keyholm.webauthn.PackageName
import app.keyholm.webauthn.PrfExtension
import app.keyholm.webauthn.TrustDecision
import app.keyholm.webauthn.TrustPolicy
import app.keyholm.webauthn.discoverableRequested
import app.keyholm.webauthn.parseCreationOptions
import app.keyholm.webauthn.resolveTrustDecision
import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException

private val USER_ID_BYTES = 1..64

private val log = Logger.withTag("app.keyholm.ui.createpasskey.RegistrationRequestResolver")

internal class RegistrationRequestResolver(
    private val context: Context,
    private val intent: Intent,
    private val passkeyRepo: PasskeyRepository,
    private val deniedAppsRepo: DeniedNativeAppRepository,
    private val dispatcher: CoroutineDispatcher,
    private val prompts: RegistrationPrompts,
) {
    suspend fun prepareRegistration(offer: CreationOffer): Either<RegistrationFailure, RegistrationContext> =
        either {
            val existing =
                readStore { passkeyRepo.activePasskeys.first() }
                    ?: raise(RegistrationFailure.Interrupted(ErrorMessages.CHECK_EXISTING_FAILED))

            val request = retrieveValidatedRequest().bind()
            resolveValidatedRegistration(request, existing, offer).bind()
        }

    private suspend fun resolveValidatedRegistration(
        request: CreateRequest,
        existing: List<PasskeyRecord>,
        offer: CreationOffer,
    ): Either<RegistrationFailure, RegistrationContext> =
        either {
            val options = request.options
            val rpId = RpId(options.rp.id)
            val accepted =
                readStore { deniedAppsRepo.accepted.first() }
                    ?: raise(RegistrationFailure.Interrupted(ErrorMessages.EXCEPTIONS_READ_FAILED))

            val decision =
                context.resolveTrustDecision(
                    request.providerRequest.callingAppInfo,
                    rpId,
                    TrustPolicy(offer.nativeAppTrust, accepted),
                    dispatcher,
                    request.callingRequest.clientDataHash?.let(::ClientDataHash),
                )
            val caller =
                when (decision) {
                    is TrustDecision.Denied -> raise(denyRegistration(decision))
                    is TrustDecision.Allowed -> decision.caller
                }

            val userId =
                try {
                    B64.dec(options.user.id)
                } catch (e: IllegalArgumentException) {
                    log.e(e) { "couldn't decode user.id" }
                    raise(RegistrationFailure.MalformedRequest(EncodingError(), "user.id is not valid base64url"))
                }
            ensure(userId.size in USER_ID_BYTES) { RegistrationFailure.MalformedRequest(DataError(), "user.id must be 1 to 64 bytes") }
            val info =
                RegistrantInfo(
                    rp = RelyingParty(rpId, options.rp.name),
                    user =
                        CredentialUser(
                            handle = UserHandle.of(userId),
                            name = options.user.name,
                            displayName = options.user.displayName,
                        ),
                    requester = Requester.App(PackageName(request.providerRequest.callingAppInfo.packageName)),
                    credPropsRequested = options.extensions?.credProps == true,
                    prfRequested = PrfExtension.requestedAtCreation(options),
                    discoverable = discoverableRequested(options.authenticatorSelection),
                )

            val excludeIds = options.excludeCredentials.mapTo(mutableSetOf()) { CredentialId(it.id) }
            if (existing.anyExcluded(rpId, excludeIds)) {
                prompts.confirmAlreadyRegistered(request, offer, info).bind()
            } else {
                buildRegistrationContext(request, offer, caller, info).bind()
            }
        }

    private suspend fun buildRegistrationContext(
        request: CreateRequest,
        offer: CreationOffer,
        caller: Caller.Trusted,
        info: RegistrantInfo,
    ): Either<RegistrationFailure, RegistrationContext> =
        either {
            val options = request.options
            val choice = prompts.resolveCreationChoice(request, offer) ?: raise(RegistrationFailure.Canceled())

            val prfEvalInputs =
                try {
                    PrfExtension.inputsForCreation(options)
                } catch (e: IllegalArgumentException) {
                    log.e(e) { "couldn't decode PRF salt" }
                    raise(RegistrationFailure.MalformedRequest(EncodingError(), "prf salt is not valid base64url"))
                }

            RegistrationContext(
                info = info,
                challenge = options.challenge,
                caller = caller,
                algorithm = choice.algorithm,
                includeAttestation = choice.includeAttestation,
                includeDeviceProperties = choice.includeDeviceProperties,
                identifyAsKeyholm = choice.identifyAsKeyholm,
                prfEvalInputs = prfEvalInputs,
            )
        }

    private suspend fun denyRegistration(decision: TrustDecision.Denied): RegistrationFailure {
        if (decision is TrustDecision.Denied.NativeApp) {
            val ref = decision.ref
            deniedAppsRepo.record(ref.rpId, ref.packageName, ref.certFingerprints).onFailure {
                log.e(it) { "couldn't record the denial" }
                Toast.makeText(context, ErrorMessages.DENIAL_RECORD_FAILED, Toast.LENGTH_LONG).show()
            }
        }
        return RegistrationFailure.NoCreateOption(decision.message)
    }

    private fun parseOptions(requestJson: String): Either<RegistrationFailure, CreationOptions> =
        try {
            Either.Right(parseCreationOptions(requestJson))
        } catch (e: InvalidOptionsException) {
            log.e(e) { "invalid creation options" }
            Either.Left(RegistrationFailure.MalformedRequest(DataError(), e.detail))
        } catch (e: SerializationException) {
            log.e(e) { "couldn't parse the creation options" }
            Either.Left(RegistrationFailure.MalformedRequest(EncodingError(), "requestJson is not valid creation options"))
        }

    private fun retrieveValidatedRequest(): Either<RegistrationFailure, CreateRequest> =
        either {
            val providerRequest = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent)
            val callingRequest = providerRequest?.callingRequest
            ensure(providerRequest != null && callingRequest is CreatePublicKeyCredentialRequest) { RegistrationFailure.Internal() }
            CreateRequest(providerRequest, callingRequest, parseOptions(callingRequest.requestJson).bind())
        }
}
