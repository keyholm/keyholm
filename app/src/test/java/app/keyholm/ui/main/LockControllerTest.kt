package app.keyholm.ui.main

import android.app.Application
import app.keyholm.store.encrypted.NewPassword
import app.keyholm.store.encrypted.PasswordOutcome
import app.keyholm.store.encrypted.softwareStoreKeyRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse"
private const val TIMEOUT_MS = 5_000L

@RunWith(RobolectricTestRunner::class)
class LockControllerTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val storeKeys =
        softwareStoreKeyRepository(File(context.cacheDir, "lock_controller_${System.nanoTime()}/store_keyset.pb"), scope)
    private val passwordUnlocks = AtomicInteger()

    @After
    fun tearDown() =
        runBlocking<Unit> {
            scope.cancel()
            scope.coroutineContext.job.join()
        }

    private fun controller() = LockController(storeKeys, scope) { passwordUnlocks.incrementAndGet() }

    private suspend fun LockController.current(): Lock = withTimeout(TIMEOUT_MS) { state.first() }

    private suspend fun setPassword() {
        assertThat(storeKeys.setPassword(NewPassword(PASSWORD.toCharArray()))).isEqualTo(PasswordOutcome.Done)
    }

    @Test
    fun openStoreStartsAtThePrompt() =
        runBlocking<Unit> {
            assertThat(controller().current()).isEqualTo(Lock.NeedPrompt)
        }

    @Test
    fun lockedStoreStartsAtThePassword() =
        runBlocking<Unit> {
            setPassword()
            storeKeys.lock()

            assertThat(controller().current()).isEqualTo(Lock.NeedPassword)
        }

    @Test
    fun successfulUnlockClearsThePrompt() =
        runBlocking<Unit> {
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)

            controller.unlockWith { true }

            assertThat(controller.current()).isEqualTo(Lock.None)
        }

    @Test
    fun failedUnlockKeepsThePrompt() =
        runBlocking<Unit> {
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)

            controller.unlockWith { false }

            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)
        }

    @Test
    fun unlockDoesNotClearThePassword() =
        runBlocking<Unit> {
            setPassword()
            storeKeys.lock()
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPassword)

            controller.unlockWith { true }

            assertThat(controller.current()).isEqualTo(Lock.NeedPassword)
        }

    @Test
    fun idleLockAsksForThePromptAgain() =
        runBlocking<Unit> {
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)
            controller.unlockWith { true }
            assertThat(controller.current()).isEqualTo(Lock.None)

            controller.lockIfIdle()

            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)
        }

    @Test
    fun lockIfIdleIsIgnoredWhileUnlocking() =
        runBlocking<Unit> {
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)
            controller.unlockWith { true }
            assertThat(controller.current()).isEqualTo(Lock.None)

            var duringUnlock: Lock? = null
            controller.unlockWith {
                controller.lockIfIdle()
                duringUnlock = controller.current()
                true
            }

            assertThat(duringUnlock).isEqualTo(Lock.None)
        }

    @Test
    fun passwordUnlockClearsTheLockAndNotifies() =
        runBlocking<Unit> {
            setPassword()
            storeKeys.lock()
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPassword)

            assertThat(storeKeys.unlock(PASSWORD.toCharArray())).isEqualTo(PasswordOutcome.Done)
            controller.passwordUnlocked()

            assertThat(controller.current()).isEqualTo(Lock.None)
            assertThat(passwordUnlocks.get()).isEqualTo(1)
        }

    @Test
    fun settingPasswordClearsThePrompt() =
        runBlocking<Unit> {
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)

            controller.settingPassword()

            assertThat(controller.current()).isEqualTo(Lock.None)
        }

    @Test
    fun lockingTheStoreAsksForThePassword() =
        runBlocking<Unit> {
            setPassword()
            val controller = controller()
            assertThat(controller.current()).isEqualTo(Lock.NeedPrompt)
            controller.unlockWith { true }
            assertThat(controller.current()).isEqualTo(Lock.None)

            storeKeys.lock()

            withTimeout(TIMEOUT_MS) { controller.state.first { it == Lock.NeedPassword } }
        }
}
