package app.keyholm.ui.getpasskey

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.provider.ProviderGetCredentialRequest
import app.keyholm.ctap.AuthenticatorData
import app.keyholm.ctap.ClientDataHash
import app.keyholm.ctap.RpId
import app.keyholm.provider.credentialId
import app.keyholm.store.DeniedNativeAppRepository
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.store.readStore
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.util.logger
import app.keyholm.webauthn.Caller
import app.keyholm.webauthn.ClientDataType
import app.keyholm.webauthn.PackageName
import app.keyholm.webauthn.PrfExtension
import app.keyholm.webauthn.RequestOptions
import app.keyholm.webauthn.SigningInput
import app.keyholm.webauthn.TrustDenial
import app.keyholm.webauthn.TrustPolicy
import app.keyholm.webauthn.WebAuthn
import app.keyholm.webauthn.parseRequestOptionsOrLog
import app.keyholm.webauthn.resolveTrustDecision
import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import java.security.Signature

internal class SignInRequestResolver(
    private val context: Context,
    private val intent: Intent,
    private val passkeyRepo: PasskeyRepository,
    private val deniedAppsRepo: DeniedNativeAppRepository,
    private val keyMaterial: SignInKeyMaterial,
    private val dispatcher: CoroutineDispatcher,
) {
    private val log = logger()

    suspend fun prepareSignIn(
        providerRequest: ProviderGetCredentialRequest?,
        existingSignature: Signature?,
        policy: TrustPolicy,
    ): Either<SignInFailure, SignInContext> =
        either {
            val option =
                providerRequest
                    ?.credentialOptions
                    ?.filterIsInstance<GetPublicKeyCredentialOption>()
                    ?.firstOrNull()
            ensure(providerRequest != null && option != null) { SignInFailure.Internal() }

            val records =
                readStore { passkeyRepo.activePasskeys.first() }
                    ?: raise(SignInFailure.Interrupted(ErrorMessages.LOOKUP_FAILED))

            val record = ensureNotNull(records.firstOrNull { it.credentialId == intent.credentialId() }) { SignInFailure.NoCredential() }

            val request =
                ensureNotNull(parseRequestOptionsOrLog(option.requestJson, log)) {
                    SignInFailure.MalformedRequest("requestJson is not valid request options")
                }

            val rpId = record.rp.id
            ensure(RpId(request.rpId) == rpId) { logRpIdMismatch(request.rpId, rpId) }

            val caller =
                context
                    .resolveTrustDecision(
                        providerRequest.callingAppInfo,
                        rpId,
                        policy,
                        dispatcher,
                        option.clientDataHash?.let(::ClientDataHash),
                    ).getOrElse { denial ->
                        recordDenial(denial)
                        raise(SignInFailure.NoCredential(denial.message))
                    }

            buildSignInResult(providerRequest, record, request, caller, existingSignature).bind()
        }

    private suspend fun buildSignInResult(
        providerRequest: ProviderGetCredentialRequest,
        record: PasskeyRecord,
        request: RequestOptions,
        caller: Caller.Trusted,
        existingSignature: Signature?,
    ): Either<SignInFailure, SignInContext> =
        either {
            val prfInputs =
                prfInputsOrLog(record, request).getOrElse {
                    raise(SignInFailure.MalformedRequest("prf salt is not valid base64url"))
                }

            val clientData =
                WebAuthn.clientData(
                    type = ClientDataType.Get,
                    challengeB64Url = request.challenge,
                    caller = caller,
                )

            buildSignInContext(
                record,
                PackageName(providerRequest.callingAppInfo.packageName),
                clientData,
                existingSignature,
                prfInputs,
            ).mapLeft { SignInFailure.Internal(it.toastMessage) }.bind()
        }

    private suspend fun recordDenial(denial: TrustDenial) {
        if (denial !is TrustDenial.NativeApp) return
        val ref = denial.ref
        deniedAppsRepo.record(ref.rpId, ref.packageName, ref.certFingerprints).onFailure {
            log.e(it) { "couldn't record the denial" }
            Toast.makeText(context, ErrorMessages.DENIAL_RECORD_FAILED, Toast.LENGTH_LONG).show()
        }
    }

    private fun prfInputsOrLog(
        record: PasskeyRecord,
        request: RequestOptions,
    ): Result<PrfExtension.Inputs?> =
        try {
            Result.success(PrfExtension.inputsForAssertion(request, record.credentialId))
        } catch (e: IllegalArgumentException) {
            log.e(e) { "couldn't decode PRF salt" }
            Result.failure(e)
        }

    private fun logRpIdMismatch(
        requestRpId: String,
        storedRpId: RpId,
    ): SignInFailure {
        log.e { "request rpId $requestRpId doesn't match stored ${storedRpId.value}" }
        return SignInFailure.NoCredential()
    }

    private suspend fun buildSignInContext(
        record: PasskeyRecord,
        callingPackage: PackageName,
        clientData: WebAuthn.ClientData,
        existingSignature: Signature?,
        prfInputs: PrfExtension.Inputs?,
    ): Either<KeyAccessFailure, SignInContext> =
        either {
            val newSignCount = record.signCount + 1
            val authData = AuthenticatorData.forAssertion(record.rp.id, newSignCount)
            val toSign = SigningInput(authData.bytes + clientData.hash.bytes)

            val signature = existingSignature ?: keyMaterial.signFor(record).bind()
            val authenticators = keyMaterial.authenticatorsFor(record).bind()
            SignInContext(
                record = record,
                callingPackage = callingPackage,
                newSignCount = newSignCount,
                clientDataJSON = clientData.json,
                authData = authData,
                toSign = toSign,
                signature = signature,
                allowedAuthenticators = authenticators,
                prfInputs = prfInputs,
            )
        }
}
