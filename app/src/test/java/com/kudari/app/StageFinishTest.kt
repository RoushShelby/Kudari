package com.kudari.app

import com.kudari.app.ui.viewmodel.stageFinish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A stage run that went over a posted limit is not timed unless the driver opted in. */
class StageFinishTest {
  @Test fun cleanRunIsTimed() {
    assertEquals(65_000L, stageFinish(65_000L, overLimit = false, timeOverLimit = false).first)
  }

  @Test fun overPostedLimitIsNotTimedByDefault() {
    val (time, message) = stageFinish(65_000L, overLimit = true, timeOverLimit = false)
    assertNull(time)
    assertTrue(message.contains("not timed"))
  }

  @Test fun optInTimesRunButSaysItWentOver() {
    val (time, message) = stageFinish(65_000L, overLimit = true, timeOverLimit = true)
    assertEquals(65_000L, time)
    assertTrue(message.contains("over the posted limit"))
  }
}
