package com.maybenotcat.ekd01.device

import kotlinx.coroutines.delay

/** Busy submissions and completed congestion callbacks are safe to resubmit. */
internal class GattWriteBusy(message: String) : Exception(message)

internal suspend fun <T> retryGattWrite(operation: suspend () -> T): T {
    var retries = 0
    while (true) {
        try { return operation() }
        catch (error: GattWriteBusy) {
            if (retries == 5) throw error
            delay(20L shl retries++)
        }
    }
}
