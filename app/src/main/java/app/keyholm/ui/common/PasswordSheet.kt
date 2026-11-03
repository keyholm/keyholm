package app.keyholm.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.SecureFlagPolicy
import app.keyholm.store.encrypted.StoreKeyRepository
import app.keyholm.store.encrypted.StoreStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first

internal class PasswordSheet(
    private val storeKeys: StoreKeyRepository,
) {
    private val asking = mutableStateOf(false)
    private val unlocked = CompletableDeferred<Unit>()

    suspend fun askForPassword() {
        asking.value = true
        unlocked.await()
    }

    suspend fun askForPasswordIfNeeded() {
        if (storeKeys.status.first() == StoreStatus.Locked) askForPassword()
    }

    @Composable
    fun Content(onDismiss: () -> Unit) {
        if (!asking.value) return
        Sheet(onDismiss = onDismiss, securePolicy = SecureFlagPolicy.SecureOn) {
            PasswordUnlock(Modifier.fillMaxWidth()) {
                asking.value = false
                unlocked.complete(Unit)
            }
        }
    }
}
