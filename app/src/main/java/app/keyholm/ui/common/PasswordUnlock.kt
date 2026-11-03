package app.keyholm.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.keyholm.Application
import app.keyholm.store.encrypted.PasswordOutcome
import kotlinx.coroutines.launch

private const val LOCKED_TITLE = "Keyholm is locked"
private const val PASSWORD_LABEL = "Password"
private const val PASSWORD_UNLOCK_BUTTON = "Unlock"
private val APP_ICON_SIZE = 72.dp

internal fun passwordOutcomeMessage(outcome: PasswordOutcome): String? =
    when (outcome) {
        PasswordOutcome.Done -> null
        PasswordOutcome.WrongPassword -> ErrorMessages.WRONG_PASSWORD
        PasswordOutcome.KeyLost -> ErrorMessages.STORE_KEY_LOST
        PasswordOutcome.Failed -> ErrorMessages.PASSWORD_FAILED
    }

@Composable
internal fun LockedLayout(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val icon = rememberAppIcon()

    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(APP_ICON_SIZE))
        Text(
            LOCKED_TITLE,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 24.dp),
        )
        content()
    }
}

@Composable
internal fun PasswordUnlock(
    modifier: Modifier = Modifier,
    onUnlocked: () -> Unit,
) {
    val stores = (LocalContext.current.applicationContext as Application).stores
    val scope = rememberCoroutineScope()
    val password = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    val unlock: () -> Unit = {
        working = true
        val text = password.text
        val chars = CharArray(text.length) { text[it] }
        scope.launch {
            val outcome =
                try {
                    stores.storeKeys.unlock(chars)
                } finally {
                    working = false
                }
            error = passwordOutcomeMessage(outcome)
            if (outcome == PasswordOutcome.Done) onUnlocked() else password.clearText()
        }
    }

    val canUnlock = !working && password.text.isNotEmpty()
    val passwordFocus = remember { FocusRequester() }

    LockedLayout(modifier) {
        OutlinedSecureTextField(
            state = password,
            label = { Text(PASSWORD_LABEL) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            onKeyboardAction = { if (canUnlock) unlock() },
            modifier = Modifier.padding(top = 24.dp).focusRequester(passwordFocus),
        )
        LaunchedEffect(Unit) { passwordFocus.requestFocus() }
        Button(
            onClick = { unlock() },
            enabled = canUnlock,
            modifier = Modifier.padding(top = 24.dp),
        ) {
            Text(PASSWORD_UNLOCK_BUTTON)
        }
    }
}
