package app.keyholm.ctap.requests

import app.keyholm.ctap.Ctap2Status
import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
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

internal fun optionFlags(raw: CBORObject?): Either<Ctap2Status, OptionFlags> =
    either {
        if (raw == null) return@either OptionFlags(rk = null, up = null, uv = null)
        ensure(raw.type == CBORType.Map) { Ctap2Status.CBOR_UNEXPECTED_TYPE }
        OptionFlags(raw.flag("rk").bind(), raw.flag("up").bind(), raw.flag("uv").bind())
    }
