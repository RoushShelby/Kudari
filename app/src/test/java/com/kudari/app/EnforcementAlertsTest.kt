package com.kudari.app

import com.kudari.app.model.EnforcementAlerts
import com.kudari.app.model.RoadReportType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Police and camera alerts are hidden, and can't be reported, where they are banned. */
class EnforcementAlertsTest {
  @After fun reset() = EnforcementAlerts.setCountry("us")

  @Test fun allowedInUsAndUnknown() {
    assertTrue(EnforcementAlerts.allowedIn("us"))
    assertTrue(EnforcementAlerts.allowedIn(null))
  }

  @Test fun bannedInFranceAndGermany() {
    assertFalse(EnforcementAlerts.allowedIn("fr"))
    assertFalse(EnforcementAlerts.allowedIn("DE"))
  }

  @Test fun hiddenWhereBanned() {
    EnforcementAlerts.setCountry("fr")
    val types = EnforcementAlerts.visibleTypes()
    assertFalse(RoadReportType.POLICE in types)
    assertFalse(RoadReportType.SPEED_CAMERA in types)
    assertEquals(
      listOf(RoadReportType.HAZARD),
      EnforcementAlerts.visible(listOf(RoadReportType.POLICE, RoadReportType.HAZARD, RoadReportType.SPEED_CAMERA)) { it }
    )
  }

  @Test fun allTypesInUs() {
    EnforcementAlerts.setCountry("us")
    assertEquals(RoadReportType.entries, EnforcementAlerts.visibleTypes())
  }
}
