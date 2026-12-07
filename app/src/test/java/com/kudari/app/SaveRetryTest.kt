package com.kudari.app

import com.kudari.app.ui.viewmodel.retryOnce
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A drive save that fails once is retried, so a brief database hiccup does not lose the drive. */
class SaveRetryTest {
  @Test fun failureThenSuccessSavesOnce() = runTest {
    var calls = 0
    val result = retryOnce(delayMs = 0) {
      calls++
      if (calls == 1) Result.failure(IllegalStateException("disk busy")) else Result.success("trip")
    }
    assertEquals("trip", result.getOrNull())
    assertEquals(2, calls)
  }

  @Test fun successIsNotRepeated() = runTest {
    var calls = 0
    retryOnce(delayMs = 0) { calls++; Result.success(Unit) }
    assertEquals(1, calls)
  }

  @Test fun twoFailuresReturnFailure() = runTest {
    val result = retryOnce(delayMs = 0) { Result.failure<Unit>(IllegalStateException("full")) }
    assertTrue(result.isFailure)
  }
}
