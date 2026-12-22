package com.movitour.driver.data

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DispatchConnectionRetryTest {
    @Test fun retriesTransientConnectionOnce() = runBlocking {
        var count = 0
        val result = retryDispatchConnection(retryDelayMs = 1) {
            if (++count == 1) throw IOException("Disconnected")
            "en_espera"
        }
        assertEquals("en_espera", result)
        assertEquals(2, count)
    }

    @Test fun neverRetriesRejectedRide() = runBlocking {
        var count = 0
        val result = retryDispatchConnection(retryDelayMs = 1) { count++; false }
        assertFalse(result)
        assertEquals(1, count)
    }

    @Test fun neverRetriesOtherFailure() = runBlocking {
        var count = 0
        try {
            retryDispatchConnection(retryDelayMs = 1) {
                count++
                throw IllegalStateException("forbidden")
            }
            fail("Expected original exception")
        } catch (_: IllegalStateException) { assertEquals(1, count) }
    }

    @Test fun cancellationDoesNotReplay() = runBlocking {
        var count = 0
        try {
            retryDispatchConnection(retryDelayMs = 1) {
                count++
                throw CancellationException("screen closed")
            }
            fail("Expected cancellation")
        } catch (_: CancellationException) { assertEquals(1, count) }
    }

    @Test fun doesNotClaimSuccessAfterTimeout() = runBlocking {
        var count = 0
        try {
            retryDispatchConnection(timeoutMs = 20, retryDelayMs = 1) {
                count++
                delay(200)
                true
            }
            fail("Expected connection error")
        } catch (_: DispatchConnectionException) { assertEquals(2, count) }
    }
}
