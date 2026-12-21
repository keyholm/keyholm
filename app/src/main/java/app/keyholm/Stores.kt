package app.keyholm

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import app.keyholm.settings.SETTINGS_STORE_NAME
import app.keyholm.store.EncryptedStores
import app.keyholm.store.encrypted.StoreKeyRepository
import app.keyholm.store.proto.DeniedNativeAppsProto
import app.keyholm.store.proto.MigrationPlaceholdersProto
import app.keyholm.store.proto.PasskeyRecordsProto
import app.keyholm.store.proto.PrivilegedAppsProto

// One DataStore per file per process, owned by Application
class Stores(
    context: Context,
) {
    private val encryptedStores = EncryptedStores(context)

    internal val storeKeys: StoreKeyRepository = encryptedStores.storeKeys

    val passkeys: DataStore<PasskeyRecordsProto> = encryptedStores.passkeys

    val migrationPlaceholders: DataStore<MigrationPlaceholdersProto> = encryptedStores.migrationPlaceholders

    val deniedNativeApps: DataStore<DeniedNativeAppsProto> = encryptedStores.deniedNativeApps

    val privilegedApps: DataStore<PrivilegedAppsProto> = encryptedStores.privilegedApps

    val settings: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(SETTINGS_STORE_NAME) },
        )

    suspend fun rotateDek(): Result<Unit> = encryptedStores.rotateDek()

    fun close() = encryptedStores.close()
}
