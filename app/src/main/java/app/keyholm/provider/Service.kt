package app.keyholm.provider

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.domerrors.EncodingError
import androidx.credentials.exceptions.publickeycredential.GetPublicKeyCredentialDomException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import app.keyholm.Application
import app.keyholm.R
import app.keyholm.authenticator.AlgorithmNegotiation
import app.keyholm.authenticator.availableFamilies
import app.keyholm.authenticator.availableMlDsaSupport
import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.WebAuthnAlgorithm
import app.keyholm.settings.Settings
import app.keyholm.settings.SettingsRepository
import app.keyholm.settings.UnlockRequirement
import app.keyholm.store.PasskeyRepository
import app.keyholm.store.PasskeySummary
import app.keyholm.store.encrypted.StoreStatus
import app.keyholm.store.readStore
import app.keyholm.util.logger
import app.keyholm.webauthn.CreationOptions
import app.keyholm.webauthn.NativeAppTrust
import app.keyholm.webauthn.TrustMode
import app.keyholm.webauthn.attestationRequested
import app.keyholm.webauthn.mode
import app.keyholm.webauthn.parseCreationOptions
import app.keyholm.webauthn.requestedAlgorithms
import app.keyholm.webauthn.toTrust
import arrow.core.NonEmptyList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

private const val REQUEST_CODE = 0
private const val SCHEME = "keyholm"
private const val CREDENTIALS = "credentials"
private const val UNLOCK_ENTRY_TITLE = "Keyholm"
private const val EXTRA_PREFER_RP_NAME = "app.keyholm.extra.PREFER_RP_NAME"
private const val EXTRA_NATIVE_APP_TRUST = "app.keyholm.extra.NATIVE_APP_TRUST"
private const val CROSS_PLATFORM_ATTACHMENT = "cross-platform"

internal fun credentialUri(credentialId: CredentialId): Uri =
    Uri
        .Builder()
        .scheme(SCHEME)
        .authority(CREDENTIALS)
        .appendPath(credentialId.b64)
        .build()

internal fun Intent.putPreferRpName(prefer: Boolean): Intent = putExtra(EXTRA_PREFER_RP_NAME, prefer)

internal fun Intent.preferRpName(): Boolean {
    check(hasExtra(EXTRA_PREFER_RP_NAME)) { "the intent carries no RP name preference" }
    return getBooleanExtra(EXTRA_PREFER_RP_NAME, false)
}

internal fun Intent.putNativeAppTrust(trust: NativeAppTrust): Intent = putExtra(EXTRA_NATIVE_APP_TRUST, trust.mode().name)

internal suspend fun Intent.nativeAppTrust(
    context: Context,
    dispatcher: CoroutineDispatcher,
): NativeAppTrust {
    val stored = checkNotNull(getStringExtra(EXTRA_NATIVE_APP_TRUST)) { "the intent carries no native app trust" }
    return named(EXTRA_NATIVE_APP_TRUST, stored, TrustMode.entries).toTrust(context, dispatcher)
}

internal fun Intent.credentialId(): CredentialId =
    CredentialId(
        checkNotNull(data?.lastPathSegment) {
            "the sign-in intent carries no credential URI"
        },
    )

