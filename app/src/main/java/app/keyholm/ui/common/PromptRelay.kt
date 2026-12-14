package app.keyholm.ui.common

import androidx.biometric.AuthenticationRequest
import androidx.biometric.BiometricPrompt
import app.keyholm.keystore.AuthenticatorPolicy
import arrow.core.Either
import kotlinx.coroutines.flow.StateFlow

class PromptRequest(
    val title: String,
    val cryptoObject: BiometricPrompt.CryptoObject,
    val allowedAuthenticators: AuthenticatorPolicy,
    val content: AuthenticationRequest.BodyContent,
)

class ConfirmRequest(
    val title: String,
    val allowedAuthenticators: AuthenticatorPolicy,
    val content: AuthenticationRequest.BodyContent,
)

class PromptRelay : CryptoAuthenticator {
    private val relay = Relay<PromptRequest, Either<PromptFailure, BiometricPrompt.CryptoObject>>()
    val pending: StateFlow<PendingRequest<PromptRequest, Either<PromptFailure, BiometricPrompt.CryptoObject>>?> = relay.pending
    private val confirmRelay = Relay<ConfirmRequest, Boolean>()
    val confirmations: StateFlow<PendingRequest<ConfirmRequest, Boolean>?> = confirmRelay.pending

    override suspend fun authenticate(
        title: String,
        cryptoObject: BiometricPrompt.CryptoObject,
        allowedAuthenticators: AuthenticatorPolicy,
        content: AuthenticationRequest.BodyContent,
    ): Either<PromptFailure, BiometricPrompt.CryptoObject> = relay.ask(PromptRequest(title, cryptoObject, allowedAuthenticators, content))

    suspend fun confirm(
        title: String,
        allowedAuthenticators: AuthenticatorPolicy,
        content: AuthenticationRequest.BodyContent,
    ): Boolean = confirmRelay.ask(ConfirmRequest(title, allowedAuthenticators, content))
}
