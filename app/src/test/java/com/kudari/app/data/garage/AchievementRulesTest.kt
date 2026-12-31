package com.kudari.app.data.garage

import com.kudari.app.data.garage.GarageAchievement.*
import com.kudari.app.data.roads.RoadEntry
import com.kudari.app.data.roads.RoadPass
import com.kudari.app.data.roads.RoadTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AchievementRulesTest {
    // Made-up drives around Austin, Texas.
    private val zone = TimeZone.getTimeZone("America/Chicago")
    private val here = RouteEnds(30.27, -97.74, 30.27, -97.74)
    private val away = RouteEnds(30.27, -97.74, 30.40, -97.74)
    private var next = 0

    /** A moment in June 2026, on the driver's own clock. June 6 is a Saturday. */
    private fun june(day: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance(zone).run {
        clear()
        set(2026, Calendar.JUNE, day, hour, minute)
        timeInMillis
    }

    private fun drive(
        finished: Long,
        miles: Double = 10.0,
        minutes: Int = 20,
        car: String = "a",
        ends: RouteEnds? = away,
        roadMiles: Double = miles
    ) = AchievementDrive("d${next++}", car, finished, minutes * 60L, miles * 1609.344, ends, roadMiles * 1609.344)

    private fun check(vararg drives: AchievementDrive) = check(AchievementFacts(drives.toList()))
    private fun check(facts: AchievementFacts) = AchievementRules.check(facts, nowMs = 99L, zone = zone)
    private fun Map<GarageAchievement, AchievementProgress>.has(a: GarageAchievement) = getValue(a).reachedAtMs != null

    private fun road(tier: RoadTier, firstMs: Long, passes: List<RoadPass> = emptyList(), highway: Boolean = false) = RoadEntry(
        id = 1, title = "Road", tier = tier, twistiness = 0f, corners = emptyList(), drivenMeters = 0.0, totalMeters = null,
        canLookUpWhole = false, firstDrivenMs = firstMs, firstVehicleId = "", lastDrivenMs = firstMs, drives = passes.size,
        driven = emptyList(), notDriven = emptyList(), ends = null, wayIds = emptySet(), isMainHighway = highway, passes = passes
    )

    @Test fun nothingIsEarnedWithoutDrives() {
        val none = check(AchievementFacts(emptyList(), roads = emptyList()))
        assertTrue(none.values.all { it.reachedAtMs == null && it.amount == 0.0 })
        // Every open achievement is worked out. A new one without a rule fails here.
        assertEquals(GarageAchievement.entries.filter { it.stillOpen }.toSet(), none.keys)
    }

    @Test fun milesAddUpAndAreDatedByTheDriveThatGotThere() {
        val drives = List(4) { drive(june(1 + it, 12), miles = 100.0, car = if (it % 2 == 0) "a" else "b") }
        val now = check(*drives.reversed().toTypedArray())
        assertEquals(drives[3].finishedAtMs, now.getValue(GREEN_HELL).reachedAtMs)
        assertEquals(400.0, now.getValue(EIGHT_SIX).amount, 1e-6)
        assertFalse(now.has(EIGHT_SIX))
        // One car at a time.
        assertEquals(200.0, now.getValue(DEVILS_MACHINE).amount, 1e-6)
    }

    @Test fun aMonthStartsOverOnTheDriversOwnCalendar() {
        // 11 PM on June 30 is already July in UTC.
        val june = drive(june(30, 23), miles = 400.0)
        assertFalse(check(june, drive(june(31, 12), miles = 400.0)).has(THE_1000K))
        assertTrue(check(june, drive(june(2, 12), miles = 400.0)).has(THE_1000K))
    }

    @Test fun streaksNeedEveryDay() {
        val days = (1..30).map { drive(june(it, 12)) }
        assertEquals(days.last().finishedAtMs, check(*days.toTypedArray()).getValue(IRON_STREAK).reachedAtMs)
        val gap = check(*(days - days[10]).toTypedArray()).getValue(IRON_STREAK)
        assertNull(gap.reachedAtMs)
        assertEquals(19.0, gap.amount, 0.0)
        // Two drives on one day are one day.
        assertEquals(1.0, check(drive(june(1, 9)), drive(june(1, 18))).getValue(IRON_STREAK).amount, 0.0)
    }

    @Test fun sundaysInARow() {
        val sundays = listOf(7, 14, 21, 28).map { drive(june(it, 12)) }
        assertTrue(check(*sundays.toTypedArray(), drive(june(10, 12))).has(SUNDAY_BEST))
        assertFalse(check(sundays[0], sundays[1], sundays[3], drive(june(20, 12)), drive(june(22, 12))).has(SUNDAY_BEST))
    }

    @Test fun oneCarOnTwentyDaysOfAMonth() {
        val days = (1..20).map { drive(june(it, 12)) }
        assertTrue(check(*days.toTypedArray()).has(DAILY_DRIVEN))
        assertFalse(check(*days.mapIndexed { i, d -> if (i == 3) drive(d.finishedAtMs, car = "b") else d }.toTypedArray()).has(DAILY_DRIVEN))
    }

    @Test fun nightsAndMornings() {
        // The sun comes up around 6:30 there in June.
        assertTrue(check(drive(june(3, 5, 30))).has(TOFU_DELIVERY))
        assertFalse(check(drive(june(3, 7, 0))).has(TOFU_DELIVERY))
        assertFalse(check(drive(june(3, 23, 0))).has(TOFU_DELIVERY))
        assertEquals(1.0, check(drive(june(3, 0, 10)), drive(june(3, 23, 0)), drive(june(3, 12))).getValue(MIDNIGHT_MEMBER).amount, 0.0)
        assertTrue(check(drive(june(6, 8, 50))).has(CARS_AND_COFFEE))
        assertFalse("a weekday", check(drive(june(5, 8, 50))).has(CARS_AND_COFFEE))
        assertFalse("still Friday night", check(drive(june(6, 1, 0))).has(CARS_AND_COFFEE))
    }

    @Test fun aLoopIsNotThereAndBack() {
        assertTrue(check(drive(june(1, 12), miles = 9.2, ends = here)).has(LOOP_LINE))
        assertFalse(check(drive(june(1, 12), miles = 9.2, ends = here, roadMiles = 4.7)).has(LOOP_LINE))
        assertFalse(check(drive(june(1, 12), miles = 9.2, ends = away)).has(LOOP_LINE))
        assertTrue(check(drive(june(1, 12), miles = 31.0, ends = here, roadMiles = 16.0)).has(JUST_GETTING_GAS))
        assertFalse(check(drive(june(1, 12), miles = 31.0, ends = null)).has(JUST_GETTING_GAS))
    }

    @Test fun aCarThatSatForAMonth() {
        val before = drive(june(1, 12), car = "a")
        val other = drive(june(15, 12), car = "b")
        assertTrue(check(before, other, drive(june(31, 13), car = "a")).has(GARAGE_QUEEN))
        assertFalse(check(before, other, drive(june(29, 13), car = "a")).has(GARAGE_QUEEN))
    }

    @Test fun roadsAndCurves() {
        val night = drive(june(3, 23, 30), miles = 70.0, minutes = 60)
        val day = drive(june(4, 13), miles = 70.0, minutes = 60)
        fun pass(d: AchievementDrive, miles: Double, corners: Int = 0, hairpins: Int = 0) =
            RoadPass(d.id, d.finishedAtMs, miles * 1609.344, corners, hairpins)
        val twisty = road(RoadTier.TWISTY, night.finishedAtMs, listOf(pass(night, 5.0, 90, 60), pass(day, 5.0, 100, 50)))
        val other = road(RoadTier.STRAIGHT, day.finishedAtMs, listOf(pass(day, 5.0, 60)))
        val highway = road(RoadTier.STRAIGHT, night.finishedAtMs, listOf(pass(night, 30.0), pass(day, 55.0)), highway = true)
        val second = road(RoadTier.STRAIGHT, night.finishedAtMs, listOf(pass(night, 22.0)), highway = true)

        val now = check(AchievementFacts(listOf(night, day), roads = listOf(twisty, other, highway, second)))
        assertEquals(night.finishedAtMs, now.getValue(FIRST_PASS).reachedAtMs)
        assertEquals(day.finishedAtMs, now.getValue(HAIRPIN_HUNTER).reachedAtMs)
        assertEquals(day.finishedAtMs, now.getValue(CORNERS_156).reachedAtMs)
        assertEquals(160.0, now.getValue(CORNERS_156).amount, 0.0)
        assertEquals(night.finishedAtMs, now.getValue(BAYSHORE_RUN).reachedAtMs)
        assertEquals(4.0, now.getValue(OFF_THE_MAP).amount, 0.0)
        assertEquals(2.0, now.getValue(HOME_COURSE).amount, 0.0)

        val byDay = check(AchievementFacts(listOf(night, day), roads = listOf(highway)))
        assertFalse("only by night", byDay.has(BAYSHORE_RUN))
        // Without the Road Book there is nothing to say about roads yet.
        assertNull(check(night, day)[FIRST_PASS])
    }

    @Test fun theGarageAndFriends() {
        val met = listOf(june(1, 10), june(1, 11), june(1, 12), june(2, 12))
        fun friends(vararg who: String) = check(AchievementFacts(emptyList(), friends = who.mapIndexed { i, w -> MetFriend(w, met[i]) }))
        assertEquals(met[2], friends("x", "y", "z").getValue(PARKING_AREA_MEET).reachedAtMs)
        assertFalse("one friend with two cars", friends("x", "x", "y", "z").has(PARKING_AREA_MEET))
        assertEquals(4.0, friends("x", "x", "y", "z").getValue(FULL_BINDER).amount, 0.0)

        val now = check(AchievementFacts(emptyList(), carsAddedAtMs = listOf(9, 5), hasOwnArt = true, cardFlips = 10, garageChanges = 9))
        assertEquals(9L, now.getValue(TWO_CAR_PROBLEM).reachedAtMs)
        assertFalse(now.has(BUILT_NOT_BOUGHT))
        assertNotNull(now.getValue(THE_LOOK_BACK).reachedAtMs)
        assertFalse(now.has(JUST_ONE_MORE_MOD))
    }

    @Test fun theSunKnowsWhereItIs() {
        // Austin, June 21, 2026: up at 6:30 AM and down at 8:36 PM, on daylight time.
        assertTrue(SunClock.isDark(june(21, 6, 24), 30.27, -97.74))
        assertFalse(SunClock.isDark(june(21, 6, 36), 30.27, -97.74))
        assertFalse(SunClock.isDark(june(21, 20, 30), 30.27, -97.74))
        assertTrue(SunClock.isDark(june(21, 20, 42), 30.27, -97.74))
    }
}
