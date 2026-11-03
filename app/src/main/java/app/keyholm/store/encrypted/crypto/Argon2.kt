package app.keyholm.store.encrypted.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.CharBuffer

private const val OUTPUT_BYTES = 32

data class Argon2Cost(
    val memoryKib: Int,
    val iterations: Int,
    val parallelism: Int,
)

internal fun argon2(
    password: CharArray,
    salt: ByteArray,
    cost: Argon2Cost,
): ByteArray {
    val params =
        Argon2Parameters
            .Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt)
            .withMemoryAsKB(cost.memoryKib)
            .withIterations(cost.iterations)
            .withParallelism(cost.parallelism)
            .build()
    val generator = Argon2BytesGenerator().apply { init(params) }
    val encoded = Charsets.UTF_8.encode(CharBuffer.wrap(password))
    val bytes = ByteArray(encoded.remaining()).also(encoded::get)
    encoded.array().fill(0)
    try {
        return ByteArray(OUTPUT_BYTES).also { generator.generateBytes(bytes, it) }
    } finally {
        bytes.fill(0)
    }
}
