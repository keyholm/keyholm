package app.keyholm.store

import android.content.Context
import androidx.datastore.core.DataStore
import app.keyholm.Application
import app.keyholm.store.proto.PrivilegedAppsProto
import app.keyholm.webauthn.AssetLinkStatement
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant

internal const val PRIVILEGED_APPS_STORE_FILE = "privileged_apps.pb"

class PrivilegedAppRepository internal constructor(
    private val dataStore: DataStore<PrivilegedAppsProto>,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    constructor(context: Context) : this((context.applicationContext as Application).stores.privilegedApps)

    val privilegedApps: Flow<PrivilegedApps> =
        dataStore.data.map { it.toDomain() }.flowOn(dispatcher)

    val accepted: Flow<List<AssetLinkStatement>> = privilegedApps.map { it.accepted }

    suspend fun record(app: AssetLinkStatement) = update { it.recordDenial(app, Instant.now()) }

    suspend fun accept(app: AssetLinkStatement) = update { it.approve(app) }

    suspend fun revoke(app: AssetLinkStatement) = update { it.revoke(app, Instant.now()) }

    suspend fun dismiss(app: AssetLinkStatement) = update { it.dismiss(app) }

    suspend fun clearAccepted() = update { it.copy(accepted = emptyList()) }

    private suspend fun update(transform: (PrivilegedApps) -> PrivilegedApps): Result<Unit> =
        try {
            dataStore.updateData { transform(it.toDomain()).toProto() }
            Result.success(Unit)
        } catch (e: IOException) {
            Result.failure(e)
        }
}
