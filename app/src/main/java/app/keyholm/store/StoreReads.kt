package app.keyholm.store

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.coroutines.CoroutineContext

/**
 * Reads a store on [context], like [flowOn], but lets `catch` and `retryWhen` handle every failed read.
 *
 * A store can close while the collector is still busy with the last value. With plain [flowOn], that failure also
 * cancels the collector's work on the value. `catch` and `retryWhen` then see both sides fail and rethrow the
 * failure, which crashes the app.
 *
 * Here the failure is passed on like a normal value and only thrown once the collector is done with the last one.
 *
 * Don't put `combine`, `flatMapLatest` or another [flowOn] between this and the `catch` or `retryWhen`: they would
 * bring the problem back.
 */
internal fun <T> Flow<T>.flowOnKeepingFailures(context: CoroutineContext): Flow<T> =
    map { Result.success(it) }
        .catch { emit(Result.failure(it)) }
        .flowOn(context)
        .map { it.getOrThrow() }
