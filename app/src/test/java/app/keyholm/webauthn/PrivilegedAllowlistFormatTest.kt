package app.keyholm.webauthn

import arrow.core.nonEmptySetOf
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

private const val ALLOWLIST =
    """{"apps":[""" +
        """{"type":"android","info":{"package_name":"app.browser","signatures":[""" +
        """{"build":"release","cert_fingerprint_sha256":"AA:BB"},""" +
        """{"build":"userdebug","cert_fingerprint_sha256":"CC:DD"}]}},""" +
        """{"type":"android","info":{"package_name":"app.debugonly","signatures":[""" +
        """{"build":"userdebug","cert_fingerprint_sha256":"EE:FF"}]}},""" +
        """{"type":"ios","info":{"package_name":"app.other","signatures":[""" +
        """{"build":"release","cert_fingerprint_sha256":"11:22"}]}}]}"""

class PrivilegedAllowlistFormatTest {
    @Test
    fun `a privileged app becomes a single-app allowlist with every fingerprint`() {
        val app =
            AssetLinkStatement(
                PackageName("app.example"),
                nonEmptySetOf(CertFingerprint.of("AA:BB"), CertFingerprint.of("CC:DD")),
            )

        assertThat(app.toPrivilegedAllowlist()).isEqualTo(
            """{"apps":[{"type":"android","info":{"package_name":"app.example","signatures":[""" +
                """{"build":"release","cert_fingerprint_sha256":"AA:BB"},""" +
                """{"build":"release","cert_fingerprint_sha256":"CC:DD"}]}}]}""",
        )
    }

    @Test
    fun `parsing drops userdebug signatures and non-android apps on a user build`() {
        assertThat(parsePrivilegedAllowlist(ALLOWLIST, userdebugBuild = false)).containsExactly(
            AssetLinkStatement(PackageName("app.browser"), nonEmptySetOf(CertFingerprint.of("AA:BB"))),
        )
    }

    @Test
    fun `parsing keeps userdebug signatures on a userdebug build`() {
        assertThat(parsePrivilegedAllowlist(ALLOWLIST, userdebugBuild = true)).containsExactly(
            AssetLinkStatement(
                PackageName("app.browser"),
                nonEmptySetOf(CertFingerprint.of("AA:BB"), CertFingerprint.of("CC:DD")),
            ),
            AssetLinkStatement(PackageName("app.debugonly"), nonEmptySetOf(CertFingerprint.of("EE:FF"))),
        )
    }

    @Test
    fun `a generated allowlist parses back to the app`() {
        val app = AssetLinkStatement(PackageName("app.example"), nonEmptySetOf(CertFingerprint.of("AA:BB")))

        assertThat(parsePrivilegedAllowlist(app.toPrivilegedAllowlist(), userdebugBuild = false)).containsExactly(app)
    }
}
