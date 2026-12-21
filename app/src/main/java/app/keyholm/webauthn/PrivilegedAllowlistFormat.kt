package app.keyholm.webauthn

import android.content.pm.SigningInfo
import arrow.core.NonEmptySet
import arrow.core.toNonEmptySetOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val TYPE_ANDROID = "android"
private const val BUILD_RELEASE = "release"
private const val BUILD_USERDEBUG = "userdebug"

@Serializable
private data class RawSignature(
    val build: String = "",
    @SerialName("cert_fingerprint_sha256") val fingerprint: String,
)

@Serializable
private data class RawAppInfo(
    @SerialName("package_name") val packageName: String,
    val signatures: List<RawSignature>,
)

@Serializable
private data class RawApp(
    val type: String,
    val info: RawAppInfo,
)

@Serializable
private data class RawAllowlist(
    val apps: List<RawApp>,
)

private val json = Json { ignoreUnknownKeys = true }

internal fun parsePrivilegedAllowlist(
    raw: String,
    userdebugBuild: Boolean,
): List<AssetLinkStatement> =
    json.decodeFromString<RawAllowlist>(raw).apps.mapNotNull { app ->
        if (app.type != TYPE_ANDROID) return@mapNotNull null
        val fingerprints =
            app.info.signatures
                .filter { userdebugBuild || it.build != BUILD_USERDEBUG }
                .mapTo(mutableSetOf()) { CertFingerprint.of(it.fingerprint) }
                .toNonEmptySetOrNull() ?: return@mapNotNull null
        AssetLinkStatement(PackageName(app.info.packageName), fingerprints)
    }

internal fun AssetLinkStatement.toPrivilegedAllowlist(): String =
    buildJsonObject {
        putJsonArray("apps") {
            addJsonObject {
                put("type", TYPE_ANDROID)
                putJsonObject("info") {
                    put("package_name", packageName.value)
                    putJsonArray("signatures") {
                        fingerprints.forEach { fingerprint ->
                            addJsonObject {
                                put("build", BUILD_RELEASE)
                                put("cert_fingerprint_sha256", fingerprint.colonHex)
                            }
                        }
                    }
                }
            }
        }
    }.toString()

fun privilegedSignerFingerprints(signingInfo: SigningInfo): NonEmptySet<CertFingerprint>? {
    val signers =
        if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners.orEmpty().asList()
        } else {
            signingInfo.signingCertificateHistory
                .orEmpty()
                .asList()
                .take(1)
        }
    return signers.mapTo(mutableSetOf()) { it.fingerprint() }.toNonEmptySetOrNull()
}
