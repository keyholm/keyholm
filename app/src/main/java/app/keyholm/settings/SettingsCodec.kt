package app.keyholm.settings

import app.keyholm.authenticator.IdentityPreference
import app.keyholm.keystore.AuthenticatorPolicy

private const val IDENTITY_ENABLED = "ENABLED"
private const val IDENTITY_DISABLED = "DISABLED"
private const val IDENTITY_ALWAYS_ASK = "ALWAYS_ASK"
private const val AUTHENTICATORS_BIOMETRIC = "BIOMETRIC"
private const val AUTHENTICATORS_DEVICE_CREDENTIAL = "DEVICE_CREDENTIAL"
private const val AUTHENTICATORS_EITHER = "EITHER"

internal fun encodeAuthenticatorPolicy(policy: AuthenticatorPolicy): String =
    when (policy) {
        AuthenticatorPolicy.Biometric -> AUTHENTICATORS_BIOMETRIC
        AuthenticatorPolicy.DeviceCredential -> AUTHENTICATORS_DEVICE_CREDENTIAL
        AuthenticatorPolicy.Either -> AUTHENTICATORS_EITHER
    }

internal fun decodeAuthenticatorPolicy(stored: String?): AuthenticatorPolicy =
    when (stored) {
        null -> AuthenticatorPolicy.Either
        AUTHENTICATORS_BIOMETRIC -> AuthenticatorPolicy.Biometric
        AUTHENTICATORS_DEVICE_CREDENTIAL -> AuthenticatorPolicy.DeviceCredential
        AUTHENTICATORS_EITHER -> AuthenticatorPolicy.Either
        else -> error("unknown create-authenticators token $stored")
    }

internal fun encodeIdentityPreference(preference: IdentityPreference): String =
    when (preference) {
        IdentityPreference.ENABLED -> IDENTITY_ENABLED
        IdentityPreference.DISABLED -> IDENTITY_DISABLED
        IdentityPreference.ALWAYS_ASK -> IDENTITY_ALWAYS_ASK
    }

internal fun decodeIdentityPreference(stored: String?): IdentityPreference =
    when (stored) {
        null, IDENTITY_ENABLED -> IdentityPreference.ENABLED
        IDENTITY_DISABLED -> IdentityPreference.DISABLED
        IDENTITY_ALWAYS_ASK -> IdentityPreference.ALWAYS_ASK
        else -> error("unknown identity-preference token $stored")
    }
