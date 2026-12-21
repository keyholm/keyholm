package app.keyholm.ui.main

import android.app.Application
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.keyholm.ctap.CredentialUser
import app.keyholm.ctap.WebAuthnAlgorithm
import app.keyholm.iconpack.IconPackController
import app.keyholm.iconpack.IconPackStorage
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.keystore.isAlgorithmAvailable
import app.keyholm.keystore.isSecureElementAvailable
import app.keyholm.keystore.isTeeAvailable
import app.keyholm.provider.isCredentialProviderEnabled
import app.keyholm.provider.setCredentialProviderComponentEnabled
import app.keyholm.settings.Settings
import app.keyholm.settings.SettingsController
import app.keyholm.settings.SettingsRepository
import app.keyholm.store.DeniedNativeAppKey
import app.keyholm.store.DeniedNativeAppRepository
import app.keyholm.store.DeniedNativeApps
import app.keyholm.store.MigrationPlaceholder
import app.keyholm.store.MigrationRepository
import app.keyholm.store.PasskeyRecord
import app.keyholm.store.PasskeyRepository
import app.keyholm.store.PrivilegedAppRepository
import app.keyholm.store.PrivilegedApps
import app.keyholm.store.StoredRecordException
import app.keyholm.store.encrypted.StoreProtection
import app.keyholm.store.isStoreLocked
import app.keyholm.store.isStoreUnrecoverable
import app.keyholm.store.writeStore
import app.keyholm.ui.common.ErrorMessages
import app.keyholm.ui.pxp.isPxpActivityEnabled
import app.keyholm.ui.pxp.setPxpActivityEnabled
import app.keyholm.util.logger
import app.keyholm.webauthn.AssetLinkStatement
import app.keyholm.webauthn.PrivilegedAllowlist
import app.keyholm.webauthn.parsePrivilegedAllowlist
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.keyholm.Application as KeyholmApplication

private const val STATE_STOP_TIMEOUT_MS = 5_000L
private const val MESSAGE_DEK_ROTATED = "Store encryption key rotated."

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>

    data object Failed : Loadable<Nothing>

    data class Loaded<T>(
        val value: T,
    ) : Loadable<T>
}

sealed interface Stored<out T> {
    data class Available<T>(
        val value: T,
    ) : Stored<T>

    data object Unavailable : Stored<Nothing>

    data object Unrecognized : Stored<Nothing>

    data object Unrecoverable : Stored<Nothing>

    data object Locked : Stored<Nothing>
}

data class DeviceStatus(
    val secureElement: Boolean,
    val tee: Boolean,
    val teeMlDsa: Boolean,
    val providerEnabled: Boolean,
    val biometricsEnrolled: Boolean,
    val pxpEnabled: Boolean,
)

enum class NativeAppExceptionAction { APPROVE, DISMISS, REVOKE }

enum class Lock { None, NeedPassword, NeedPrompt }

sealed interface MainUiState {
    data object Loading : MainUiState

    data class Ready(
        val locked: Lock,
        val device: DeviceStatus,
        val passkeys: Stored<List<PasskeyRecord>>,
        val migrationPlaceholders: Stored<List<MigrationPlaceholder>>,
        val nativeApps: Stored<DeniedNativeApps>,
        val privilegedApps: Stored<PrivilegedApps>,
        val details: PasskeyDetails,
        val settings: Settings,
        val pendingDeleteBatches: PendingDeleteBatches,
        val storeProtection: StoreProtection,
    ) : MainUiState
}

internal sealed interface RenameEvent {
    val undo: () -> Unit

    class Rp(
        val name: String,
        override val undo: () -> Unit,
    ) : RenameEvent

    class User(
        val user: CredentialUser,
        override val undo: () -> Unit,
    ) : RenameEvent
}

data class PendingDeleteBatches(
    val passkeys: List<PasskeyRecord>,
    val placeholders: List<MigrationPlaceholder>,
)

private data class SettingsState(
    val settings: Settings,
    val locked: Lock,
    val storeProtection: StoreProtection,
)

private data class StoresState(
    val passkeys: Stored<List<PasskeyRecord>>,
    val placeholders: Stored<List<MigrationPlaceholder>>,
    val nativeApps: Stored<DeniedNativeApps>,
    val privilegedApps: Stored<PrivilegedApps>,
)

