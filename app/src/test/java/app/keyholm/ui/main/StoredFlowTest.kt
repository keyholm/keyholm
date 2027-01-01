package app.keyholm.ui.main

import app.keyholm.store.encrypted.exceptions.StoreLockedException
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Test
import java.io.IOException

private const val TIMEOUT_MS = 5_000L
private const val QUIET_MS = 750L
private const val REOPENING_MS = 1_000L

// At one reopen every 250 ms, with slack for the first read and scheduling
private const val MAX_READS_WHILE_REOPENING = 6
private const val SETTLE_MS = 300L

class StoredFlowTest {
    private val refreshTicks = MutableStateFlow(0)
    private val canReopen = MutableStateFlow(false)
    private val failure = CompletableDeferred<IOException>()
    private var reads = 0

    // The first read fails once [failure] completes, later ones stay open.
    private val source: Flow<Int> =
        flow {
            reads++
            emit(reads)
            if (reads == 1) throw failure.await()
            awaitCancellation()
        }

    // Every read fails, as a store that stays locked.
    private val alwaysLocked: Flow<Int> =
        flow {
            reads++
            throw locked()
        }

    private fun locked() = StoreLockedException(IllegalStateException("closed"))

    private fun CoroutineScope.collectStates(
        from: Flow<Int> = source,
        onState: (Stored<Int>) -> Unit = {},
    ): ReceiveChannel<Stored<Int>> {
        val states = Channel<Stored<Int>>(Channel.UNLIMITED)
        launch {
            from.stored(refreshTicks, canReopen).collect {
                onState(it)
                states.send(it)
            }
        }
        return states
    }

    private suspend fun <T> ReceiveChannel<T>.next(): T = withTimeout(TIMEOUT_MS) { receive() }

    private suspend fun <T> ReceiveChannel<T>.nextOrNull(): T? = withTimeoutOrNull(QUIET_MS) { receive() }

    @Test
    fun storeClosedAfterTheRefreshIsReopenedInTheForeground() =
        runBlocking<Unit> {
            canReopen.value = true
            val states = collectStates()
            assertThat(states.next()).isEqualTo(Stored.Available(1))

            refreshTicks.value++
            failure.complete(locked())

            assertThat(states.next()).isEqualTo(Stored.Locked)
            assertThat(states.next()).isEqualTo(Stored.Available(2))
            coroutineContext.cancelChildren()
        }

    @Test
    fun closedStoreStaysClosedUntilTheAppReturns() =
        runBlocking<Unit> {
            val states = collectStates()
            assertThat(states.next()).isEqualTo(Stored.Available(1))
            failure.complete(locked())
            assertThat(states.next()).isEqualTo(Stored.Locked)

            assertThat(states.nextOrNull()).isNull()

            canReopen.value = true
            assertThat(states.next()).isEqualTo(Stored.Available(2))
            coroutineContext.cancelChildren()
        }

    @Test
    fun otherFailuresOnlyRetryOnRefresh() =
        runBlocking<Unit> {
            canReopen.value = true
            val states = collectStates()
            assertThat(states.next()).isEqualTo(Stored.Available(1))
            failure.complete(IOException("unreadable"))
            assertThat(states.next()).isEqualTo(Stored.Unavailable)

            assertThat(states.nextOrNull()).isNull()

            refreshTicks.value++
            assertThat(states.next()).isEqualTo(Stored.Available(2))
            coroutineContext.cancelChildren()
        }

    @Test
    fun refreshWhileTheFailureIsEmittedIsNotLost() =
        runBlocking<Unit> {
            // The collector refreshes as it receives the failure, before the retry waits for a refresh
            val states = collectStates { if (it == Stored.Unavailable) refreshTicks.value++ }
            assertThat(states.next()).isEqualTo(Stored.Available(1))
            failure.complete(IOException("unreadable"))
            assertThat(states.next()).isEqualTo(Stored.Unavailable)

            assertThat(states.next()).isEqualTo(Stored.Available(2))
            coroutineContext.cancelChildren()
        }

    @Test
    fun storeThatStaysLockedIsReopenedAtAPaceAndOnlyInTheForeground() =
        runBlocking<Unit> {
            canReopen.value = true
            collectStates(from = alwaysLocked)

            delay(REOPENING_MS)
            assertThat(reads).isIn(2..MAX_READS_WHILE_REOPENING)

            canReopen.value = false
            delay(SETTLE_MS)
            val readsInTheBackground = reads
            delay(QUIET_MS)
            assertThat(reads).isEqualTo(readsInTheBackground)
            coroutineContext.cancelChildren()
        }
}
