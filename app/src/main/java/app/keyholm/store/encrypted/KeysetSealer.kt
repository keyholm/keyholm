package app.keyholm.store.encrypted

import app.keyholm.keystore.StoreKeyKind
import app.keyholm.store.encrypted.crypto.DekWrapper
import app.keyholm.store.encrypted.crypto.newStoreKeyset
import app.keyholm.store.encrypted.exceptions.StoreUnlockRequiredException
import com.google.crypto.tink.KeysetHandle
import javax.crypto.SecretKey

internal class KeysetSealer(
    private val wrapping: DekWrapper,
    private val inMemoryDerivedKey: InMemoryDerivedKey,
) {
    suspend fun newDeviceKeyset(): StoredKeyset.Device {
        wrapping.generateKey(StoreKeyKind.Basic)
        val salt = wrapping.newSalt()
        return StoredKeyset.Device(salt, wrapping.sealKeyset(newStoreKeyset(), wrapping.derive(StoreKeyKind.Basic, salt.toByteArray())))
    }

    suspend fun open(stored: StoredKeyset.Device): KeysetHandle = wrapping.openKeyset(stored.keyset, deviceKey(stored))

    suspend fun open(stored: StoredKeyset.Password): KeysetHandle = wrapping.openKeyset(stored.keyset, passwordKey())

    suspend fun rekeyed(
        stored: StoredKeyset,
        change: (KeysetHandle) -> KeysetHandle,
    ): StoredKeyset =
        when (stored) {
            StoredKeyset.None -> {
                stored
            }

            is StoredKeyset.Device -> {
                val key = deviceKey(stored)
                stored.copy(keyset = wrapping.sealKeyset(change(wrapping.openKeyset(stored.keyset, key)), key))
            }

            is StoredKeyset.Password -> {
                val key = passwordKey()
                stored.copy(keyset = wrapping.sealKeyset(change(wrapping.openKeyset(stored.keyset, key)), key))
            }
        }

    private suspend fun deviceKey(stored: StoredKeyset.Device): SecretKey = wrapping.derive(StoreKeyKind.Basic, stored.salt.toByteArray())

    private suspend fun passwordKey(): SecretKey {
        val derivedKey = inMemoryDerivedKey.copy() ?: throw StoreUnlockRequiredException()
        return try {
            wrapping.derive(StoreKeyKind.Password, derivedKey)
        } finally {
            derivedKey.fill(0)
        }
    }
}
