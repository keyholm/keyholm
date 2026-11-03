package app.keyholm.store.encrypted

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.dataStoreFile
import androidx.datastore.tink.AeadSerializer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val STORE_AAD_PREFIX = "keyholm.app/v1/store"
private const val ENCRYPTED_DIR = "encrypted"
private const val REENCRYPTED_SUFFIX = ".reencrypted"

internal fun encryptedStoreFile(
    context: Context,
    name: String,
): File = context.dataStoreFile("$ENCRYPTED_DIR/$name")

internal fun storeAad(name: String): ByteArray = "$STORE_AAD_PREFIX/$name".encodeToByteArray()

internal class EncryptedDataStore<T>(
    private val file: File,
    private val serializer: Serializer<T>,
    private val aad: ByteArray,
    private val keys: StoreKeys,
    private val dispatcher: CoroutineDispatcher,
) : DataStore<T> {
    private val deferred =
        DeferredDataStore(dispatcher) { scope ->
            DataStoreFactory.create(
                serializer = sealing(),
                scope = scope,
                produceFile = { file },
            )
        }

    private suspend fun sealing(): Serializer<T> = AeadSerializer(keys.aead(), serializer, aad)

    override val data: Flow<T> = deferred.data

    override suspend fun updateData(transform: suspend (t: T) -> T): T = deferred.updateData(transform)

    suspend fun close() = deferred.close()

    suspend fun reencrypt() =
        deferred.whileClosed {
            val sealing = sealing()
            withContext(dispatcher) {
                if (file.exists()) {
                    val value = file.inputStream().use { sealing.readFrom(it) }
                    val reencrypted = File(file.path + REENCRYPTED_SUFFIX)
                    FileOutputStream(reencrypted).use {
                        sealing.writeTo(value, it)
                        it.fd.sync()
                    }
                    Files.move(reencrypted.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
                }
            }
        }
}

internal fun <T> encryptedDataStore(
    context: Context,
    name: String,
    serializer: Serializer<T>,
    storeKeys: StoreKeys,
    dispatcher: CoroutineDispatcher,
): EncryptedDataStore<T> = EncryptedDataStore(encryptedStoreFile(context, name), serializer, storeAad(name), storeKeys, dispatcher)
