package app.keyholm.authenticator

import app.keyholm.ctap.WebAuthnAlgorithm
import java.security.ProviderException

sealed interface KeyFailure {
    sealed interface SecureElementUnavailable : KeyFailure {
        data class Credential(
            val algorithm: WebAuthnAlgorithm,
        ) : SecureElementUnavailable

        data object Prf : SecureElementUnavailable
    }

    data object KeyInvalidated : KeyFailure

    data object KeyMissing : KeyFailure

    data object SecurityError : KeyFailure

    data class HardwareError(
        val cause: ProviderException,
    ) : KeyFailure
}

sealed interface KeyAccess<out T> {
    data class Success<T>(
        val value: T,
    ) : KeyAccess<T>

    data class Failure(
        val failure: KeyFailure,
    ) : KeyAccess<Nothing>
}
