package com.kudari.app.auto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.car.app.model.Distance
import com.kudari.app.navigation.PaceDirection
import com.kudari.app.navigation.PaceNote
import com.kudari.app.navigation.PaceNoteGrade
import com.kudari.app.navigation.PaceNoteGuidance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarRoutingRallyWordingTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun gradedCornerPutsDirectionAndRoadFirstAndRallyCallLast() {
        val guidance = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.THREE, PaceDirection.LEFT, turnAngleDeg = -70),
            distanceToTurnMeters = 250.0,
            roadName = "Lime Creek Rd",
            remainingMeters = 4_000.0
        )

        val cue = CarRoutingInfo.rallyCue(guidance)

        assertEquals("Turn left onto Lime Creek Rd · 3 Left", cue)
    }

    @Test
    fun templateStepOmitsIntoFollowUpWhileTripStepIncludesIt() {
        val guidance = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.FOUR, PaceDirection.LEFT, turnAngleDeg = -55),
            distanceToTurnMeters = 180.0,
            roadName = "Volente Rd",
            intoNote = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, turnAngleDeg = 90),
            remainingMeters = 3_000.0
        )

        val templateStep = CarRoutingInfo.buildStep(context, guidance, includeInto = false)
        val tripStep = CarRoutingInfo.buildStep(context, guidance, includeInto = true)

        assertEquals("Turn left onto Volente Rd · 4 Left", templateStep.cue?.toString())
        assertFalse(templateStep.cue?.toString().orEmpty().contains("into Sq Right"))
        assertEquals("Turn left onto Volente Rd · 4 Left, into Sq Right", tripStep.cue?.toString())
        assertEquals("Volente Rd", templateStep.road?.toString())
        assertEquals("Volente Rd", tripStep.road?.toString())
    }

    @Test
    fun hairpinAndSquarePutRallyCalloutAtEnd() {
        val square = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, turnAngleDeg = 90),
            distanceToTurnMeters = 100.0,
            roadName = "Main St",
            remainingMeters = 1_000.0
        )
        val hairpin = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.HAIRPIN, PaceDirection.LEFT, turnAngleDeg = -175),
            distanceToTurnMeters = 100.0,
            roadName = null,
            remainingMeters = 1_000.0
        )

        assertTrue(CarRoutingInfo.rallyCue(square).endsWith(" · Sq Right"))
        assertTrue(CarRoutingInfo.rallyCue(square).startsWith("Turn right onto Main St"))
        assertTrue(CarRoutingInfo.rallyCue(hairpin).endsWith(" · Hp Left"))
    }

    @Test
    fun nonCornerGradesUseSpokenInstructionCleanly() {
        val exit = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.EXIT, PaceDirection.RIGHT, turnAngleDeg = 20, exitNumber = "261"),
            distanceToTurnMeters = 600.0,
            roadName = null,
            destinations = "Georgetown",
            remainingMeters = 8_000.0
        )
        val finish = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.FINISH, PaceDirection.STRAIGHT, turnAngleDeg = 0),
            distanceToTurnMeters = 80.0,
            roadName = null,
            remainingMeters = 80.0
        )

        assertEquals("Take exit 261 on the right toward Georgetown", CarRoutingInfo.rallyCue(exit))
        assertEquals("Arrive at your destination", CarRoutingInfo.rallyCue(finish))
    }

    @Test
    fun turnDistanceIsRoundedLikeThePhone() {
        val feet = CarRoutingInfo.distance(348.9 / 3.28084, metric = false)
        assertEquals(Distance.UNIT_FEET, feet.displayUnit)
        assertEquals(300.0, feet.displayDistance, 0.0)

        val far = CarRoutingInfo.distance(800.0, metric = false)
        assertEquals(Distance.UNIT_MILES, far.displayUnit)

        val meters = CarRoutingInfo.distance(106.3, metric = true)
        assertEquals(Distance.UNIT_METERS, meters.displayUnit)
        assertEquals(100.0, meters.displayDistance, 0.0)
    }
}
