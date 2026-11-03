package app.keyholm.ui.main

import app.keyholm.settings.UnlockRequirement
import app.keyholm.store.encrypted.StoreKeyRepository
import app.keyholm.store.encrypted.StoreStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun effectiveLock(
    lock: Lock,
    requirement: UnlockRequirement,
): Lock =
    when {
        lock != Lock.NeedPrompt -> lock
        requirement == UnlockRequirement.Password -> Lock.NeedPassword
        requirement == UnlockRequirement.Device -> Lock.NeedPrompt
        else -> Lock.None
    }

internal class LockController(
    storeKeys: StoreKeyRepository,
    scope: CoroutineScope,
    private val onPasswordUnlocked: () -> Unit,
) {
    private val lock = MutableStateFlow<Lock?>(null)
    private var unlocking = false

    init {
        scope.launch {
            storeKeys.status.collect { status ->
                lock.update { current ->
                    when {
                        status == StoreStatus.Locked -> Lock.NeedPassword
                        current == null -> Lock.NeedPrompt
                        else -> current
                    }
                }
            }
        }
    }

    val state: Flow<Lock> = lock.filterNotNull()

    suspend fun unlockWith(authenticate: suspend () -> Boolean) {
        unlocking = true
        try {
            if (authenticate()) lock.compareAndSet(Lock.NeedPrompt, Lock.None)
        } finally {
            unlocking = false
        }
    }

    fun lockIfIdle() {
        if (!unlocking) {
            lock.compareAndSet(Lock.None, Lock.NeedPrompt)
        }
    }

    fun passwordUnlocked() {
        lock.value = Lock.None
        onPasswordUnlocked()
    }

    fun settingPassword() {
        lock.compareAndSet(Lock.NeedPrompt, Lock.None)
    }
}
