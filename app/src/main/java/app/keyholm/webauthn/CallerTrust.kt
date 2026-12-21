package app.keyholm.webauthn

import android.content.Context
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.credentials.provider.CallingAppInfo
import app.keyholm.ctap.ClientDataHash
import app.keyholm.ctap.RpId
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.util.B64
import app.keyholm.util.sha256
import arrow.core.Either
import arrow.core.NonEmptySet
import arrow.core.toNonEmptySetOrNull
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.Locale

private const val ALLOWLIST_FILE = "privileged_allowlist.json"

private val log = Logger.withTag("app.keyholm.webauthn.CallerTrust")

sealed interface Caller {
    data object Untrusted : Caller

    sealed interface Trusted : Caller

    sealed interface Privileged : Trusted {
        data class Client(
            val hash: ClientDataHash,
        ) : Privileged

        data class Origin(
            val origin: String,
        ) : Privileged
    }

    data class Normal(
        val origin: String,
    ) : Trusted
}

internal sealed interface TrustDenial {
    val message: String

    data class NativeApp(
        override val message: String,
        val ref: DeniedNativeAppRef,
    ) : TrustDenial

    data class PrivilegedApp(
        override val message: String,
        val app: AssetLinkStatement,
    ) : TrustDenial

    data class Other(
        override val message: String,
    ) : TrustDenial
}

internal data class TrustPolicy(
    val trust: NativeAppTrust,
    val userAccepted: Map<RpId, List<AssetLinkStatement>>,
    val privileged: List<AssetLinkStatement>,
)

internal data class DeniedNativeAppRef(
    val rpId: RpId,
    val packageName: PackageName,
    val certFingerprints: NonEmptySet<CertFingerprint>,
)

internal fun List<AssetLinkStatement>.grantsCaller(
    packageName: PackageName,
    signingInfo: SigningInfo,
): Boolean = any { it.packageName == packageName && signerFingerprintsMatch(signingInfo, it.fingerprints) }

internal enum class GrantSource { User, Community, None }

internal fun Caller.applyNativeAppTrust(
    trust: NativeAppTrust,
    ref: DeniedNativeAppRef,
    grant: GrantSource,
): Either<TrustDenial, Caller.Trusted> =
    when (this) {
        is Caller.Untrusted -> Either.Left(TrustDenial.Other(ErrorMessages.CALLER_UNVERIFIED))
        is Caller.Normal -> nativeAppTrustDecision(trust, ref, grant)
        is Caller.Privileged -> Either.Right(this)
    }

private fun Caller.Normal.nativeAppTrustDecision(
    trust: NativeAppTrust,
    ref: DeniedNativeAppRef,
    grant: GrantSource,
): Either<TrustDenial, Caller.Trusted> {
    if (grant == GrantSource.User) return Either.Right(this)
    return when (trust) {
        is NativeAppTrust.Community -> {
            if (grant == GrantSource.Community) {
                Either.Right(this)
            } else {
                Either.Left(TrustDenial.NativeApp(ErrorMessages.CALLER_UNVERIFIED, ref))
            }
        }
    }
}

fun CallingAppInfo.androidOrigin(): String {
    val signers = signingInfo.apkContentsSigners.orEmpty()
    check(signers.isNotEmpty()) { "calling app $packageName has no APK signers" }
    val certHash = sha256(signers[0].toByteArray())
    return "android:apk-key-hash:${B64.enc(certHash)}"
}

fun CallingAppInfo.resolveCaller(
    privilegedAllowlistJson: String,
    providedHash: ClientDataHash?,
): Caller =
    try {
        val webOrigin = getOrigin(privilegedAllowlistJson)
        when {
            webOrigin == null -> Caller.Normal(androidOrigin())
            providedHash != null -> Caller.Privileged.Client(providedHash)
            else -> Caller.Privileged.Origin(webOrigin)
        }
    } catch (e: IllegalStateException) {
        log.w(e) { "resolveCaller failed, treating caller as untrusted" }
        Caller.Untrusted
    }

internal suspend fun Context.resolveTrustDecision(
    callingAppInfo: CallingAppInfo,
    rpId: RpId,
    policy: TrustPolicy,
    dispatcher: CoroutineDispatcher,
    providedHash: ClientDataHash? = null,
): Either<TrustDenial, Caller.Trusted> {
    val allowlist = PrivilegedAllowlist.load(applicationContext, dispatcher)
    val pkg = PackageName(callingAppInfo.packageName)
    val signingInfo = callingAppInfo.signingInfo
    val builtIn = callingAppInfo.resolveCaller(allowlist, providedHash)
    val userPrivileged = policy.privileged.firstOrNull { it.packageName == pkg }
    val caller =
        if (builtIn is Caller.Untrusted && userPrivileged != null) {
            callingAppInfo.resolveCaller(userPrivileged.toPrivilegedAllowlist(), providedHash)
        } else {
            builtIn
        }
    if (caller is Caller.Untrusted && callingAppInfo.isOriginPopulated()) {
        val fingerprints =
            privilegedSignerFingerprints(signingInfo)
                ?: return Either.Left(TrustDenial.Other(ErrorMessages.CALLER_UNVERIFIED))
        return Either.Left(
            TrustDenial.PrivilegedApp(ErrorMessages.CALLER_UNVERIFIED, AssetLinkStatement(pkg, fingerprints)),
        )
    }
    val communityLinks =
        when (val trust = policy.trust) {
            is NativeAppTrust.Community -> trust.assetLinksByDomain
        }
    val grant =
        when {
            policy.userAccepted[rpId]?.grantsCaller(pkg, signingInfo) == true -> GrantSource.User
            communityLinks[rpId]?.grantsCaller(pkg, signingInfo) == true -> GrantSource.Community
            else -> GrantSource.None
        }
    val fingerprints =
        callerSignerFingerprints(signingInfo) ?: return Either.Left(TrustDenial.Other(ErrorMessages.CALLER_UNVERIFIED))
    return caller.applyNativeAppTrust(policy.trust, DeniedNativeAppRef(rpId, pkg, fingerprints), grant)
}

object PrivilegedAllowlist {
    @Volatile
    private var json: String? = null

    suspend fun load(
        context: Context,
        dispatcher: CoroutineDispatcher,
    ): String =
        json ?: withContext(dispatcher) {
            context.applicationContext.assets
                .open(ALLOWLIST_FILE)
                .use { it.readBytes().toString(Charsets.UTF_8) }
        }.also { json = it }
}

private fun ByteArray.toColonHex(): String = joinToString(":") { "%02X".format(Locale.ROOT, it) }

internal fun Signature.fingerprint(): CertFingerprint = CertFingerprint.of(sha256(toByteArray()).toColonHex())

fun callerSignerFingerprints(signingInfo: SigningInfo): NonEmptySet<CertFingerprint>? {
    val signers = signingInfo.apkContentsSigners.orEmpty().asList()
    val relevant = if (signingInfo.hasMultipleSigners()) signers else signers.take(1)
    return relevant.mapTo(mutableSetOf()) { it.fingerprint() }.toNonEmptySetOrNull()
}

fun signerFingerprintsMatch(
    signingInfo: SigningInfo,
    expected: Set<CertFingerprint>,
): Boolean =
    if (signingInfo.hasMultipleSigners()) {
        val signerHashes = callerSignerFingerprints(signingInfo)
        signerHashes != null && expected.containsAll(signerHashes)
    } else {
        signingInfo.signingCertificateHistory.orEmpty().any { it.fingerprint() in expected }
    }
