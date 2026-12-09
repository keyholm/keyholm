package app.keyholm.store

import android.content.Context
import androidx.datastore.core.CorruptionException
import app.keyholm.store.encrypted.EncryptedDataStore
import app.keyholm.store.encrypted.StoreKeyRepository
import app.keyholm.store.encrypted.encryptedDataStore
import app.keyholm.store.encrypted.exceptions.StoreKeyLostException
import app.keyholm.store.encrypted.exceptions.StoreLockedException
import app.keyholm.store.proto.DeniedNativeAppsProto
import app.keyholm.store.proto.MigrationPlaceholdersProto
import app.keyholm.store.proto.PasskeyRecordsProto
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
    private val storeKeys = StoreKeyRepository(context)
    private val closing = CoroutineScope(dispatcher + SupervisorJob())
    private val rotating = Mutex()

    val passkeys: EncryptedDataStore<PasskeyRecordsProto> =
        encryptedDataStore(context, PASSKEY_STORE_FILE, PasskeyRecordsSerializer, storeKeys, dispatcher)

    val migrationPlaceholders: EncryptedDataStore<MigrationPlaceholdersProto> =
        encryptedDataStore(context, MIGRATION_STORE_FILE, MigrationPlaceholdersSerializer, storeKeys, dispatcher)

    val deniedNativeApps: EncryptedDataStore<DeniedNativeAppsProto> =
        encryptedDataStore(context, DENIED_NATIVE_APPS_STORE_FILE, DeniedNativeAppsSerializer, storeKeys, dispatcher)

    suspend fun rotateDek(): Result<Unit> =
        try {
            rotating.withLock {
                storeKeys.addDek()
                passkeys.reencrypt()
                migrationPlaceholders.reencrypt()
                deniedNativeApps.reencrypt()
                storeKeys.dropOldDeks()
            }
            Result.success(Unit)
        } catch (e: IOException) {
            Result.failure(e)
        }

    fun close() {
        closing.launch {
            passkeys.close()
            migrationPlaceholders.close()
            deniedNativeApps.close()
        }
    }
}

internal fun Throwable.isStoreLocked(): Boolean = generateSequence(this) { it.cause }.any { it is StoreLockedException }

internal fun Throwable.isStoreUnrecoverable(): Boolean =
    generateSequence(this) { it.cause }.any { it is StoreKeyLostException || it is CorruptionException }
