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
    fun `highway calls at 2 miles, half a mile, then the turn with its distance and at the corner`() {
        val p = VoicePromptPlanner()
        var now = 1_000L
        fun at(d: Double): String? {
            now += 6_000L
            return p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, d, cornerAt = 9_000.0), 60.0, false, rally = false, nowMs = now)
        }
        assertNull(at(4_000.0))
        assertEquals("In 2 miles, turn left onto Main Street.", at(3_215.0))
        assertNull(at(2_000.0))
        assertEquals("In half a mile, turn left onto Main Street.", at(800.0))
        assertNull(at(400.0))
        // 60 mph x 10 s is about 270 m, and about 200 m are left when the words are heard.
        assertNull(at(280.0))
        assertEquals("In 600 feet, turn left onto Main Street.", at(265.0))
        assertNull(at(140.0))
        // 60 mph x 4.5 s is about 120 m: once more at the corner.
        assertEquals("Turn left onto Main Street.", at(118.0))
        assertNull(at(60.0))
        assertNull(at(10.0))
    }

    @Test
    fun `city streets get a quarter mile call, then the turn`() {
        val p = VoicePromptPlanner()
        fun at(d: Double) = p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d), 30.0, false, rally = false)
        assertNull(at(600.0))
        assertEquals("In a quarter mile, turn right onto Main Street.", at(400.0))
        assertNull(at(200.0))
        assertEquals("Turn right onto Main Street.", at(130.0))
    }

    @Test
    fun `braking for the corner does not hold the turn call back`() {
        val p = VoicePromptPlanner()
        var now = 1_000L
        fun at(d: Double, mph: Double): String? {
            now += 1_000L
            return p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d), mph, false, rally = false, nowMs = now)
        }
        assertEquals("In half a mile, turn right onto Main Street.", at(700.0, 45.0))
        assertNull(at(230.0, 40.0))
        // 45 mph x 10 s, less a little for the slower approach. At 25 mph alone it would be 112 m.
        assertEquals("In 500 feet, turn right onto Main Street.", at(180.0, 25.0))
        // Slowing down for a light: the repeat waits until the corner is close.
        now += 8_000L
        assertNull(at(60.0, 10.0))
        assertEquals("Turn right onto Main Street.", at(38.0, 10.0))
    }

    @Test
    fun `the destination is announced earlier than a turn`() {
        val p = VoicePromptPlanner()
        fun at(d: Double) = p.next(guidance(PaceNoteGrade.FINISH, PaceDirection.STRAIGHT, d), 30.0, false, rally = false)
        assertEquals("In a quarter mile, you will arrive at your destination.", at(400.0))
        assertNull(at(210.0))
        assertEquals("Your destination is ahead.", at(195.0))
    }

    @Test
    fun `another place to turn first gets a distance, then the turn once it is passed`() {
        val p = VoicePromptPlanner()
        var now = 0L
        fun at(d: Double, other: Double = 70.0): String? {
            now += 6_000L
            return p.next(
                guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d).copy(otherTurnsBeforeMeters = listOf(other)),
                30.0, false, rally = false, nowMs = now
            )
        }
        assertEquals("In a quarter mile, turn right onto Main Street.", at(400.0))
        // 130 m out, heard about 95 m out: the other right is still ahead.
        assertEquals("In 300 feet, turn right onto Main Street.", at(130.0))
        assertNull(at(75.0))
        assertEquals("Turn right onto Main Street.", at(64.0))
        assertNull(at(20.0))
    }

    @Test
    fun `a wrong turn already passed changes nothing`() {
        val p = VoicePromptPlanner()
        fun at(d: Double) = p.next(
            guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d).copy(otherTurnsBeforeMeters = listOf(180.0)),
            30.0, false, rally = false
        )
        assertEquals("In a quarter mile, turn right onto Main Street.", at(400.0))
        assertNull(at(170.0))
        assertEquals("Turn right onto Main Street.", at(130.0))
        assertNull(at(60.0))
    }

    @Test
    fun `no repeat when the wrong turn is right before the corner`() {
        val p = VoicePromptPlanner()
        fun at(d: Double) = p.next(
            guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d).copy(otherTurnsBeforeMeters = listOf(35.0)),
            30.0, false, rally = false
        )
        assertEquals("In 300 feet, turn right onto Main Street.", at(130.0))
        assertNull(at(28.0))
        assertNull(at(10.0))
    }

    @Test
    fun `a turn at the end of a short street gets one call with its distance`() {
        // A left into a street about 90 m long, then a right at its end, with a path or an unmapped
        // road just before it. "Turn right" alone would be heard beside the wrong one.
        for (firstSeenAt in listOf(98.0, 86.0)) {
            val p = VoicePromptPlanner()
            var now = 0L
            fun at(d: Double, corner: Double, dir: PaceDirection): String? {
                now += 1_000L
                return p.next(guidance(PaceNoteGrade.SQUARE, dir, d, cornerAt = corner), 15.0, false, rally = false, nowMs = now)
            }
            at(10.0, 3_000.0, PaceDirection.LEFT)
            assertEquals(
                if (firstSeenAt > 90.0) "In 300 feet, turn right onto Main Street." else "In 200 feet, turn right onto Main Street.",
                at(firstSeenAt, 3_100.0, PaceDirection.RIGHT)
            )
            for (d in listOf(84.0, 60.0, 40.0, 25.0, 8.0)) assertNull(at(d, 3_100.0, PaceDirection.RIGHT))
        }
    }

    @Test
    fun `a turn right after another one is still just called`() {
        val p = VoicePromptPlanner()
        assertEquals("Turn right onto Main Street.", p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, 40.0), 15.0, false, rally = false))
    }

    @Test
    fun `turns at a light or stop sign say so`() {
        val light = guidance(PaceNoteGrade.SQUARE, PaceDirection.LEFT, 400.0).copy(control = RoadControlType.TRAFFIC_LIGHT)
        assertEquals("In a quarter mile, at the light, turn left onto Main Street.", VoicePromptPlanner.modernCall(light, 400.0, false))
        assertEquals("At the light, turn left onto Main Street.", VoicePromptPlanner.modernCall(light, null, false))
        val stop = light.copy(control = RoadControlType.STOP_SIGN)
        assertEquals("At the stop sign, turn left onto Main Street.", VoicePromptPlanner.modernCall(stop, null, false))
        assertEquals("500 feet, square left at the stop sign.", VoicePromptPlanner.rallyCall(stop, 150.0, false))
        // Another light comes first: "at the light" would send the driver down the wrong street.
        assertEquals("Turn left onto Main Street.", VoicePromptPlanner.modernCall(light.copy(controlIsNext = false), null, false))
    }

    @Test
    fun `a corner that shows up close only gets the calls still ahead`() {
        val p = VoicePromptPlanner()
        fun at(d: Double) = p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d), 30.0, false, rally = false)
        assertEquals("In 800 feet, turn right onto Main Street.", at(250.0))
        assertNull(at(200.0))
        assertEquals("Turn right onto Main Street.", at(90.0))
    }

    @Test
    fun `then is added only to the turn call`() {
        val p = VoicePromptPlanner()
        val into = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.LEFT, -90)
        fun at(d: Double) = p.next(guidance(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, d, into = into), 30.0, false, rally = false)
        assertEquals("In a quarter mile, turn right onto Main Street.", at(400.0))
        assertEquals("Turn right onto Main Street, then turn left.", at(90.0))
    }

    @Test
    fun `rally reads distance, note and what follows`() {
        val p = VoicePromptPlanner()
        val into = PaceNote(PaceNoteGrade.SQUARE, PaceDirection.RIGHT, 90)
        fun at(d: Double) = p.next(guidance(PaceNoteGrade.FOUR, PaceDirection.LEFT, d, into = into), 40.0, true, rally = true)
        assertEquals("800 meters, 4 left.", at(790.0))
        assertNull(at(500.0))
        assertEquals("150, 4 left into square right.", at(149.0))
        assertNull(at(100.0))
    }

    @Test
    fun `exits are called with the lane and exit number`() {
        val exit = PaceNoteGuidance(
            note = PaceNote(PaceNoteGrade.EXIT, PaceDirection.RIGHT, 15, exitNumber = "251"),
            distanceToTurnMeters = 800.0,
            roadName = null,
            destinations = "Hester's Crossing"
        )
        assertEquals(
            "In half a mile, take exit 251 on the right toward Hester's Crossing.",
            VoicePromptPlanner.modernCall(exit, 800.0, false)
        )
        assertEquals("Take the exit on the right", exit.note.instruction)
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
        // Rounded to the usual steps, so a call never sounds like "1.3 miles" or "650 feet".
        assertEquals("2 miles", VoicePromptPlanner.spokenDistance(3_190.0, false))
        assertEquals("1 mile", VoicePromptPlanner.spokenDistance(2_000.0, false))
        assertEquals("600 feet", VoicePromptPlanner.spokenDistance(195.0, false))
        assertEquals("1,000 feet", VoicePromptPlanner.spokenDistance(300.0, false))
        assertEquals("12 miles", VoicePromptPlanner.spokenDistance(19_500.0, false))
    }

    @Test
    fun `voice style is saved by name and defaults to casual`() {
        assertEquals(VoiceDirectionStyle.CASUAL, VoiceDirectionStyle.fromKey("CASUAL"))
        assertEquals(VoiceDirectionStyle.PACE_NOTES, VoiceDirectionStyle.fromKey("PACE_NOTES"))
        assertEquals(VoiceDirectionStyle.CASUAL, VoiceDirectionStyle.fromKey(null))
        assertEquals(VoiceDirectionStyle.CASUAL, VoiceDirectionStyle.fromKey("junk"))
    }

    @Test
    fun `voice mode steps through directions, alerts only and off`() {
        assertEquals(VoiceMode.ALERTS_ONLY, VoiceMode.DIRECTIONS.next())
        assertEquals(VoiceMode.OFF, VoiceMode.ALERTS_ONLY.next())
        assertEquals(VoiceMode.DIRECTIONS, VoiceMode.OFF.next())
        assertEquals(true, VoiceMode.ALERTS_ONLY.speaksAlerts)
        assertEquals(false, VoiceMode.ALERTS_ONLY.speaksDirections)
        assertEquals(false, VoiceMode.OFF.speaksAlerts)
        assertEquals(null, VoiceMode.fromKey("junk"))
    }
}
