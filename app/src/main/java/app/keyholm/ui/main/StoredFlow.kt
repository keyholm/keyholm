package app.keyholm.ui.main

import app.keyholm.store.StoredRecordException
import app.keyholm.store.isStoreLocked
import app.keyholm.store.isStoreUnrecoverable
import co.touchlab.kermit.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.retryWhen

private const val REOPEN_DELAY_MS = 250L

private val log = Logger.withTag("app.keyholm.ui.main.StoredFlow")

// A failed read is retried on the next refresh. A locked store is also retried while [canReopen] holds: the stores
// are closed asynchronously, so that can happen after the refresh that was meant to reopen them.
internal fun <T> Flow<T>.stored(
    refreshTicks: StateFlow<Int>,
    canReopen: Flow<Boolean>,
): Flow<Stored<T>> =
    map<T, Stored<T>> { Stored.Available(it) }.retryWhen { e, _ ->
        val locked = e.isStoreLocked()
        if (locked) log.w(e) { "store read failed, locked" } else log.e(e) { "store read failed" }
        // Read before emitting, so a refresh during the emission isn't missed.
        val failedAt = refreshTicks.value
        emit(
            when {
                locked -> Stored.Locked
                e.isStoreUnrecoverable() -> Stored.Unrecoverable
                e is StoredRecordException -> Stored.Unrecognized
                else -> Stored.Unavailable
            },
        )
        awaitRetry(refreshTicks, failedAt, canReopen.map { it && locked })
        true
    }

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun awaitRetry(
    refreshTicks: Flow<Int>,
    failedAt: Int,
    reopen: Flow<Boolean>,
) {
    combine(refreshTicks, reopen) { tick, canReopen ->
        when {
            tick != failedAt -> 0L
            canReopen -> REOPEN_DELAY_MS
            else -> null
        }
    }.distinctUntilChanged()
        .mapLatest { wait -> if (wait == null) awaitCancellation() else delay(wait) }
        .first()
}
