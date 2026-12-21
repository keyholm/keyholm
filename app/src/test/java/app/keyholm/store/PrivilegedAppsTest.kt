package app.keyholm.store

import app.keyholm.webauthn.AssetLinkStatement
import app.keyholm.webauthn.CertFingerprint
import app.keyholm.webauthn.PackageName
import arrow.core.NonEmptySet
import arrow.core.nonEmptySetOf
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

private fun app(
    packageName: String = "com.example.browser",
    fingerprints: NonEmptySet<String> = nonEmptySetOf("AA:BB"),
) = AssetLinkStatement(PackageName(packageName), fingerprints.map { CertFingerprint.of(it) }.toNonEmptySet())

class PrivilegedAppsTest {
    @Test
    fun `recordDenial adds a new entry with count 1`() {
        val result = PrivilegedApps().recordDenial(app(), at = Instant.ofEpochMilli(1_000))

        assertThat(result.denied).containsExactly(app(), DeniedNativeAppInfo(Instant.ofEpochMilli(1_000), 1))
    }

    @Test
    fun `recordDenial bumps the count and timestamp for the same app`() {
        val result =
            PrivilegedApps()
                .recordDenial(app(), at = Instant.ofEpochMilli(1_000))
                .recordDenial(app(), at = Instant.ofEpochMilli(2_000))

        assertThat(result.denied).containsExactly(app(), DeniedNativeAppInfo(Instant.ofEpochMilli(2_000), 2))
    }

    @Test
    fun `recordDenial keeps only the 50 most recent entries`() {
        val result =
            (1..60).fold(PrivilegedApps()) { acc, i ->
                acc.recordDenial(app(packageName = "app$i"), at = Instant.ofEpochMilli(i.toLong()))
            }

        assertThat(result.denied).hasSize(50)
        assertThat(result.denied.keys.map { it.packageName.value }).doesNotContain("app1")
        assertThat(result.denied.keys.map { it.packageName.value }).contains("app60")
    }

    @Test
    fun `approve moves an entry from denied to accepted`() {
        val result = PrivilegedApps().recordDenial(app(), at = Instant.ofEpochMilli(1_000)).approve(app())

        assertThat(result.denied).isEmpty()
        assertThat(result.accepted).containsExactly(app())
    }

    @Test
    fun `approve merges a second fingerprint into the existing package entry`() {
        val result =
            PrivilegedApps()
                .approve(app(fingerprints = nonEmptySetOf("AA:BB")))
                .approve(app(fingerprints = nonEmptySetOf("CC:DD")))

        assertThat(result.accepted).containsExactly(app(fingerprints = nonEmptySetOf("AA:BB", "CC:DD")))
    }

    @Test
    fun `dismiss drops a denied entry without accepting it`() {
        val result = PrivilegedApps().recordDenial(app(), at = Instant.ofEpochMilli(1_000)).dismiss(app())

        assertThat(result.denied).isEmpty()
        assertThat(result.accepted).isEmpty()
    }

    @Test
    fun `revoke moves an approved app back to denied`() {
        val result = PrivilegedApps().approve(app()).revoke(app(), at = Instant.ofEpochMilli(5_000))

        assertThat(result.accepted).isEmpty()
        assertThat(result.denied).containsExactly(app(), DeniedNativeAppInfo(Instant.ofEpochMilli(5_000), 1))
    }

    @Test
    fun `revoke is a no-op for an unknown app`() {
        val approved = PrivilegedApps().approve(app())

        assertThat(approved.revoke(app(packageName = "com.other"), at = Instant.ofEpochMilli(1))).isEqualTo(approved)
    }
}
