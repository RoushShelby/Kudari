package com.kudari.app.data.garage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarageAchievementTest {
    private val store = GarageStore(ApplicationProvider.getApplicationContext<Context>())

    @Test fun anAchievementKeepsTheTimeItWasFirstEarned() {
        store.earn(GarageAchievement.BETA_TESTER, 2_000L)
        store.earn(GarageAchievement.BETA_TESTER, 3_000L)
        assertEquals(mapOf(GarageAchievement.BETA_TESTER to 2_000L), store.achievements)
        // A backup can know an earlier time than this phone does.
        store.earn(GarageAchievement.BETA_TESTER, 1_000L)
        assertEquals(1_000L, store.achievements[GarageAchievement.BETA_TESTER])
        assertTrue(store.betaTester)
    }

    @Test fun betaTesterIsOnlyShownToThoseWhoHaveIt() {
        assertTrue(GarageAchievement.newestFirst(emptyMap()).isEmpty())
        assertFalse(GarageAchievement.BETA_TESTER in GarageAchievement.shownTo(emptyMap()))
        val earned = mapOf(GarageAchievement.BETA_TESTER to 1L)
        assertTrue(GarageAchievement.BETA_TESTER in GarageAchievement.shownTo(earned))
        assertEquals(listOf(GarageAchievement.BETA_TESTER), GarageAchievement.newestFirst(earned))
    }

    @Test fun everyAchievementHasItsPicture() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        for (a in GarageAchievement.entries) a.assetPath?.let { path -> assets.open(path).use { assertTrue(it.read() >= 0) } }
        // Only Beta Tester is drawn in code, and no picture is left over.
        val pictures = GarageAchievement.entries.filter { it != GarageAchievement.BETA_TESTER }.map { it.assetPath }
        assertEquals(pictures.toSet(), assets.list("garage/achievements")!!.map { "garage/achievements/$it" }.toSet())
    }

    @Test fun countsOnlyGoUpAndSurviveABackup() {
        repeat(3) { store.countUp(GarageCounter.CARD_FLIPS) }
        val saved = store.countsJson()
        store.restoreCounts(saved.put("card_flips", 2).put("garage_changes", 7))
        assertEquals(3, store.count(GarageCounter.CARD_FLIPS))
        assertEquals(7, store.count(GarageCounter.GARAGE_CHANGES))
        store.restoreCounts(null)
        assertEquals(3, store.count(GarageCounter.CARD_FLIPS))
    }

    @Test fun textUsesTheDriversUnits() {
        val a = GarageAchievement.THE_1000K
        assertEquals("621 miles in one month", a.description(useMetric = false))
        assertEquals("1,000 km in one month", a.description(useMetric = true))
        // Never looks finished before it is.
        assertEquals("999 / 1,000 km", a.progressText(621.3, useMetric = true))
        assertEquals("1,000 / 1,000 km", a.progressText(621.37, useMetric = true))
        assertEquals("341 / 1,000 mi", GarageAchievement.DEVILS_MACHINE.progressText(341.9, useMetric = false))
        assertEquals("62 / 100", GarageAchievement.HAIRPIN_HUNTER.progressText(62.0, useMetric = true))
        assertEquals(null, GarageAchievement.FIRST_PASS.progressText(0.0, useMetric = false))
    }

    @Test fun savedKeysAreUnique() {
        assertEquals(GarageAchievement.entries.size, GarageAchievement.entries.map { it.key }.toSet().size)
    }
}
