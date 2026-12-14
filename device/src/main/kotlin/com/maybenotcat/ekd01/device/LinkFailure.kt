package com.maybenotcat.ekd01.device

import java.util.concurrent.atomic.AtomicReference

/** Callbacks and the connection coroutine can report the same failure in either order. */
internal class LinkFailure {
    private val first = AtomicReference<String?>(null)
    fun record(message: String): String {
        first.compareAndSet(null, message)
        return checkNotNull(first.get())
    }

    fun reason(fallback: String?): String? = first.get() ?: fallback
}
