package com.maybenotcat.ekd01.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GattWriteRetryTest {
    @Test fun busyAndCongestionRetryWithoutLosingThePacket() = runTest {
        var attempts = 0
        val result = retryGattWrite {
            if (++attempts < 4) throw GattWriteBusy("busy")
            236
        }
        assertEquals(236, result)
        assertEquals(4, attempts)
    }
    @Test fun persistentCongestionIsBounded() = runTest {
        var attempts = 0
        try {
            retryGattWrite { attempts++; throw GattWriteBusy("congested") }
            fail("Expected a failure")
        } catch (_: GattWriteBusy) { assertEquals(6, attempts) }
    }
    @Test fun fatalErrorsAndCancellationAreNotRetried() = runTest {
        for (error in listOf(IllegalStateException("disconnected"), CancellationException("cancelled"))) {
            var attempts = 0
            try {
                retryGattWrite { attempts++; throw error }
                fail("Expected the original failure")
            } catch (caught: Exception) {
                assertSame(error, caught)
                assertEquals(1, attempts)
            }
        }
    }
}
