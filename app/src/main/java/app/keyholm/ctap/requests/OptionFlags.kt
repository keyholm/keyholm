package app.keyholm.ctap.requests

import app.keyholm.ctap.Ctap2Status
import arrow.core.Either
import arrow.core.flatMap
import com.upokecenter.cbor.CBORObject
import com.upokecenter.cbor.CBORType

internal data class OptionFlags(
    val rk: Boolean?,
    val up: Boolean?,
    val uv: Boolean?,
)

private fun CBORObject.flag(key: String): Either<Ctap2Status, Boolean?> {
    val value = GetOrDefault(key, null) ?: return Either.Right(null)
    return if (value.type == CBORType.Boolean) {
        Either.Right(value.AsBoolean())
    } else {
        Either.Left(Ctap2Status.CBOR_UNEXPECTED_TYPE)
    }
}

internal fun optionFlags(raw: CBORObject?): Either<Ctap2Status, OptionFlags> {
    if (raw == null) return Either.Right(OptionFlags(rk = null, up = null, uv = null))
    if (raw.type != CBORType.Map) return Either.Left(Ctap2Status.CBOR_UNEXPECTED_TYPE)
    return raw.flag("rk").flatMap { rk ->
        raw.flag("up").flatMap { up ->
            raw.flag("uv").map { uv -> OptionFlags(rk, up, uv) }
        }
    }
}