class MainViewModel internal constructor(
    application: Application,
    private val dispatcher: CoroutineDispatcher,
    renderDispatcher: CoroutineDispatcher,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, Dispatchers.IO, Dispatchers.Default)

    private val log = logger()
    private val settingsRepo = SettingsRepository(application)
    private val passkeyRepo = PasskeyRepository(application)
    private val migrationRepo = MigrationRepository(application)
    private val deniedAppsRepo = DeniedNativeAppRepository(application)
    private val privilegedAppsRepo = PrivilegedAppRepository(application)
    private val iconPackStorage = IconPackStorage(application, dispatcher, renderDispatcher)
    private val storeKeys = getApplication<KeyholmApplication>().stores.storeKeys

    val errors: Flow<String>

    val reportError: (String) -> Unit

    init {
        val actionErrors = Channel<String>(Channel.BUFFERED)
        errors = actionErrors.receiveAsFlow()
        reportError = { actionErrors.trySend(it) }
    }

    private val renameEvents = Channel<RenameEvent>(Channel.BUFFERED)
    internal val renames: Flow<RenameEvent> = renameEvents.receiveAsFlow()

    private val refreshTicks = MutableStateFlow(0)

    private val deviceStatus: Flow<DeviceStatus> =
        refreshTicks.map {
            withContext(dispatcher) {
                val context = getApplication<Application>()
                val tee = isTeeAvailable(context)
                setCredentialProviderComponentEnabled(context, tee)
                DeviceStatus(
                    secureElement = isSecureElementAvailable(context),
                    tee = tee,
                    teeMlDsa = isAlgorithmAvailable(context, WebAuthnAlgorithm.ML_DSA_87),
                    providerEnabled = isCredentialProviderEnabled(context),
                    biometricsEnrolled =
                        BiometricManager.from(context).canAuthenticate(AuthenticatorPolicy.Biometric.promptMask) ==
                            BiometricManager.BIOMETRIC_SUCCESS,
                    pxpEnabled = isPxpActivityEnabled(context),
                )
            }
        }

    private fun <T> Flow<T>.stored(): Flow<Stored<T>> =
        map<T, Stored<T>> { Stored.Available(it) }.retryWhen { e, _ ->
            if (e.isStoreLocked()) log.w(e) { "store read failed, locked" } else log.e(e) { "store read failed" }
            emit(
                when {
                    e.isStoreLocked() -> Stored.Locked
                    e.isStoreUnrecoverable() -> Stored.Unrecoverable
                    e is StoredRecordException -> Stored.Unrecognized
                    else -> Stored.Unavailable
                },
            )
            refreshTicks.drop(1).first()
            true
        }

    private val storesState: Flow<StoresState> =
        combine(
            passkeyRepo.passkeys
                .onEach { pendingDeletes.dropMissing(it) }
                .map { it.asReversed() }
                .stored(),
            migrationRepo.placeholders.onEach { placeholderDeletes.dropMissing(it) }.stored(),
            deniedAppsRepo.nativeApps.stored(),
            privilegedAppsRepo.privilegedApps.stored(),
        ) { passkeys, placeholders, nativeApps, privilegedApps ->
            StoresState(passkeys, placeholders, nativeApps, privilegedApps)
        }

    val builtInPrivilegedApps: StateFlow<List<AssetLinkStatement>> =
        flow {
            val allowlist = PrivilegedAllowlist.load(application, dispatcher)
            emit(parsePrivilegedAllowlist(allowlist, userdebugBuild = Build.TYPE == "userdebug"))
        }.flowOn(dispatcher).stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    internal val lock =
        LockController(storeKeys, viewModelScope) {
            refresh()
            pendingDeletes.resume()
            placeholderDeletes.resume()
        }

    private val settingsState: Flow<SettingsState> =
        combine(settingsRepo.settings, lock.state, storeKeys.protection) { settings, lock, protection ->
            SettingsState(settings, effectiveLock(lock, settings.unlock.app), protection)
        }

    val pendingDeletes =
        PendingDeleteController(PasskeyPendingDeletes(passkeyRepo, dispatcher), viewModelScope, dispatcher, reportError)

    val placeholderDeletes =
        PendingDeleteController(PlaceholderPendingDeletes(migrationRepo), viewModelScope, dispatcher, reportError)

    val details = PasskeyDetailsController(application, passkeyRepo, privilegedAppsRepo, viewModelScope, dispatcher)

    val uiState: StateFlow<MainUiState> =
        combine(
            settingsState,
            storesState,
            deviceStatus,
            details.state,
            combine(pendingDeletes.batch, placeholderDeletes.batch, ::PendingDeleteBatches),
        ) { settingsState, stores, device, openDetails, pendingDeleteBatches ->
            MainUiState.Ready(
                locked = settingsState.locked,
                device = device,
                passkeys = stores.passkeys,
                migrationPlaceholders = stores.placeholders,
                nativeApps = stores.nativeApps,
                privilegedApps = stores.privilegedApps,
                details = openDetails,
                settings = settingsState.settings,
                pendingDeleteBatches = pendingDeleteBatches,
                storeProtection = settingsState.storeProtection,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STATE_STOP_TIMEOUT_MS),
            MainUiState.Loading,
        )

    val settings =
        SettingsController(settingsRepo, viewModelScope, deniedAppsRepo, privilegedAppsRepo, reportError)

    val imports = ImportReviewController(migrationRepo, passkeyRepo, viewModelScope)

    internal val password = PasswordController(storeKeys, viewModelScope, reportError, lock::settingPassword)

    val iconPacks = IconPackController(iconPackStorage, viewModelScope, reportError).also(::addCloseable)

    fun setPxpEnabled(enabled: Boolean) {
        viewModelScope.launch {
            withContext(dispatcher) { setPxpActivityEnabled(getApplication(), enabled) }
            refresh()
        }
    }

    private val _rotatingDek = MutableStateFlow(false)
    val rotatingDek: StateFlow<Boolean> = _rotatingDek

    fun rotateDek() {
        if (!_rotatingDek.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            val rotated = writeStore { getApplication<KeyholmApplication>().stores.rotateDek() }
            _rotatingDek.value = false
            reportError(if (rotated) MESSAGE_DEK_ROTATED else ErrorMessages.DEK_ROTATION_FAILED)
            refresh()
        }
    }

    fun refresh() {
        refreshTicks.update { it + 1 }
    }

    fun renameRp(
        record: PasskeyRecord,
        name: String,
    ) {
        setRpName(record, name)
        renameEvents.trySend(RenameEvent.Rp(name) { setRpName(record, record.rp.name) })
    }

    fun renameUser(
        record: PasskeyRecord,
        user: CredentialUser,
    ) {
        setUser(record, user.name, user.displayName)
        renameEvents.trySend(RenameEvent.User(user) { setUser(record, record.user.name, record.user.displayName) })
    }

    private fun setRpName(
        record: PasskeyRecord,
        name: String,
    ) {
        viewModelScope.launch {
            if (!writeStore { passkeyRepo.setRpName(record.credentialId, name) }) {
                reportError(ErrorMessages.UPDATE_FAILED)
            }
        }
    }

    private fun setUser(
        record: PasskeyRecord,
        name: String,
        displayName: String,
    ) {
        viewModelScope.launch {
            if (!writeStore { passkeyRepo.setUser(record.credentialId, name, displayName) }) {
                reportError(ErrorMessages.UPDATE_FAILED)
            }
        }
    }

    fun applyNativeAppException(
        key: DeniedNativeAppKey,
        action: NativeAppExceptionAction,
    ) {
        viewModelScope.launch {
            val applied =
                writeStore {
                    when (action) {
                        NativeAppExceptionAction.APPROVE -> deniedAppsRepo.accept(key)
                        NativeAppExceptionAction.DISMISS -> deniedAppsRepo.dismiss(key)
                        NativeAppExceptionAction.REVOKE -> deniedAppsRepo.revoke(key)
                    }
                }
            if (!applied) reportError(ErrorMessages.UPDATE_FAILED)
        }
    }

    fun applyPrivilegedApp(
        app: AssetLinkStatement,
        action: NativeAppExceptionAction,
    ) {
        viewModelScope.launch {
            val applied =
                writeStore {
                    when (action) {
                        NativeAppExceptionAction.APPROVE -> privilegedAppsRepo.accept(app)
                        NativeAppExceptionAction.DISMISS -> privilegedAppsRepo.dismiss(app)
                        NativeAppExceptionAction.REVOKE -> privilegedAppsRepo.revoke(app)
                    }
                }
            if (!applied) reportError(ErrorMessages.UPDATE_FAILED)
        }
    }
}
