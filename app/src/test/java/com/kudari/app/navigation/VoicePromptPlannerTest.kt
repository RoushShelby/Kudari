package com.kudari.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicePromptPlannerTest {

    private fun guidance(
        grade: PaceNoteGrade,
        dir: PaceDirection,
        distance: Double,
        road: String? = "Main Street",
        into: PaceNote? = null,
        cornerAt: Double = 5_000.0,
        offRoute: Boolean = false
    ) = PaceNoteGuidance(
        note = PaceNote(grade, dir, if (dir == PaceDirection.LEFT) -90 else 90),
        distanceToTurnMeters = distance,
        roadName = road,
        intoNote = into,
        remainingMeters = 10_000.0 - cornerAt + distance,
        offRoute = offRoute
    )

    @Test
    fun `modern gives a heads-up then a now call, once each`() {
        val p = VoicePromptPlanner()
        // 30 mph is about 13.4 m/s: heads-up inside 402 m, now call inside 94 m.
        assertNull(p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, 900.0), 30.0, false, rally = false))
        assertEquals(
            "In a quarter mile, turn left onto Main Street.",
            p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, 400.0), 30.0, false, rally = false)
        )
        assertNull(p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, 300.0), 30.0, false, rally = false))
        assertEquals(
            "Turn left onto Main Street.",
            p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, 90.0), 30.0, false, rally = false)
        )
        assertNull(p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, 40.0), 30.0, false, rally = false))
    }

    @Test
    fun `rally reads distance, note and what follows`() {
        val p = VoicePromptPlanner()
        val into = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, 90)
        assertNull(p.next(guidance(PaceNoteGrade.FOUR, PaceDirection.LEFT, 500.0, into = into), 40.0, true, rally = true))
        assertEquals(
            "150, 4 left into square right.",
            p.next(guidance(PaceNoteGrade.FOUR, PaceDirection.LEFT, 152.0, into = into), 40.0, true, rally = true)
        )
        assertNull(p.next(guidance(PaceNoteGrade.FOUR, PaceDirection.LEFT, 100.0, into = into), 40.0, true, rally = true))
    }

    @Test
    fun `a new corner restarts the calls`() {
        val p = VoicePromptPlanner()
        assertEquals("Hairpin right.", p.next(guidance(PaceNoteGrade.HAIRPIN, PaceDirection.RIGHT, 20.0), 10.0, true, rally = true))
        assertEquals(
            "120, 6 left.",
            p.next(guidance(PaceNoteGrade.SIX, PaceDirection.LEFT, 120.0, cornerAt = 5_300.0), 10.0, true, rally = true)
        )
    }

    @Test
    fun `off route is said once`() {
        val p = VoicePromptPlanner()
        assertEquals("Rerouting.", p.next(guidance(PaceNoteGrade.THREE, PaceDirection.LEFT, 500.0, offRoute = true), 30.0, false, rally = false))
        assertNull(p.next(guidance(PaceNoteGrade.THREE, PaceDirection.LEFT, 500.0, offRoute = true), 30.0, false, rally = false))
    }

    @Test
    fun `roundabout and arrival phrasing`() {
        val round = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.ROUNDABOUT, PaceDirection.RIGHT, 30, roundaboutExit = 2),
            distanceToTurnMeters = 50.0,
            roadName = null
        )
        assertEquals("At the roundabout, take the 2nd exit.", VoicePromptPlanner.modernCall(round, null, false))
        assertEquals("Roundabout, exit 2.", VoicePromptPlanner.rallyCall(round, 20.0, true))
        val finish = guidance(PaceNoteGrade.FINISH, PaceDirection.STRAIGHT, 800.0)
        assertEquals("In half a mile, you will arrive at your destination.", VoicePromptPlanner.modernCall(finish, 800.0, false))
        assertEquals("Your destination is ahead.", VoicePromptPlanner.modernCall(finish, null, false))
    }

    @Test
    fun `spoken distances`() {
        assertEquals("500 feet", VoicePromptPlanner.spokenDistance(152.4, false))
        assertEquals("1.5 miles", VoicePromptPlanner.spokenDistance(2414.0, false))
        assertEquals("200 meters", VoicePromptPlanner.spokenDistance(203.0, true))
        assertEquals("2.5 kilometers", VoicePromptPlanner.spokenDistance(2500.0, true))
    }

    @Test
    fun `voice style is saved by name and defaults to pace notes`() {
        assertEquals(VoiceDirectionStyle.CASUAL, VoiceDirectionStyle.fromKey("CASUAL"))
        assertEquals(VoiceDirectionStyle.PACE_NOTES, VoiceDirectionStyle.fromKey(null))
        assertEquals(VoiceDirectionStyle.PACE_NOTES, VoiceDirectionStyle.fromKey("junk"))
    }
}
