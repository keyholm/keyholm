package app.keyholm.ui.main

import androidx.biometric.AuthenticationRequest
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.keyholm.keystore.AuthenticatorPolicy
import app.keyholm.ui.common.AuthenticatorsResolution
import app.keyholm.ui.common.CryptoPrompt
import app.keyholm.ui.common.LockedLayout
import app.keyholm.ui.common.PasswordUnlock
import app.keyholm.ui.common.resolveCreateAuthenticators
import kotlinx.coroutines.launch

private const val UNLOCK_PROMPT_TITLE = "Unlock Keyholm"
private const val UNLOCK_PROMPT_DESCRIPTION = "Confirm your identity to open Keyholm."
private const val UNLOCK_BUTTON = "Unlock"

@Composable
internal fun LockScreen(
    viewModel: MainViewModel,
    cryptoPrompt: CryptoPrompt,
    locked: Lock,
) {
    when (locked) {
        Lock.NeedPassword -> PasswordUnlock(Modifier.fillMaxSize(), onUnlocked = viewModel.lock::passwordUnlocked)
        Lock.NeedPrompt -> PromptUnlock(viewModel, cryptoPrompt)
        Lock.None -> Unit
    }
}

@Composable
private fun PromptUnlock(
    viewModel: MainViewModel,
    cryptoPrompt: CryptoPrompt,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var unavailable by remember { mutableStateOf<String?>(null) }

    val unlock: () -> Unit = {
        scope.launch {
            when (val authenticators = resolveCreateAuthenticators(context, AuthenticatorPolicy.Either)) {
                is AuthenticatorsResolution.Unavailable -> {
                    unavailable = authenticators.message
                }

                is AuthenticatorsResolution.Ready -> {
                    viewModel.lock.unlockWith {
                        cryptoPrompt.confirm(
                            title = UNLOCK_PROMPT_TITLE,
                            allowedAuthenticators = authenticators.value,
                            content = AuthenticationRequest.BodyContent.PlainText(UNLOCK_PROMPT_DESCRIPTION),
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        unlock()
    }

    LockedLayout(Modifier.fillMaxSize()) {
        unavailable?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Button(onClick = unlock, modifier = Modifier.padding(top = 24.dp)) {
            Text(UNLOCK_BUTTON)
        }
    }
}
