package app.keyholm.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.keyholm.Application
import app.keyholm.authenticator.AlgorithmPreference
import app.keyholm.authenticator.IdentityPreference
import app.keyholm.authenticator.MlDsaSupport
import app.keyholm.ctap.AlgorithmFamily
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.store.encrypted.StoreProtection
import app.keyholm.webauthn.NativeAppTrust
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.io.IOException

internal const val SETTINGS_STORE_NAME = "settings"

internal object SettingsKeys {
    val deviceBoundWarningDismissed = booleanPreferencesKey("device_bound_warning_dismissed")
    val identityPreference = stringPreferencesKey("identity_preference")
    val createAuthenticators = stringPreferencesKey("create_authenticators")
    val invalidateOnBiometricEnrollment = booleanPreferencesKey("invalidate_on_biometric_enrollment")
    val compactView = booleanPreferencesKey("compact_view")
    val preferRpName = booleanPreferencesKey("prefer_rp_name")
    val appLock = booleanPreferencesKey("app_lock")
    val requireUnlock = booleanPreferencesKey("require_unlock")
    val enabledFamilies = stringSetPreferencesKey("enabled_families")
    val preferredAlgorithm = stringPreferencesKey("preferred_algorithm")
    val fallbackAlgorithm = stringPreferencesKey("fallback_algorithm")
    val mlDsaSupport = stringPreferencesKey("ml_dsa_support")
    val nativeAppTrust = stringPreferencesKey("native_app_trust")
}

data class Settings(
    val deviceBoundWarningDismissed: Boolean,
    val identityPreference: IdentityPreference,
    val createAuthenticators: AuthenticatorPolicy,
    val invalidateOnBiometricEnrollment: Boolean,
    val compactView: Boolean,
    val preferRpName: Boolean,
    val unlock: UnlockPolicy,
    val enabledFamilies: Set<AlgorithmFamily>,
    val preferredAlgorithm: AlgorithmPreference,
    val fallbackAlgorithm: AlgorithmPreference,
    val mlDsaSupport: MlDsaSupport,
    val nativeAppTrust: NativeAppTrust,
)

class SettingsRepository(
    context: Context,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    internal val dataStore = (appContext as Application).stores.settings

    val settings: Flow<Settings> =
        combine(
            dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e },
            (appContext as Application).stores.storeKeys.protection,
        ) { preferences, protection ->
            preferences.toSettings(appContext, dispatcher, protection)
        }.flowOn(dispatcher)
}

internal suspend fun Preferences.toSettings(
    context: Context,
    dispatcher: CoroutineDispatcher,
    protection: StoreProtection,
): Settings =
    Settings(
        deviceBoundWarningDismissed = this[SettingsKeys.deviceBoundWarningDismissed] ?: false,
        identityPreference = decodeIdentityPreference(this[SettingsKeys.identityPreference]),
        createAuthenticators = decodeAuthenticatorPolicy(this[SettingsKeys.createAuthenticators]),
        invalidateOnBiometricEnrollment = this[SettingsKeys.invalidateOnBiometricEnrollment] ?: true,
        compactView = this[SettingsKeys.compactView] ?: false,
        preferRpName = this[SettingsKeys.preferRpName] ?: false,
        unlock = toUnlockPolicy(protection),
        enabledFamilies = decodeEnabledFamilies(this[SettingsKeys.enabledFamilies]),
        preferredAlgorithm = decodeAlgorithmPreference(this[SettingsKeys.preferredAlgorithm]),
        fallbackAlgorithm = decodeAlgorithmPreference(this[SettingsKeys.fallbackAlgorithm]),
        mlDsaSupport = decodeMlDsaSupport(this[SettingsKeys.mlDsaSupport]),
        nativeAppTrust = decodeNativeAppTrust(this[SettingsKeys.nativeAppTrust], context, dispatcher),
    )
