package app.keyholm.store

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import app.keyholm.store.proto.PrivilegedAppsProto
import app.keyholm.webauthn.AssetLinkStatement
import app.keyholm.webauthn.CertFingerprint
import app.keyholm.webauthn.PackageName
import arrow.core.nonEmptySetOf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

private fun app(
    packageName: String,
    fingerprint: String,
) = AssetLinkStatement(PackageName(packageName), nonEmptySetOf(CertFingerprint.of(fingerprint)))

@RunWith(RobolectricTestRunner::class)
class PrivilegedAppRepositoryTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() =
        runBlocking<Unit> {
            scopes.forEach { it.cancel() }
            scopes.forEach { it.coroutineContext.job.join() }
        }

    private fun freshFile() = File(context.cacheDir, "privileged_apps_${System.nanoTime()}.pb")

    private fun newScope(): CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes.add(it) }

    private fun dataStore(
        file: File = freshFile(),
        scope: CoroutineScope = newScope(),
    ): DataStore<PrivilegedAppsProto> =
        DataStoreFactory.create(
            serializer = PrivilegedAppsSerializer,
            scope = scope,
            produceFile = { file },
        )

    @Test
    fun `record persists a denied entry`() =
        runBlocking<Unit> {
            val repo = PrivilegedAppRepository(dataStore())

            repo.record(app("com.example.browser", "AA:BB"))

            assertThat(
                repo.privilegedApps
                    .first()
                    .denied.keys,
            ).containsExactly(app("com.example.browser", "AA:BB"))
        }

    @Test
    fun `accept survives reopening the store on the same file`() =
        runBlocking<Unit> {
            val file = freshFile()
            val firstScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            PrivilegedAppRepository(dataStore(file, firstScope)).accept(app("com.example.browser", "AA:BB"))
            firstScope.cancel()
            firstScope.coroutineContext.job.join()

            val reloaded = PrivilegedAppRepository(dataStore(file))

            assertThat(reloaded.accepted.first()).containsExactly(app("com.example.browser", "AA:BB"))
        }

    @Test
    fun `clearAccepted drops the accepted list but keeps the denied list`() =
        runBlocking<Unit> {
            val repo = PrivilegedAppRepository(dataStore())
            repo.record(app("com.pending", "CC:DD"))
            repo.accept(app("com.trusted", "EE:FF"))

            repo.clearAccepted()

            assertThat(repo.accepted.first()).isEmpty()
            assertThat(
                repo.privilegedApps
                    .first()
                    .denied.keys,
            ).containsExactly(app("com.pending", "CC:DD"))
        }
}
