package app.keyholm.ui.getpasskey

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.biometric.AuthenticationRequest
import androidx.compose.runtime.mutableStateOf
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.PendingIntentHandler
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.keyholm.Application
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.provider.GetCredentialEntries
import app.keyholm.store.PasskeyRepository
import app.keyholm.store.readStore
import app.keyholm.ui.common.AuthenticatorsResolution
import app.keyholm.ui.common.CryptoPrompt
import app.keyholm.ui.common.UNLOCK_PASSKEYS_DESCRIPTION
import app.keyholm.ui.common.UNLOCK_PASSKEYS_TITLE
import app.keyholm.ui.common.WorkingIndicator
import app.keyholm.ui.common.resolveCreateAuthenticators
import app.keyholm.ui.theme.KeyholmTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UnlockActivity internal constructor(
    private val dispatcher: CoroutineDispatcher,
) : FragmentActivity() {
    constructor() : this(Dispatchers.IO)

    private val cryptoPrompt = CryptoPrompt(this)
    private val working = mutableStateOf(false)
    private val entries by lazy { GetCredentialEntries(applicationContext, dispatcher) }
    private val passkeyRepo by lazy { PasskeyRepository(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        window.setHideOverlayWindows(true)
        val request = PendingIntentHandler.retrieveBeginGetCredentialRequest(intent)
        if (request == null) {
            cancel()
            return
        }
        setContent {
            KeyholmTheme {
                WorkingIndicator(working.value)
            }
        }
        lifecycleScope.launch {
            val authenticators = withContext(dispatcher) { resolveCreateAuthenticators(this@UnlockActivity, AuthenticatorPolicy.Either) }
            val unlocked =
                when (authenticators) {
                    is AuthenticatorsResolution.Unavailable -> {
                        false
                    }

                    is AuthenticatorsResolution.Ready -> {
                        cryptoPrompt.confirm(
                            title = UNLOCK_PASSKEYS_TITLE,
                            allowedAuthenticators = authenticators.value,
                            content = AuthenticationRequest.BodyContent.PlainText(UNLOCK_PASSKEYS_DESCRIPTION),
                        )
                    }
                }
            val unlockedEntries =
                if (unlocked) {
                    working.value = true
                    try {
                        readStore { passkeyRepo.activePasskeys.first() }?.let { entries.of(request, it) }
                    } finally {
                        working.value = false
                        (applicationContext as Application).stores.close()
                    }
                } else {
                    null
                }
            if (unlockedEntries == null) {
                cancel()
                return@launch
            }
            val data = Intent()
            PendingIntentHandler.setBeginGetCredentialResponse(data, BeginGetCredentialResponse(unlockedEntries))
            setResult(RESULT_OK, data)
            finish()
        }
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }
}
