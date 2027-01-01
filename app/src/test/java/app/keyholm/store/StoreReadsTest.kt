package app.keyholm.store

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.util.concurrent.Executors

private const val TIMEOUT_MS = 5_000L
private const val HANDLING_MS = 200L
private const val READER_THREAD = "store-reader"

class StoreReadsTest {
    private val reader = Executors.newSingleThreadExecutor { Thread(it, READER_THREAD) }.asCoroutineDispatcher()

    @Test
    fun valuesAreReadOnTheGivenContext() =
        runBlocking<Unit> {
            val threads = flow { emit(Thread.currentThread().name) }.flowOnKeepingFailures(reader).toList()

            assertThat(threads.single()).startsWith(READER_THREAD)
            reader.close()
        }

    @Test
    fun failureReachesTheCollectorAfterTheValuesBeforeIt() =
        runBlocking<Unit> {
            val values = mutableListOf<Int>()
            val failure =
                assertThrows<IOException> {
                    runBlocking {
                        flow {
                            emit(1)
                            emit(2)
                            throw IOException("closed")
                        }.flowOnKeepingFailures(reader).collect { values += it }
                    }
                }

            assertThat(values).containsExactly(1, 2).inOrder()
            assertThat(failure).hasMessageThat().isEqualTo("closed")
            reader.close()
        }

    @Test
    fun failureWhileAValueIsStillHandledIsCaughtDownstream() =
        runBlocking<Unit> {
            val handling = CompletableDeferred<Unit>()
            val values =
                withTimeout(TIMEOUT_MS) {
                    val seen = mutableListOf<String>()
                    flow {
                        emit("read")
                        // Fail while the collector is still handling the value
                        handling.await()
                        throw IOException("closed")
                    }.flowOnKeepingFailures(reader)
                        .catch { emit("caught ${it.message}") }
                        .collect {
                            seen += it
                            if (it == "read") {
                                handling.complete(Unit)
                                delay(HANDLING_MS)
                            }
                        }
                    seen
                }

            assertThat(values).containsExactly("read", "caught closed").inOrder()
            reader.close()
        }
}
