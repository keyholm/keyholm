package app.keyholm.settings

import app.keyholm.authenticator.AlgorithmPreference
import app.keyholm.authenticator.IdentityPreference
import app.keyholm.authenticator.MlDsaSupport
import app.keyholm.ctap.AlgorithmFamily
import app.keyholm.keystore.AuthenticatorPolicy
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SettingsCodecTest {
    @Test
    fun `create authenticators round-trip every policy`() {
        AuthenticatorPolicy.entries.forEach { policy ->
            assertThat(decodeAuthenticatorPolicy(encodeAuthenticatorPolicy(policy))).isEqualTo(policy)
        }
    }

    @Test
    fun `create authenticators default to Either when unset`() {
        assertThat(decodeAuthenticatorPolicy(null)).isEqualTo(AuthenticatorPolicy.Either)
    }

    @Test
    fun `create authenticators reject an unrecognized stored token`() {
        assertThrows<IllegalStateException> { decodeAuthenticatorPolicy("SOME_FUTURE_POLICY") }
    }

    @Test
    fun `algorithm preference round-trips every variant`() {
        listOf(
            AlgorithmPreference.FirstOffered,
            AlgorithmPreference.AlwaysAsk,
            AlgorithmPreference.Prefer(AlgorithmFamily.ES256),
        ).forEach { preference ->
            assertThat(decodeAlgorithmPreference(encodeAlgorithmPreference(preference))).isEqualTo(preference)
        }
    }

    @Test
    fun `algorithm preference defaults to FirstOffered when unset`() {
        assertThat(decodeAlgorithmPreference(null)).isEqualTo(AlgorithmPreference.FirstOffered)
    }

    @Test
    fun `algorithm preference rejects an unrecognized stored value`() {
        assertThrows<IllegalStateException> { decodeAlgorithmPreference("ML_DSA_9000") }
    }

    @Test
    fun `identity preference round-trips every variant`() {
        IdentityPreference.entries.forEach { preference ->
            assertThat(decodeIdentityPreference(encodeIdentityPreference(preference))).isEqualTo(preference)
        }
    }

    @Test
    fun `identity preference defaults to ENABLED when unset`() {
        assertThat(decodeIdentityPreference(null)).isEqualTo(IdentityPreference.ENABLED)
    }

    @Test
    fun `identity preference rejects an unrecognized stored value`() {
        assertThrows<IllegalStateException> { decodeIdentityPreference("SOME_FUTURE_MODE") }
    }

    @Test
    fun `enabled families default when unset and reject junk`() {
        assertThat(decodeEnabledFamilies(null)).isEqualTo(DEFAULT_ENABLED_FAMILIES)
        assertThat(decodeEnabledFamilies(setOf("ES256"))).containsExactly(AlgorithmFamily.ES256)
        assertThat(decodeEnabledFamilies(emptySet())).isEmpty()
        assertThrows<IllegalStateException> { decodeEnabledFamilies(setOf("RSA9000")) }
    }

    @Test
    fun `ML-DSA support round-trips every state`() {
        MlDsaSupport.entries.forEach { support ->
            assertThat(decodeMlDsaSupport(encodeMlDsaSupport(support))).isEqualTo(support)
        }
    }

    @Test
    fun `ML-DSA support defaults to off when unset`() {
        assertThat(decodeMlDsaSupport(null)).isEqualTo(MlDsaSupport.OFF)
    }

    @Test
    fun `ML-DSA support rejects an unrecognized stored token`() {
        assertThrows<IllegalStateException> { decodeMlDsaSupport("SOME_FUTURE_MODE") }
    }
}
