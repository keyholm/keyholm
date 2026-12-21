package app.keyholm.store

import app.keyholm.webauthn.AssetLinkStatement
import java.time.Instant

data class PrivilegedApps(
    val denied: Map<AssetLinkStatement, DeniedNativeAppInfo> = emptyMap(),
    val accepted: List<AssetLinkStatement> = emptyList(),
)

internal fun PrivilegedApps.recordDenial(
    app: AssetLinkStatement,
    at: Instant,
): PrivilegedApps {
    val count = (denied[app]?.denialCount ?: 0) + 1
    val trimmed =
        (denied + (app to DeniedNativeAppInfo(at, count)))
            .entries
            .sortedByDescending { it.value.lastDeniedAt }
            .take(MAX_DENIED_ENTRIES)
            .associate { it.toPair() }
    return copy(denied = trimmed)
}

internal fun PrivilegedApps.approve(app: AssetLinkStatement): PrivilegedApps {
    val (matching, others) = accepted.partition { it.packageName == app.packageName }
    val fingerprints = app.fingerprints + matching.firstOrNull()?.fingerprints.orEmpty()
    return copy(denied = denied - app, accepted = others + AssetLinkStatement(app.packageName, fingerprints))
}

internal fun PrivilegedApps.dismiss(app: AssetLinkStatement): PrivilegedApps = copy(denied = denied - app)

internal fun PrivilegedApps.revoke(
    app: AssetLinkStatement,
    at: Instant,
): PrivilegedApps {
    if (app !in accepted) return this
    return copy(accepted = accepted - app).recordDenial(app, at)
}
