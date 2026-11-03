package app.keyholm.ui.main

import android.app.Application
import app.keyholm.store.encrypted.NewPassword
import app.keyholm.store.encrypted.PasswordOutcome
import app.keyholm.store.encrypted.StoreProtection
import app.keyholm.store.encrypted.softwareStoreKeyRepository
import app.keyholm.ui.common.ErrorMessages
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

private const val PASSWORD = "correct horse"
private const val TIMEOUT_MS = 5_000L

@RunWith(RobolectricTestRunner::class)
class PasswordControllerTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val storeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val storeKeys =
        softwareStoreKeyRepository(File(context.cacheDir, "password_controller_${System.nanoTime()}/store_keyset.pb"), storeScope)
    private val executor = Executors.newSingleThreadExecutor()
    private val controllerScope = CoroutineScope(executor.asCoroutineDispatcher() + SupervisorJob())
    private val errors = Channel<String>(Channel.UNLIMITED)
    private val workingWhenSettingPassword = mutableListOf<Boolean>()
    private val controller: PasswordController =
        PasswordController(
            storeKeys,
            controllerScope,
            reportError = { errors.trySend(it) },
            onSettingPassword = { workingWhenSettingPassword.add(controller.working.value) },
        )

    @After
    fun tearDown() {
        runBlocking<Unit> {
            controllerScope.cancel()
            storeScope.cancel()
            controllerScope.coroutineContext.job.join()
            storeScope.coroutineContext.job.join()
        }
        executor.shutdown()
    }

    private suspend fun awaitIdle() = withTimeout(TIMEOUT_MS) { controller.working.first { !it } }

    @Test
    fun setPasswordWorksUntilThePasswordIsSet() =
        runBlocking<Unit> {
            val gate = CountDownLatch(1)
            executor.execute { gate.await() }

            controller.setPassword(NewPassword(PASSWORD.toCharArray()))

            assertThat(workingWhenSettingPassword).containsExactly(false)
            assertThat(controller.working.value).isTrue()
            gate.countDown()
            awaitIdle()
            assertThat(storeKeys.protection.first()).isEqualTo(StoreProtection.Password)
            assertThat(errors.tryReceive().getOrNull()).isNull()
        }

    @Test
    fun failedSetPasswordIsReported() =
        runBlocking<Unit> {
            assertThat(storeKeys.setPassword(NewPassword(PASSWORD.toCharArray()))).isEqualTo(PasswordOutcome.Done)
            storeKeys.lock()

            controller.setPassword(NewPassword("new password".toCharArray()))

            assertThat(withTimeout(TIMEOUT_MS) { errors.receive() }).isEqualTo(ErrorMessages.PASSWORD_FAILED)
            awaitIdle()
        }

    @Test
    fun removePasswordReturnsToDeviceProtection() =
        runBlocking<Unit> {
            assertThat(storeKeys.setPassword(NewPassword(PASSWORD.toCharArray()))).isEqualTo(PasswordOutcome.Done)

            controller.removePassword()

            withTimeout(TIMEOUT_MS) { storeKeys.protection.first { it == StoreProtection.Device } }
        }

    @Test
    fun failedRemovePasswordIsReported() =
        runBlocking<Unit> {
            controller.removePassword()

            assertThat(withTimeout(TIMEOUT_MS) { errors.receive() }).isEqualTo(ErrorMessages.PASSWORD_FAILED)
        }
}
