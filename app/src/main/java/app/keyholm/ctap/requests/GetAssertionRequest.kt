package app.keyholm.ctap.requests

import app.keyholm.ctap.ClientDataHash
import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.Ctap2Status
import app.keyholm.ctap.RpId
import app.keyholm.ctap.byteStringOrNull
import app.keyholm.ctap.textOrNull
import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.upokecenter.cbor.CBORObject
import com.upokecenter.cbor.CBORType

private const val GA_RP_ID = 1
private const val GA_CLIENT_DATA_HASH = 2
private const val GA_ALLOW_LIST = 3
private const val GA_EXTENSIONS = 4
private const val GA_OPTIONS = 5
private const val GA_PIN_UV_AUTH_PARAM = 6
private const val GA_PIN_UV_AUTH_PROTOCOL = 7

internal data class GetAssertionRequest(
    val rpId: RpId,
    val clientDataHash: ClientDataHash,
    val allowIds: Set<CredentialId>?,
    val prf: AssertionPrf?,
)

internal fun parseGetAssertion(body: ByteArray): Either<Ctap2Status, GetAssertionRequest> =
    either {
        val map = runCatching { CBORObject.DecodeFromBytes(body) }.getOrNull()
        ensure(map != null && map.type == CBORType.Map) { Ctap2Status.INVALID_CBOR }
        val rpId = map.textOrNull(GA_RP_ID)
        val clientDataHash = map.byteStringOrNull(GA_CLIENT_DATA_HASH)
        ensure(rpId != null && clientDataHash != null) { Ctap2Status.MISSING_PARAMETER }
        checkPinUvAuth(map.GetOrDefault(GA_PIN_UV_AUTH_PARAM, null), map.GetOrDefault(GA_PIN_UV_AUTH_PROTOCOL, null)).bind()
        val options = optionFlags(map.GetOrDefault(GA_OPTIONS, null)).bind()
        ensure(options.rk == null) { Ctap2Status.UNSUPPORTED_OPTION }
        val prf = parseAssertionPrf(map.GetOrDefault(GA_EXTENSIONS, null)).bind()
        GetAssertionRequest(
            RpId(rpId),
            ClientDataHash(clientDataHash),
            allowIds(map.GetOrDefault(GA_ALLOW_LIST, null)),
            prf,
        )
    }

private fun allowIds(descriptors: CBORObject?): Set<CredentialId>? {
    if (descriptors == null || descriptors.type != CBORType.Array || descriptors.values.isEmpty()) return null
    return credentialIds(descriptors)
}
