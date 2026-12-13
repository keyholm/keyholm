package app.keyholm.ctap.requests

import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.Ctap2Status
import app.keyholm.ctap.PrfSalts
import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.upokecenter.cbor.CBORObject
import com.upokecenter.cbor.CBORType

// Chromium's "prf" extension for hybrid authenticators; the client has already hashed the salts.
internal const val EXTENSION_PRF = "prf"
private const val PRF_EVAL = "eval"
private const val PRF_EVAL_BY_CREDENTIAL = "evalByCredential"
internal const val PRF_FIRST = "first"
internal const val PRF_SECOND = "second"
private const val PRF_SALT_BYTES = 32

internal class CreationPrf(
    val eval: PrfSalts?,
)

internal class AssertionPrf(
    val eval: PrfSalts?,
    val byCredential: Map<CredentialId, PrfSalts>,
) {
    fun saltsFor(credentialId: CredentialId): PrfSalts? = byCredential[credentialId] ?: eval
}

internal fun parseCreationPrf(extensions: CBORObject?): Either<Ctap2Status, CreationPrf?> =
    either {
        prfExtension(extensions).bind()?.let { prf ->
            CreationPrf(optionalSalts(prf.GetOrDefault(PRF_EVAL, null)).bind())
        }
    }

internal fun parseAssertionPrf(extensions: CBORObject?): Either<Ctap2Status, AssertionPrf?> =
    either {
        prfExtension(extensions).bind()?.let { prf ->
            AssertionPrf(
                optionalSalts(prf.GetOrDefault(PRF_EVAL, null)).bind(),
                byCredential(prf.GetOrDefault(PRF_EVAL_BY_CREDENTIAL, null)).bind(),
            )
        }
    }

private fun prfExtension(extensions: CBORObject?): Either<Ctap2Status, CBORObject?> =
    either {
        if (extensions == null) return@either null
        ensure(extensions.type == CBORType.Map) { Ctap2Status.CBOR_UNEXPECTED_TYPE }
        val prf = extensions.GetOrDefault(EXTENSION_PRF, null) ?: return@either null
        ensure(prf.type == CBORType.Map) { Ctap2Status.CBOR_UNEXPECTED_TYPE }
        prf
    }

private fun optionalSalts(raw: CBORObject?): Either<Ctap2Status, PrfSalts?> = if (raw == null) Either.Right(null) else salts(raw)

private fun salts(raw: CBORObject): Either<Ctap2Status, PrfSalts> =
    either {
        ensure(raw.type == CBORType.Map) { Ctap2Status.CBOR_UNEXPECTED_TYPE }
        val first = ensureNotNull(raw.GetOrDefault(PRF_FIRST, null)) { Ctap2Status.MISSING_PARAMETER }
        val second = raw.GetOrDefault(PRF_SECOND, null)
        ensure(isSalt(first) && (second == null || isSalt(second))) { Ctap2Status.INVALID_PARAMETER }
        PrfSalts(first.GetByteString(), second?.GetByteString())
    }

private fun isSalt(value: CBORObject): Boolean = value.type == CBORType.ByteString && value.GetByteString().size == PRF_SALT_BYTES

private fun byCredential(raw: CBORObject?): Either<Ctap2Status, Map<CredentialId, PrfSalts>> =
    either {
        if (raw == null) return@either emptyMap()
        ensure(raw.type == CBORType.Map) { Ctap2Status.CBOR_UNEXPECTED_TYPE }
        ensure(raw.keys.all { it.type == CBORType.ByteString && it.GetByteString().isNotEmpty() }) { Ctap2Status.INVALID_PARAMETER }
        raw.keys.associate { key -> CredentialId.of(key.GetByteString()) to salts(raw[key]).bind() }
    }
