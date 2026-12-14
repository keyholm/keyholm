package app.keyholm.ui.pxp

import app.keyholm.ctap.RelyingParty
import app.keyholm.store.PasskeyRecord
import arrow.core.NonEmptyList

internal class AccountChoicePrompt(
    val rp: RelyingParty,
    val passkeys: NonEmptyList<PasskeyRecord>,
    val preferRpName: Boolean,
)

internal typealias AccountChooser = suspend (prompt: AccountChoicePrompt) -> PasskeyRecord?
