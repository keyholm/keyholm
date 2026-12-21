package app.keyholm.store

import app.keyholm.store.proto.DeniedPrivilegedAppProto
import app.keyholm.store.proto.PrivilegedAppProto
import app.keyholm.store.proto.PrivilegedAppsProto
import app.keyholm.webauthn.AssetLinkStatement
import app.keyholm.webauthn.CertFingerprint
import app.keyholm.webauthn.PackageName
import arrow.core.toNonEmptySetOrNull

internal fun PrivilegedAppsProto.toDomain(): PrivilegedApps =
    PrivilegedApps(
        denied = deniedList.associate { it.app.toDomain() to DeniedNativeAppInfo(it.lastDeniedAt.toInstant(), it.denialCount) },
        accepted = acceptedList.map { it.toDomain() },
    )

internal fun PrivilegedApps.toProto(): PrivilegedAppsProto =
    PrivilegedAppsProto
        .newBuilder()
        .addAllDenied(
            denied.map { (app, info) ->
                DeniedPrivilegedAppProto
                    .newBuilder()
                    .setApp(app.toProto())
                    .setLastDeniedAt(info.lastDeniedAt.toTimestamp())
                    .setDenialCount(info.denialCount)
                    .build()
            },
        ).addAllAccepted(accepted.map { it.toProto() })
        .build()

private fun PrivilegedAppProto.toDomain() =
    AssetLinkStatement(
        PackageName(packageName),
        CertFingerprint.of(sha256CertFingerprintsHexList).toNonEmptySetOrNull()
            ?: error("privileged app $packageName has no fingerprints"),
    )

private fun AssetLinkStatement.toProto(): PrivilegedAppProto =
    PrivilegedAppProto
        .newBuilder()
        .setPackageName(packageName.value)
        .addAllSha256CertFingerprintsHex(fingerprints.map { it.colonHex })
        .build()
