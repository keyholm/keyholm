package app.keyholm.store.encrypted

import androidx.datastore.core.DataStoreFactory
import app.keyholm.keystore.StoreHmacKeyManager
import app.keyholm.keystore.StoreKeyKind
import app.keyholm.keystore.StoreKeyNotFound
import app.keyholm.store.encrypted.crypto.Argon2Cost
import app.keyholm.store.encrypted.crypto.DekWrapper
import arrow.core.Either
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal class SoftwareStoreHmacKeyManager : StoreHmacKeyManager {
    val keys = mutableMapOf<StoreKeyKind, SecretKeySpec>()

    override fun generate(kind: StoreKeyKind) {
        keys[kind] = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "HmacSHA256")
    }

    override fun hmac(kind: StoreKeyKind): Either<StoreKeyNotFound, Mac> {
        val key = keys[kind] ?: return Either.Left(StoreKeyNotFound)
        return Either.Right(Mac.getInstance("HmacSHA256").apply { init(key) })
    }

    override fun delete(kind: StoreKeyKind) {
        keys.remove(kind)
    }
}

internal fun softwareStoreKeyRepository(
    keysetFile: File,
    scope: CoroutineScope,
): StoreKeyRepository =
    StoreKeyRepository(
        DataStoreFactory.create(serializer = StoreKeysetSerializer, scope = scope, produceFile = { keysetFile }),
        DekWrapper(SoftwareStoreHmacKeyManager(), Dispatchers.IO),
        InMemoryDerivedKey(Argon2Cost(memoryKib = 1024, iterations = 1, parallelism = 1), Dispatchers.IO),
    )
