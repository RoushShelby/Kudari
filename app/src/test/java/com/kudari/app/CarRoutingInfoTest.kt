package com.kudari.app

import androidx.car.app.navigation.model.Maneuver
import com.kudari.app.auto.CarRoutingInfo
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pace notes map to the matching Android Auto turn arrows. */
class CarRoutingInfoTest {
  private fun type(grade: PaceNoteGrade, dir: PaceDirection, exit: Int? = null) =
    CarRoutingInfo.maneuverType(PaceNote(grade, dir, turnAngleDeg = 0, roundaboutExit = exit))

  @Test fun turns() {
    assertEquals(Maneuver.TYPE_TURN_NORMAL_LEFT, type(PaceNoteGrade.SQUARE, PaceDirection.LEFT))
    assertEquals(Maneuver.TYPE_TURN_SLIGHT_RIGHT, type(PaceNoteGrade.SIX, PaceDirection.RIGHT))
    assertEquals(Maneuver.TYPE_TURN_SHARP_LEFT, type(PaceNoteGrade.HAIRPIN, PaceDirection.LEFT))
    assertEquals(Maneuver.TYPE_KEEP_RIGHT, type(PaceNoteGrade.KEEP, PaceDirection.RIGHT))
  }

  @Test fun specialNotes() {
    assertEquals(Maneuver.TYPE_DESTINATION, type(PaceNoteGrade.FINISH, PaceDirection.STRAIGHT))
    assertEquals(Maneuver.TYPE_STRAIGHT, type(PaceNoteGrade.START, PaceDirection.STRAIGHT))
    assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW, type(PaceNoteGrade.ROUNDABOUT, PaceDirection.RIGHT, exit = 2))
    assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_CCW, type(PaceNoteGrade.ROUNDABOUT, PaceDirection.RIGHT))
  }
}
