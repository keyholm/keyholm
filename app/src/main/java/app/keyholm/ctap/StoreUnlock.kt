package app.keyholm.ctap

import android.content.Context
import androidx.biometric.AuthenticationRequest
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.settings.Settings
import app.keyholm.settings.UnlockRequirement
import app.keyholm.ui.common.AuthenticatorsResolution
import app.keyholm.ui.common.UNLOCK_PASSKEYS_DESCRIPTION
import app.keyholm.ui.common.UNLOCK_PASSKEYS_TITLE
import app.keyholm.ui.common.resolveCreateAuthenticators
import app.keyholm.ui.pxp.CtapUi
import app.keyholm.util.logger

internal class StoreUnlock(
    private val context: Context,
    private val settings: Settings,
    private val ui: CtapUi,
) {
    private val log = logger()

    suspend fun open(): Boolean =
        when (settings.unlock.passkeys) {
            UnlockRequirement.Password -> ui.choices.password.ask(Unit)
            UnlockRequirement.Device -> unlock()
            UnlockRequirement.None -> true
        }

    private suspend fun unlock(): Boolean =
        when (val resolution = resolveCreateAuthenticators(context, AuthenticatorPolicy.Either)) {
            is AuthenticatorsResolution.Unavailable -> {
                log.w { resolution.message }
                false
            }

            is AuthenticatorsResolution.Ready -> {
                ui.prompts.confirm(
                    title = UNLOCK_PASSKEYS_TITLE,
                    allowedAuthenticators = resolution.value,
                    content = AuthenticationRequest.BodyContent.PlainText(UNLOCK_PASSKEYS_DESCRIPTION),
                )
            }
        }
}
