package app.keyholm.store.encrypted

import android.app.Application
import androidx.datastore.core.DataStoreFactory
import app.keyholm.keystore.StoreHmacKeyManager
import app.keyholm.keystore.StoreKeyKind
import app.keyholm.store.encrypted.crypto.Argon2Cost
import app.keyholm.store.encrypted.crypto.DekWrapper
import app.keyholm.store.encrypted.exceptions.StoreKeyLostException
import app.keyholm.store.encrypted.exceptions.StoreUnlockRequiredException
import app.keyholm.store.proto.StoreKeysetProto
import arrow.core.Either
import com.google.common.truth.Truth.assertThat
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.aead.AesGcmKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.security.GeneralSecurityException

private val PLAINTEXT = "records".encodeToByteArray()
private val AAD = "vault/passkeys.pb".encodeToByteArray()
private const val PASSWORD = "correct horse"
private val TEST_COST = Argon2Cost(memoryKib = 1024, iterations = 1, parallelism = 1)

@RunWith(RobolectricTestRunner::class)
class StoreKeyRepositoryTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val scopes = mutableListOf<CoroutineScope>()
    private val dir = File(context.cacheDir, "store_keys_${System.nanoTime()}")
    private val keysetFile = File(dir, "store_keyset.pb")

    @After
    fun tearDown() = endProcess()

    // A repository over the same files stands in for a new process
    private fun process(hmacKey: StoreHmacKeyManager): StoreKeyRepository {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes.add(it) }
        val dataStore = DataStoreFactory.create(serializer = StoreKeysetSerializer, scope = scope, produceFile = { keysetFile })
        return StoreKeyRepository(dataStore, DekWrapper(hmacKey, Dispatchers.IO), InMemoryDerivedKey(TEST_COST, Dispatchers.IO))
    }

    private fun newPassword(password: String = PASSWORD) = NewPassword(password.toCharArray())

    private fun endProcess() =
        runBlocking<Unit> {
            scopes.forEach { it.cancel() }
            scopes.forEach { it.coroutineContext.job.join() }
            scopes.clear()
        }

    @Test
    fun keysAreStableAcrossProcesses() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val sealed = process(hmacKey).aead().encrypt(PLAINTEXT, AAD)
            endProcess()

            assertThat(process(hmacKey).aead().decrypt(sealed, AAD)).isEqualTo(PLAINTEXT)
        }

    @Test
    fun dekIsNotStoredInPlaintext() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            process(hmacKey).aead()
            endProcess()

            val stored = keysetFile.readBytes()
            val device = StoreKeysetProto.parseFrom(stored).device
            val wrapper = DekWrapper(hmacKey, Dispatchers.IO)
            val keyset = wrapper.openKeyset(device.keyset, wrapper.derive(StoreKeyKind.Basic, device.salt.toByteArray()))
            val dek = (keyset.primary.key as AesGcmKey).keyBytes.toByteArray(InsecureSecretKeyAccess.get())

            assertThat(stored.asList().windowed(dek.size).none { it == dek.asList() }).isTrue()
        }

    @Test
    fun rotationReplacesTheDek() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val keys = process(hmacKey)
            val sealedBefore = keys.aead().encrypt(PLAINTEXT, AAD)

            keys.addDek()
            val both = keys.aead()
            assertThat(both.decrypt(sealedBefore, AAD)).isEqualTo(PLAINTEXT)
            val sealedAfter = both.encrypt(PLAINTEXT, AAD)

            keys.dropOldDeks()
            endProcess()
            val rotated = process(hmacKey).aead()
            assertThat(rotated.decrypt(sealedAfter, AAD)).isEqualTo(PLAINTEXT)
            assertThat(runCatching { rotated.decrypt(sealedBefore, AAD) }.exceptionOrNull())
                .isInstanceOf(GeneralSecurityException::class.java)
        }

    @Test
    fun keysetNeedsTheKeystoreKey() {
        val hmacKey = SoftwareStoreHmacKeyManager()
        runBlocking {
            process(hmacKey).aead()
        }
        endProcess()
        hmacKey.generate(StoreKeyKind.Basic)

        val result =
            runCatching {
                runBlocking {
                    process(hmacKey).aead()
                }
            }

        assertThat(result.exceptionOrNull()).isInstanceOf(StoreKeyLostException::class.java)
    }

    @Test
    fun missingKeystoreKeyIsLost() {
        val hmacKey = SoftwareStoreHmacKeyManager()
        runBlocking {
            process(hmacKey).aead()
        }
        endProcess()
        hmacKey.keys.clear()

        val result =
            runCatching {
                runBlocking {
                    process(hmacKey).aead()
                }
            }

        assertThat(result.exceptionOrNull()).isInstanceOf(StoreKeyLostException::class.java)
    }

    @Test
    fun addingPasswordKeepsKeysetAndDeletesDeviceKey() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val repo = process(hmacKey)
            val sealed = repo.aead().encrypt(PLAINTEXT, AAD)

            assertThat(repo.setPassword(newPassword())).isEqualTo(Either.Right(Unit))
            assertThat(hmacKey.keys.keys).containsExactly(StoreKeyKind.Password)
            assertThat(repo.protection.first()).isEqualTo(StoreProtection.Password)
            assertThat(repo.aead().decrypt(sealed, AAD)).isEqualTo(PLAINTEXT)
            endProcess()

            val next = process(hmacKey)
            assertThat(next.unlock(PASSWORD.toCharArray())).isEqualTo(Either.Right(Unit))
            assertThat(next.aead().decrypt(sealed, AAD)).isEqualTo(PLAINTEXT)
        }

    @Test
    fun lostPasswordKeyIsReported() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            process(hmacKey).setPassword(newPassword())
            endProcess()
            hmacKey.delete(StoreKeyKind.Password)

            val next = process(hmacKey)
            assertThat(next.unlock(PASSWORD.toCharArray())).isEqualTo(Either.Left(PasswordFailure.KeyLost))
            assertThat(next.status.first()).isEqualTo(StoreStatus.Locked)
        }

    @Test
    fun wrongPasswordIsRefused() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            process(hmacKey).setPassword(newPassword())
            endProcess()

            val next = process(hmacKey)
            assertThat(next.unlock("wrong".toCharArray())).isEqualTo(Either.Left(PasswordFailure.WrongPassword))
            assertThat(next.status.first()).isEqualTo(StoreStatus.Locked)
        }

    @Test
    fun passwordStoreIsLockedUntilUnlocked() {
        val hmacKey = SoftwareStoreHmacKeyManager()
        runBlocking { process(hmacKey).setPassword(newPassword()) }
        endProcess()
        val next = process(hmacKey)

        assertThat(runBlocking { next.status.first() }).isEqualTo(StoreStatus.Locked)
        val result = runCatching { runBlocking { next.aead() } }
        assertThat(result.exceptionOrNull()).isInstanceOf(StoreUnlockRequiredException::class.java)

        runBlocking {
            assertThat(next.unlock(PASSWORD.toCharArray())).isEqualTo(Either.Right(Unit))
            assertThat(next.status.first()).isEqualTo(StoreStatus.Open)
            next.aead()
        }
    }

    @Test
    fun changingPasswordInvalidatesTheOldOne() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val repo = process(hmacKey)
            val sealed = repo.aead().encrypt(PLAINTEXT, AAD)
            repo.setPassword(newPassword())
            assertThat(repo.setPassword(newPassword("new password"))).isEqualTo(Either.Right(Unit))
            endProcess()

            val next = process(hmacKey)
            assertThat(next.unlock(PASSWORD.toCharArray())).isEqualTo(Either.Left(PasswordFailure.WrongPassword))
            assertThat(next.unlock("new password".toCharArray())).isEqualTo(Either.Right(Unit))
            assertThat(next.aead().decrypt(sealed, AAD)).isEqualTo(PLAINTEXT)
        }

    @Test
    fun removingPasswordReturnsToDeviceMode() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val repo = process(hmacKey)
            val sealed = repo.aead().encrypt(PLAINTEXT, AAD)
            repo.setPassword(newPassword())

            assertThat(repo.removePassword()).isEqualTo(Either.Right(Unit))
            assertThat(hmacKey.keys.keys).containsExactly(StoreKeyKind.Basic)
            endProcess()

            val next = process(hmacKey)
            assertThat(next.protection.first()).isEqualTo(StoreProtection.Device)
            assertThat(next.status.first()).isEqualTo(StoreStatus.Open)
            assertThat(next.aead().decrypt(sealed, AAD)).isEqualTo(PLAINTEXT)
        }

    @Test
    fun removingPasswordInDeviceModeFails() =
        runBlocking<Unit> {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val repo = process(hmacKey)
            repo.aead()

            assertThat(repo.removePassword()).isEqualTo(Either.Left(PasswordFailure.Failed))
            assertThat(hmacKey.keys.keys).containsExactly(StoreKeyKind.Basic)
        }

    @Test
    fun overlappingChangeAndRemoveLeaveTheStoreOpenable() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val repo = process(hmacKey)
            val sealed = repo.aead().encrypt(PLAINTEXT, AAD)
            repo.setPassword(newPassword())

            val change = async(Dispatchers.IO) { repo.setPassword(newPassword("new password")) }
            val remove = async(Dispatchers.IO) { repo.removePassword() }
            awaitAll(change, remove)
            endProcess()

            val next = process(hmacKey)
            if (next.protection.first() == StoreProtection.Password) {
                assertThat(next.unlock("new password".toCharArray())).isEqualTo(Either.Right(Unit))
            }
            assertThat(next.aead().decrypt(sealed, AAD)).isEqualTo(PLAINTEXT)
        }

    @Test
    fun lockForgetsThePassword() =
        runBlocking {
            val repo = process(SoftwareStoreHmacKeyManager())
            repo.setPassword(newPassword())

            assertThat(repo.status.first()).isEqualTo(StoreStatus.Open)
            repo.lock()
            assertThat(repo.status.first()).isEqualTo(StoreStatus.Locked)
            val result = runCatching { repo.aead() }
            assertThat(result.exceptionOrNull()).isInstanceOf(StoreUnlockRequiredException::class.java)
        }

    @Test
    fun rotationInPasswordModeReplacesTheDek() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val keys = process(hmacKey)
            keys.setPassword(newPassword())
            val sealedBefore = keys.aead().encrypt(PLAINTEXT, AAD)

            keys.addDek()
            val both = keys.aead()
            assertThat(both.decrypt(sealedBefore, AAD)).isEqualTo(PLAINTEXT)
            val sealedAfter = both.encrypt(PLAINTEXT, AAD)

            keys.dropOldDeks()
            endProcess()
            val next = process(hmacKey)
            assertThat(next.protection.first()).isEqualTo(StoreProtection.Password)
            assertThat(next.unlock(PASSWORD.toCharArray())).isEqualTo(Either.Right(Unit))
            val rotated = next.aead()
            assertThat(rotated.decrypt(sealedAfter, AAD)).isEqualTo(PLAINTEXT)
            assertThat(runCatching { rotated.decrypt(sealedBefore, AAD) }.exceptionOrNull())
                .isInstanceOf(GeneralSecurityException::class.java)
        }

    @Test
    fun passwordCharsAreZeroed() =
        runBlocking {
            val hmacKey = SoftwareStoreHmacKeyManager()
            val password = newPassword()
            process(hmacKey).setPassword(password)
            assertThat(password.chars.all { it == '\u0000' }).isTrue()
            endProcess()

            val chars = PASSWORD.toCharArray()
            process(hmacKey).unlock(chars)
            assertThat(chars.all { it == '\u0000' }).isTrue()
        }
}
