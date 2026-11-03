package app.keyholm.store.encrypted

import app.keyholm.store.encrypted.crypto.Argon2Cost
import com.google.protobuf.ByteString

internal sealed interface StoredKeyset {
    data object None : StoredKeyset

    data class Device(
        val salt: ByteString,
        val keyset: ByteString,
    ) : StoredKeyset

    data class Password(
        val argon2Salt: ByteString,
        val cost: Argon2Cost,
        val keyset: ByteString,
    ) : StoredKeyset
}
