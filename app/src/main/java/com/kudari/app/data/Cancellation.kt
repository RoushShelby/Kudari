package com.kudari.app.data

import kotlin.coroutines.cancellation.CancellationException

/**
 * Rethrows coroutine cancellation. Call it first in any `catch (e: Exception)` inside suspend code,
 * so a cancelled search or route request ends quietly instead of being reported as a failure or an
 * empty result.
 */
fun Throwable.rethrowIfCancellation() {
    if (this is CancellationException) throw this
}
