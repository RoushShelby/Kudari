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
        assertFalse(GarageAchievement.BETA_TESTER in GarageAchievement.leftToEarn(emptyMap()))
        val earned = mapOf(GarageAchievement.BETA_TESTER to 1L)
        assertEquals(listOf(GarageAchievement.BETA_TESTER), GarageAchievement.newestFirst(earned))
    }

    @Test fun savedKeysAreUnique() {
        assertEquals(GarageAchievement.entries.size, GarageAchievement.entries.map { it.key }.toSet().size)
    }
}
