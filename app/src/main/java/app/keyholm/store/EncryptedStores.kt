package app.keyholm.store

import android.content.Context
import androidx.datastore.core.CorruptionException
import app.keyholm.store.encrypted.EncryptedDataStore
import app.keyholm.store.encrypted.StoreKeyRepository
import app.keyholm.store.encrypted.encryptedDataStore
import app.keyholm.store.encrypted.exceptions.StoreKeyLostException
import app.keyholm.store.encrypted.exceptions.StoreLockedException
import app.keyholm.store.encrypted.exceptions.StoreUnlockRequiredException
import app.keyholm.store.proto.DeniedNativeAppsProto
import app.keyholm.store.proto.MigrationPlaceholdersProto
import app.keyholm.store.proto.PasskeyRecordsProto
import app.keyholm.store.proto.PrivilegedAppsProto
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

internal class EncryptedStores(
    context: Context,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val storeKeys = StoreKeyRepository(context)
    private val closing = CoroutineScope(dispatcher + SupervisorJob())
    private val rotating = Mutex()

    val passkeys: EncryptedDataStore<PasskeyRecordsProto> =
        encryptedDataStore(context, PASSKEY_STORE_FILE, PasskeyRecordsSerializer, storeKeys, dispatcher)

    val migrationPlaceholders: EncryptedDataStore<MigrationPlaceholdersProto> =
        encryptedDataStore(context, MIGRATION_STORE_FILE, MigrationPlaceholdersSerializer, storeKeys, dispatcher)

    val deniedNativeApps: EncryptedDataStore<DeniedNativeAppsProto> =
        encryptedDataStore(context, DENIED_NATIVE_APPS_STORE_FILE, DeniedNativeAppsSerializer, storeKeys, dispatcher)

    val privilegedApps: EncryptedDataStore<PrivilegedAppsProto> =
        encryptedDataStore(context, PRIVILEGED_APPS_STORE_FILE, PrivilegedAppsSerializer, storeKeys, dispatcher)

    suspend fun rotateDek(): Result<Unit> =
        try {
            rotating.withLock {
                storeKeys.addDek()
                passkeys.reencrypt()
                migrationPlaceholders.reencrypt()
                deniedNativeApps.reencrypt()
                privilegedApps.reencrypt()
                storeKeys.dropOldDeks()
            }
            Result.success(Unit)
        } catch (e: IOException) {
            Result.failure(e)
        }

    fun close() {
        closing.launch { closeStores() }
    }

    private suspend fun closeStores() {
        passkeys.close()
        migrationPlaceholders.close()
        deniedNativeApps.close()
        privilegedApps.close()
        storeKeys.lock()
    }
}

internal fun Throwable.isStoreLocked(): Boolean =
    generateSequence(this) { it.cause }.any { it is StoreLockedException || it is StoreUnlockRequiredException }

internal fun Throwable.isStoreUnrecoverable(): Boolean =
    generateSequence(this) { it.cause }.any { it is StoreKeyLostException || it is CorruptionException }
