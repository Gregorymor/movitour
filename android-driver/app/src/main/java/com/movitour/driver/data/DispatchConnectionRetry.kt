package com.movitour.driver.data

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Retry only a transient transport failure. Never retry a server rejection or a cancelled screen. */
internal class DispatchConnectionException(cause: Throwable? = null) :
    IOException("No se recibió respuesta de la central.", cause)

internal fun Throwable.isDispatchTransportFailure(): Boolean =
    generateSequence(this) { it.cause }.take(8).any { it is IOException }

internal suspend fun <T : Any> retryDispatchConnection(
    timeoutMs: Long = 6000L,
    retryDelayMs: Long = 750L,
    block: suspend () -> T
): T {
    var failure: Throwable? = null
    repeat(2) { attempt ->
        try {
            val value = withTimeoutOrNull(timeoutMs) { block() }
            if (value != null) return value
            failure = DispatchConnectionException()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (!e.isDispatchTransportFailure()) throw e
            failure = e
        }
        if (attempt == 0) delay(retryDelayMs)
    }
    throw DispatchConnectionException(failure)
}
