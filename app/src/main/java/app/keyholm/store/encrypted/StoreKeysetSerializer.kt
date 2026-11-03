package app.keyholm.store.encrypted

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import app.keyholm.store.encrypted.crypto.Argon2Cost
import app.keyholm.store.proto.DeviceKeysetProto
import app.keyholm.store.proto.PasswordKeysetProto
import app.keyholm.store.proto.StoreKeysetProto
import com.google.protobuf.InvalidProtocolBufferException
import java.io.InputStream
import java.io.OutputStream

internal object StoreKeysetSerializer : Serializer<StoredKeyset> {
    override val defaultValue: StoredKeyset = StoredKeyset.None

    override suspend fun readFrom(input: InputStream): StoredKeyset =
        try {
            StoreKeysetProto.parseFrom(input).toStoredKeyset()
        } catch (e: InvalidProtocolBufferException) {
            throw CorruptionException("store keyset corrupt", e)
        }

    override suspend fun writeTo(
        t: StoredKeyset,
        output: OutputStream,
    ) = t.toProto().writeTo(output)
}

private fun StoreKeysetProto.toStoredKeyset(): StoredKeyset =
    when (protectionCase) {
        StoreKeysetProto.ProtectionCase.DEVICE -> {
            StoredKeyset.Device(salt = device.salt, keyset = device.keyset)
        }

        StoreKeysetProto.ProtectionCase.PASSWORD -> {
            StoredKeyset.Password(
                argon2Salt = password.argon2Salt,
                cost = Argon2Cost(password.argon2MemoryKib, password.argon2Iterations, password.argon2Parallelism),
                keyset = password.keyset,
            )
        }

        StoreKeysetProto.ProtectionCase.PROTECTION_NOT_SET, null -> {
            throw CorruptionException("store keyset has no protection")
        }
    }

private fun StoredKeyset.toProto(): StoreKeysetProto =
    when (this) {
        StoredKeyset.None -> {
            error("the keyset is only written once it exists")
        }

        is StoredKeyset.Device -> {
            StoreKeysetProto
                .newBuilder()
                .setDevice(DeviceKeysetProto.newBuilder().setSalt(salt).setKeyset(keyset))
                .build()
        }

        is StoredKeyset.Password -> {
            StoreKeysetProto
                .newBuilder()
                .setPassword(
                    PasswordKeysetProto
                        .newBuilder()
                        .setArgon2Salt(argon2Salt)
                        .setArgon2MemoryKib(cost.memoryKib)
                        .setArgon2Iterations(cost.iterations)
                        .setArgon2Parallelism(cost.parallelism)
                        .setKeyset(keyset),
                ).build()
        }
    }