class Service internal constructor(
    private val dispatcher: CoroutineDispatcher,
) : CredentialProviderService() {
    constructor() : this(Dispatchers.IO)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val passkeyRepo by lazy { PasskeyRepository(applicationContext) }
    private val getEntries by lazy { GetCredentialEntries(applicationContext, dispatcher) }
    private val settingsRepo by lazy { SettingsRepository(applicationContext) }
    private val stores by lazy { (applicationContext as Application).stores }
    private val log = logger()

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>,
    ) {
        if (request !is BeginCreatePublicKeyCredentialRequest) {
            callback.onError(CreateCredentialNoCreateOptionException())
            return
        }

        val job =
            scope.launch {
                val settings = settingsRepo.settings.first()
                val options =
                    try {
                        parseCreationOptions(request.requestJson)
                    } catch (e: SerializationException) {
                        log.e(e) { "couldn't parse the request JSON" }
                        callback.onResult(BeginCreateCredentialResponse(emptyList()))
                        return@launch
                    }
                if (options.authenticatorSelection?.authenticatorAttachment == CROSS_PLATFORM_ATTACHMENT) {
                    callback.onResult(BeginCreateCredentialResponse(emptyList()))
                    return@launch
                }
                val algorithms = offeredAlgorithms(options, settings)
                if (algorithms == null) {
                    callback.onResult(BeginCreateCredentialResponse(emptyList()))
                    return@launch
                }
                val offer =
                    CreationOffer(
                        algorithms = algorithms,
                        attestation = offeredAttestation(options),
                        identity = settings.identityPreference,
                        authenticators = settings.createAuthenticators,
                        invalidateOnBiometricEnrollment = settings.invalidateOnBiometricEnrollment,
                        nativeAppTrust = settings.nativeAppTrust,
                    )
                val summary =
                    if (stores.storeKeys.status.first() == StoreStatus.Locked) {
                        null
                    } else {
                        try {
                            readStore { passkeyRepo.summary() }
                        } finally {
                            stores.close()
                        } ?: run {
                            callback.onResult(BeginCreateCredentialResponse(emptyList()))
                            return@launch
                        }
                    }
                val entry = buildCreateEntry(offer, settings.preferRpName, summary)
                callback.onResult(BeginCreateCredentialResponse(listOf(entry)))
            }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    private fun offeredAlgorithms(
        options: CreationOptions,
        settings: Settings,
    ): NonEmptyList<WebAuthnAlgorithm>? =
        AlgorithmNegotiation.offeredAlgorithms(
            requested = options.requestedAlgorithms(),
            enabled = availableFamilies(applicationContext, settings.enabledFamilies),
            preferred = settings.preferredAlgorithm,
            fallback = settings.fallbackAlgorithm,
            mlDsa = availableMlDsaSupport(applicationContext, settings.mlDsaSupport),
        )

    private fun offeredAttestation(options: CreationOptions): AttestationOffer =
        if (attestationRequested(options.attestation)) AttestationOffer.Ask else AttestationOffer.NotRequested

    private fun buildCreateEntry(
        offer: CreationOffer,
        preferRpName: Boolean,
        summary: PasskeySummary?,
    ): CreateEntry {
        val algorithm = offer.algorithms.singleOrNull()
        val algorithmName =
            if (algorithm != null) {
                "${algorithm.displayName} device-bound" +
                    (if (algorithm == WebAuthnAlgorithm.ES256) " (dedicated secure hardware)" else "")
            } else {
                "Device-bound passkey"
            }
        return CreateEntry(
            accountName = algorithmName,
            description = "Keyholm generates passkeys that never leave the device.",
            pendingIntent =
                pendingIntent(app.keyholm.ui.createpasskey.Activity::class.java, offer.toUri()) {
                    putPreferRpName(preferRpName)
                },
            icon = Icon.createWithResource(applicationContext, R.mipmap.ic_launcher),
            isAutoSelectAllowed = true,
            publicKeyCredentialCount = summary?.count,
            totalCredentialCount = summary?.count,
            lastUsedTime = summary?.lastUsedTime,
        )
    }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>,
    ) {
        val job =
            scope.launch {
                val needsUnlock =
                    when (
                        settingsRepo.settings
                            .first()
                            .unlock.passkeys
                    ) {
                        UnlockRequirement.Password -> stores.storeKeys.status.first() == StoreStatus.Locked
                        UnlockRequirement.Device -> true
                        UnlockRequirement.None -> false
                    }
                if (needsUnlock) {
                    callback.onResult(
                        BeginGetCredentialResponse(
                            authenticationActions =
                                listOf(
                                    AuthenticationAction(UNLOCK_ENTRY_TITLE, unlockPendingIntent(applicationContext)),
                                ),
                        ),
                    )
                    return@launch
                }
                val entries =
                    try {
                        val records =
                            readStore { passkeyRepo.activePasskeys.first() } ?: run {
                                callback.onError(GetCredentialInterruptedException())
                                return@launch
                            }
                        getEntries.of(request, records)
                    } finally {
                        stores.close()
                    }
                if (entries == null) {
                    callback.onError(
                        GetPublicKeyCredentialDomException(
                            EncodingError(),
                            "requestJson is not valid request options",
                        ),
                    )
                    return@launch
                }
                callback.onResult(BeginGetCredentialResponse(entries))
            }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>,
    ) {
        callback.onResult(null)
    }

    private fun pendingIntent(
        target: Class<*>,
        data: Uri,
        extras: Intent.() -> Unit = {},
    ): PendingIntent =
        PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE,
            Intent(applicationContext, target).setData(data).apply(extras),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
