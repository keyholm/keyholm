package app.keyholm.store.encrypted

import app.keyholm.store.encrypted.crypto.Argon2Cost
import app.keyholm.store.encrypted.crypto.argon2
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class InMemoryDerivedKey(
    val cost: Argon2Cost,
    private val dispatcher: CoroutineDispatcher,
) {
    private val current = MutableStateFlow<ByteArray?>(null)

    val present: Flow<Boolean> = current.map { it != null }

    suspend fun kdfForNewPassword(
        password: CharArray,
        salt: ByteArray,
    ): ByteArray = kdfForUnlock(password, salt, cost)

    suspend fun kdfForUnlock(
        password: CharArray,
        salt: ByteArray,
        cost: Argon2Cost,
    ): ByteArray = withContext(dispatcher) { argon2(password, salt, cost) }

    @Synchronized
    fun keepInMemory(derivedKey: ByteArray) {
        current.value?.fill(0)
        current.value = derivedKey
    }

    @Synchronized
    fun copy(): ByteArray? = current.value?.copyOf()

    @Synchronized
    fun forget() {
        current.value?.fill(0)
        current.value = null
    }
}
