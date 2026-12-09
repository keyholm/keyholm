package app.keyholm.store.encrypted.crypto

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.aead.AeadConfig2026
import com.google.crypto.tink.aead.PredefinedAeadParameters

internal fun newStoreKeyset(): KeysetHandle = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM, AeadConfig2026.get())

internal fun KeysetHandle.withNewDek(): KeysetHandle {
    val created = newStoreKeyset().primary
    return KeysetHandle
        .newBuilder(this)
        .addEntry(KeysetHandle.importKey(created.key).withFixedId(created.id).makePrimary())
        .build()
}

internal fun KeysetHandle.currentDekOnly(): KeysetHandle {
    val current = primary
    return KeysetHandle
        .newBuilder()
        .addEntry(KeysetHandle.importKey(current.key).withFixedId(current.id).makePrimary())
        .build()
}

internal fun KeysetHandle.storeAead(): Aead = getPrimitive(AeadConfig2026.get(), Aead::class.java)
