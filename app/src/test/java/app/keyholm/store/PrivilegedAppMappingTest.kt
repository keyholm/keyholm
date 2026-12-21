package app.keyholm.store

import app.keyholm.store.proto.PrivilegedAppProto
import app.keyholm.store.proto.PrivilegedAppsProto
import app.keyholm.webauthn.AssetLinkStatement
import app.keyholm.webauthn.CertFingerprint
import app.keyholm.webauthn.PackageName
import arrow.core.nonEmptySetOf
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class PrivilegedAppMappingTest {
    @Test
    fun `round-trips through proto`() {
        val domain =
            PrivilegedApps(
                denied =
                    mapOf(
                        AssetLinkStatement(
                            PackageName("com.example.browser"),
                            nonEmptySetOf(CertFingerprint.of("AA:BB"), CertFingerprint.of("CC:DD")),
                        ) to DeniedNativeAppInfo(Instant.ofEpochMilli(1_700), 3),
                    ),
                accepted =
                    listOf(
                        AssetLinkStatement(
                            PackageName("com.a"),
                            nonEmptySetOf(CertFingerprint.of("11:22"), CertFingerprint.of("33:44")),
                        ),
                    ),
            )

        assertThat(domain.toProto().toDomain()).isEqualTo(domain)
    }

    @Test
    fun `toDomain uppercases stored fingerprints`() {
        val proto =
            PrivilegedAppsProto
                .newBuilder()
                .addAccepted(
                    PrivilegedAppProto
                        .newBuilder()
                        .setPackageName("com.x")
                        .addSha256CertFingerprintsHex("aa:bb")
                        .addSha256CertFingerprintsHex("cc:dd")
                        .build(),
                ).build()

        assertThat(
            proto
                .toDomain()
                .accepted
                .single()
                .fingerprints,
        ).containsExactly(CertFingerprint.of("AA:BB"), CertFingerprint.of("CC:DD"))
    }
}
