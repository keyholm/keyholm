package app.keyholm.ui.main

import app.keyholm.store.encrypted.NewPassword
import app.keyholm.store.encrypted.StoreKeyRepository
import app.keyholm.ui.common.passwordOutcomeMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class PasswordController(
    private val storeKeys: StoreKeyRepository,
    private val scope: CoroutineScope,
    private val reportError: (String) -> Unit,
    private val onSettingPassword: () -> Unit,
) {
    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    fun setPassword(password: NewPassword) {
        onSettingPassword()
        _working.value = true
        scope.launch {
            try {
                passwordOutcomeMessage(storeKeys.setPassword(password))?.let(reportError)
            } finally {
                _working.value = false
            }
        }
    }

    fun removePassword() {
        scope.launch { passwordOutcomeMessage(storeKeys.removePassword())?.let(reportError) }
    }
}
