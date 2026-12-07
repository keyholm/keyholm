package app.keyholm.ctap

import app.keyholm.authenticator.KeyFailure

sealed interface CtapNotice {
    data object Read : CtapNotice

    data object Write : CtapNotice

    data object NoCredentials : CtapNotice

    data class Creating(
        val failure: KeyFailure,
    ) : CtapNotice

    data class Signing(
        val failure: KeyFailure,
    ) : CtapNotice
}
