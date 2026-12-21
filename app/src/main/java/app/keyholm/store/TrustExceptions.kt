package app.keyholm.store

import android.content.Context
import app.keyholm.webauthn.NativeAppTrust
import app.keyholm.webauthn.TrustDenial
import app.keyholm.webauthn.TrustPolicy
import kotlinx.coroutines.flow.first

internal class TrustExceptions(
    private val nativeApps: DeniedNativeAppRepository,
    private val privilegedApps: PrivilegedAppRepository,
) {
    constructor(context: Context) : this(DeniedNativeAppRepository(context), PrivilegedAppRepository(context))

    suspend fun policy(trust: NativeAppTrust): TrustPolicy? =
        readStore { TrustPolicy(trust, nativeApps.accepted.first(), privilegedApps.accepted.first()) }

    suspend fun record(denial: TrustDenial): Result<Unit> =
        when (denial) {
            is TrustDenial.NativeApp -> {
                val ref = denial.ref
                nativeApps.record(ref.rpId, ref.packageName, ref.certFingerprints)
            }

            is TrustDenial.PrivilegedApp -> {
                privilegedApps.record(denial.app)
            }

            is TrustDenial.Other -> {
                Result.success(Unit)
            }
        }
}
