package app.keyholm.ui.common

import android.content.Context
import androidx.biometric.BiometricManager
import app.keyholm.keystore.AuthenticatorPolicy
import arrow.core.Either

data class AuthenticatorsUnavailable(
    val message: String,
)

fun resolveCreateAuthenticators(
    context: Context,
    policy: AuthenticatorPolicy,
): Either<AuthenticatorsUnavailable, AuthenticatorPolicy> {
    val canAuthenticate = BiometricManager.from(context).canAuthenticate(policy.promptMask)
    return if (canAuthenticate == BiometricManager.BIOMETRIC_SUCCESS) {
        Either.Right(policy)
    } else {
        val reason =
            when (canAuthenticate) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> ErrorMessages.BIOMETRICS_NOT_ENROLLED

                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
                -> ErrorMessages.BIOMETRICS_UNAVAILABLE

                else -> ErrorMessages.noUsableAuthenticationMethod(canAuthenticate)
            }
        Either.Left(AuthenticatorsUnavailable(reason))
    }
}
