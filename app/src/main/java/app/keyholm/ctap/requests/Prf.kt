package app.keyholm.ctap.requests

import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.Ctap2Status
import app.keyholm.ctap.PrfSalts
import arrow.core.Either
import arrow.core.flatMap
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
    prfExtension(extensions).flatMap { prf ->
        if (prf == null) {
            Either.Right(null)
        } else {
            optionalSalts(prf.GetOrDefault(PRF_EVAL, null)).map { CreationPrf(it) }
        }
    }

internal fun parseAssertionPrf(extensions: CBORObject?): Either<Ctap2Status, AssertionPrf?> =
    prfExtension(extensions).flatMap { prf ->
        if (prf == null) {
            Either.Right(null)
        } else {
            optionalSalts(prf.GetOrDefault(PRF_EVAL, null)).flatMap { eval ->
                byCredential(prf.GetOrDefault(PRF_EVAL_BY_CREDENTIAL, null)).map { AssertionPrf(eval, it) }
            }
        }
    }

private fun prfExtension(extensions: CBORObject?): Either<Ctap2Status, CBORObject?> {
    if (extensions == null) return Either.Right(null)
    if (extensions.type != CBORType.Map) return Either.Left(Ctap2Status.CBOR_UNEXPECTED_TYPE)
    val prf = extensions.GetOrDefault(EXTENSION_PRF, null)
    return when {
        prf == null -> Either.Right(null)
        prf.type != CBORType.Map -> Either.Left(Ctap2Status.CBOR_UNEXPECTED_TYPE)
        else -> Either.Right(prf)
    }
}

private fun optionalSalts(raw: CBORObject?): Either<Ctap2Status, PrfSalts?> = if (raw == null) Either.Right(null) else salts(raw)

private fun salts(raw: CBORObject): Either<Ctap2Status, PrfSalts> {
    if (raw.type != CBORType.Map) return Either.Left(Ctap2Status.CBOR_UNEXPECTED_TYPE)
    val first = raw.GetOrDefault(PRF_FIRST, null)
    val second = raw.GetOrDefault(PRF_SECOND, null)
    return when {
        first == null -> Either.Left(Ctap2Status.MISSING_PARAMETER)
        !isSalt(first) || (second != null && !isSalt(second)) -> Either.Left(Ctap2Status.INVALID_PARAMETER)
        else -> Either.Right(PrfSalts(first.GetByteString(), second?.GetByteString()))
    }
}

private fun isSalt(value: CBORObject): Boolean = value.type == CBORType.ByteString && value.GetByteString().size == PRF_SALT_BYTES

private fun byCredential(raw: CBORObject?): Either<Ctap2Status, Map<CredentialId, PrfSalts>> =
    when {
        raw == null -> {
            Either.Right(emptyMap())
        }

        raw.type != CBORType.Map -> {
            Either.Left(Ctap2Status.CBOR_UNEXPECTED_TYPE)
        }

        raw.keys.any { it.type != CBORType.ByteString || it.GetByteString().isEmpty() } -> {
            Either.Left(Ctap2Status.INVALID_PARAMETER)
        }

        else -> {
            raw.keys.fold<CBORObject, Either<Ctap2Status, Map<CredentialId, PrfSalts>>>(Either.Right(emptyMap())) { parsed, key ->
                parsed.flatMap { map -> salts(raw[key]).map { map + (CredentialId.of(key.GetByteString()) to it) } }
            }
        }
    }
