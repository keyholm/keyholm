package app.keyholm.webauthn

import app.keyholm.ctap.RpId
import app.keyholm.ui.common.ErrorMessages
import arrow.core.Either
import arrow.core.NonEmptySet
import arrow.core.nonEmptySetOf
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

private val RP_ID = RpId("example.com")
private val PACKAGE_NAME = PackageName("app.example")
private val FINGERPRINTS = nonEmptySetOf(CertFingerprint.of("AA:BB"))

private fun Caller.decide(
    trust: NativeAppTrust,
    grant: GrantSource = GrantSource.None,
    fingerprints: NonEmptySet<CertFingerprint> = FINGERPRINTS,
) = applyNativeAppTrust(trust, DeniedNativeAppRef(RP_ID, PACKAGE_NAME, fingerprints), grant)

class CallerTrustTest {
    private val nativeApp = Caller.Normal("android:apk-key-hash:abc")

    @Test
    fun `web caller is allowed regardless of native app trust setting`() {
        val caller = Caller.Privileged.Origin("https://example.com")

        for (trust in listOf(NativeAppTrust.DenyAll, NativeAppTrust.AllowAll, NativeAppTrust.Community(emptyMap()))) {
            assertThat(caller.decide(trust)).isEqualTo(Either.Right(caller))
        }
    }

    @Test
    fun `untrusted caller is denied with the unverified message regardless of trust or grants`() {
        for (trust in listOf(NativeAppTrust.DenyAll, NativeAppTrust.AllowAll, NativeAppTrust.Community(emptyMap()))) {
            assertThat(
                Caller.Untrusted.decide(trust, grant = GrantSource.User),
            ).isEqualTo(Either.Left(TrustDenial.Other(ErrorMessages.CALLER_UNVERIFIED)))
        }
    }

    @Test
    fun `native app caller is allowed when trust is allow all`() {
        assertThat(nativeApp.decide(NativeAppTrust.AllowAll)).isEqualTo(Either.Right(nativeApp))
    }

    @Test
    fun `native app caller is denied when trust is deny all`() {
        assertThat(nativeApp.decide(NativeAppTrust.DenyAll)).isEqualTo(
            Either.Left(
                TrustDenial.NativeApp(
                    ErrorMessages.NATIVE_APP_TRUST_DENIED,
                    DeniedNativeAppRef(RP_ID, PACKAGE_NAME, FINGERPRINTS),
                ),
            ),
        )
    }

    @Test
    fun `native app caller is allowed when the community grant is present`() {
        assertThat(nativeApp.decide(NativeAppTrust.Community(emptyMap()), grant = GrantSource.Community))
            .isEqualTo(Either.Right(nativeApp))
    }

    @Test
    fun `native app caller is denied when trust is community and the grant is absent`() {
        assertThat(nativeApp.decide(NativeAppTrust.Community(emptyMap()))).isEqualTo(
            Either.Left(
                TrustDenial.NativeApp(
                    ErrorMessages.CALLER_UNVERIFIED,
                    DeniedNativeAppRef(RP_ID, PACKAGE_NAME, FINGERPRINTS),
                ),
            ),
        )
    }

    @Test
    fun `user-accepted grant allows the caller even when trust is deny all`() {
        assertThat(nativeApp.decide(NativeAppTrust.DenyAll, grant = GrantSource.User))
            .isEqualTo(Either.Right(nativeApp))
    }

    @Test
    fun `user-accepted grant allows the caller when the community grant is absent`() {
        assertThat(nativeApp.decide(NativeAppTrust.Community(emptyMap()), grant = GrantSource.User))
            .isEqualTo(Either.Right(nativeApp))
    }

    @Test
    fun `a community grant does not survive deny all`() {
        assertThat(nativeApp.decide(NativeAppTrust.DenyAll, grant = GrantSource.Community)).isEqualTo(
            Either.Left(
                TrustDenial.NativeApp(
                    ErrorMessages.NATIVE_APP_TRUST_DENIED,
                    DeniedNativeAppRef(RP_ID, PACKAGE_NAME, FINGERPRINTS),
                ),
            ),
        )
    }

    @Test
    fun `the denied ref carries every signer fingerprint`() {
        val multi = nonEmptySetOf(CertFingerprint.of("AA:BB"), CertFingerprint.of("CC:DD"))

        val decision = nativeApp.decide(NativeAppTrust.DenyAll, fingerprints = multi)

        assertThat((decision.leftOrNull() as TrustDenial.NativeApp).ref)
            .isEqualTo(DeniedNativeAppRef(RP_ID, PACKAGE_NAME, multi))
    }
}
