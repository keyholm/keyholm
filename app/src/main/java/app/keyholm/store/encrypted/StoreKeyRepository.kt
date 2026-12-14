package app.keyholm.store.encrypted

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import app.keyholm.keystore.HardwareHmacKeyManager
import app.keyholm.keystore.StoreKeyKind
import app.keyholm.store.encrypted.crypto.Argon2Cost
import app.keyholm.store.encrypted.crypto.DekWrapper
import app.keyholm.store.encrypted.crypto.currentDekOnly
import app.keyholm.store.encrypted.crypto.withNewDek
import app.keyholm.store.encrypted.exceptions.StoreKeyLostException
import app.keyholm.util.logger
import arrow.core.Either
import com.google.crypto.tink.KeysetHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.security.GeneralSecurityException

internal const val STORE_KEYSET_FILE = "store_keyset.pb"

internal class StoreKeyRepository(
    private val dataStore: DataStore<StoredKeyset>,
    private val wrapping: DekWrapper,
    private val inMemoryDerivedKey: InMemoryDerivedKey,
) : StoreKeys {
    constructor(context: Context) : this(
        DataStoreFactory.create(serializer = StoreKeysetSerializer, produceFile = { context.dataStoreFile(STORE_KEYSET_FILE) }),
        DekWrapper(HardwareHmacKeyManager(), Dispatchers.IO),
        InMemoryDerivedKey(Argon2Cost(memoryKib = 65_536, iterations = 3, parallelism = 1), Dispatchers.Default),
    )

    private val log = logger()
    private val passwordMutex = Mutex()
    private val sealer = KeysetSealer(wrapping, inMemoryDerivedKey)

    val protection: Flow<StoreProtection> =
        dataStore.data.map {
            when (it) {
                StoredKeyset.None, is StoredKeyset.Device -> StoreProtection.Device
                is StoredKeyset.Password -> StoreProtection.Password
            }
        }

    val status: Flow<StoreStatus> =
        combine(protection, inMemoryDerivedKey.present) { protection, present ->
            when (protection) {
                StoreProtection.Device -> StoreStatus.Open
                StoreProtection.Password -> if (present) StoreStatus.Open else StoreStatus.Locked
            }
        }

    override suspend fun keyset(): KeysetHandle = passwordMutex.withLock { open(dataStore.data.first()) }

    suspend fun unlock(password: CharArray): Either<PasswordFailure, Unit> =
        try {
            passwordMutex.withLock {
                val stored = dataStore.data.first() as? StoredKeyset.Password ?: return Either.Left(PasswordFailure.Failed)
                val derivedKey = inMemoryDerivedKey.kdfForUnlock(password, stored.argon2Salt.toByteArray(), stored.cost)
                try {
                    val wrappingKey =
                        try {
                            wrapping.derive(StoreKeyKind.Password, derivedKey)
                        } catch (e: StoreKeyLostException) {
                            log.e(e) { "the password store key is lost" }
                            return Either.Left(PasswordFailure.KeyLost)
                        }
                    wrapping.openKeyset(stored.keyset, wrappingKey)
                    inMemoryDerivedKey.keepInMemory(derivedKey.copyOf())
                    Either.Right(Unit)
                } catch (e: StoreKeyLostException) {
                    log.w(e) { "the password didn't open the keyset" }
                    Either.Left(PasswordFailure.WrongPassword)
                } finally {
                    derivedKey.fill(0)
                }
            }
        } catch (e: IOException) {
            log.e(e) { "couldn't unlock the stores" }
            Either.Left(PasswordFailure.Failed)
        } finally {
            password.fill('\u0000')
        }

    suspend fun setPassword(password: NewPassword): Either<PasswordFailure, Unit> =
        passwordMutex.withLock {
            try {
                val keyset = open(dataStore.data.first())
                val noPasswordYet = dataStore.data.first() !is StoredKeyset.Password
                if (noPasswordYet) wrapping.generateKey(StoreKeyKind.Password)
                val salt = wrapping.newSalt()
                val derivedKey = inMemoryDerivedKey.kdfForNewPassword(password.chars, salt.toByteArray())
                val sealed = wrapping.sealKeyset(keyset, wrapping.derive(StoreKeyKind.Password, derivedKey))
                inMemoryDerivedKey.keepInMemory(derivedKey)
                try {
                    dataStore.updateData { StoredKeyset.Password(salt, inMemoryDerivedKey.cost, sealed) }
                } catch (e: IOException) {
                    inMemoryDerivedKey.forget()
                    throw e
                }
                if (noPasswordYet) wrapping.deleteKey(StoreKeyKind.Basic)
                Either.Right(Unit)
            } catch (e: IOException) {
                log.e(e) { "couldn't set the password" }
                Either.Left(PasswordFailure.Failed)
            } catch (e: GeneralSecurityException) {
                log.e(e) { "couldn't set the password" }
                Either.Left(PasswordFailure.Failed)
            } finally {
                password.chars.fill('\u0000')
            }
        }

    suspend fun removePassword(): Either<PasswordFailure, Unit> =
        passwordMutex.withLock {
            try {
                val noPassword = dataStore.data.first() !is StoredKeyset.Password
                if (noPassword) return Either.Left(PasswordFailure.Failed)
                val keyset = open(dataStore.data.first())
                wrapping.generateKey(StoreKeyKind.Basic)
                val salt = wrapping.newSalt()
                val sealed = wrapping.sealKeyset(keyset, wrapping.derive(StoreKeyKind.Basic, salt.toByteArray()))
                dataStore.updateData { StoredKeyset.Device(salt, sealed) }
                wrapping.deleteKey(StoreKeyKind.Password)
                inMemoryDerivedKey.forget()
                Either.Right(Unit)
            } catch (e: IOException) {
                log.e(e) { "couldn't remove the password" }
                Either.Left(PasswordFailure.Failed)
            } catch (e: GeneralSecurityException) {
                log.e(e) { "couldn't remove the password" }
                Either.Left(PasswordFailure.Failed)
            }
        }

    fun lock() = inMemoryDerivedKey.forget()

    suspend fun addDek() {
        passwordMutex.withLock { dataStore.updateData { sealer.rekeyed(it, KeysetHandle::withNewDek) } }
    }

    suspend fun dropOldDeks() {
        passwordMutex.withLock { dataStore.updateData { sealer.rekeyed(it, KeysetHandle::currentDekOnly) } }
    }

    private suspend fun open(stored: StoredKeyset): KeysetHandle =
        when (stored) {
            StoredKeyset.None -> open(createKeyset())
            is StoredKeyset.Device -> sealer.open(stored)
            is StoredKeyset.Password -> sealer.open(stored)
        }

    // Creates the keyset on first use
    private suspend fun createKeyset(): StoredKeyset =
        dataStore.updateData {
            if (it ==
                StoredKeyset.None
            ) {
                sealer.newDeviceKeyset()
            } else {
                it
            }
        }
}
