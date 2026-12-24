package com.kudari.app.data.garage

import com.kudari.app.data.TripRepository
import com.kudari.app.model.DriverPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarageBackupTest {
    private val backup = GarageBackup(
        cars = listOf(
            GarageCarEntity("car-1", "WRX", 1_000L, 2_000L, backgroundKey = "rally"),
            GarageCarEntity("car-2", "Hatch", 3_000L, 3_000L, presetKey = "hatch-red", photoFirst = true)
        ),
        activeCarId = "car-2",
        achievements = mapOf(GarageAchievement.BETA_TESTER to 4_000L)
    )

    @Test fun theGarageComesBackFromTheDriveBackup() {
        val snapshot = TripRepository.buildSnapshot(emptyList(), DriverPreferences(), 42L, garage = backup.toJson())
        assertEquals(backup, GarageBackup.fromJson(JSONObject(snapshot.toString()).getJSONObject("garage")))
    }

    @Test fun badCarIdsAreLeftOut() {
        val json = backup.toJson()
        json.getJSONArray("cars").getJSONObject(0).put("id", "../databases")
        assertEquals(listOf("car-2"), GarageBackup.fromJson(json).cars.map { it.id })
    }

    @Test fun anEmptyBackupGivesNoAchievement() {
        val empty = GarageBackup.fromJson(JSONObject())
        assertTrue(empty.cars.isEmpty())
        assertTrue(empty.achievements.isEmpty())
    }
}
