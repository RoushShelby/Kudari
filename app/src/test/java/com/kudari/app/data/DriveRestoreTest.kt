package com.kudari.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.garage.GarageAchievement
import com.kudari.app.data.garage.GarageBackup
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.model.SpeedSample
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Moving to a new phone (or a reinstall) with a connection that drops while the backup comes back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveRestoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java)
        .allowMainThreadQueries().build()
    private val prefs = LocalBackupPreferencesStore(context)

    /** A Drive folder with one backup in it. */
    private class FakeDrive(context: Context, val files: MutableMap<String, String>) : DriveBackupClient(context) {
        var signal = true
        var failOn: String? = null

        override suspend fun requireAccessToken(): String = if (signal) "token" else throw IOException("offline")

        override suspend fun findFileId(accessToken: String, folderId: String, fileName: String): String? =
            fileName.takeIf { it in files }

        override suspend fun downloadText(accessToken: String, fileId: String): String =
            if (fileId == failOn) throw IOException("connection lost") else files.getValue(fileId)

        override suspend fun uploadJson(
            accessToken: String,
            folderId: String,
            fileName: String,
            content: String,
            existingFileId: String?
        ): String {
            files[fileName] = content
            return fileName
        }
    }

    private val ownCar = GarageCarEntity(id = "own-car", name = "My WRX", createdAtMs = 5, updatedAtMs = 5)
    private val backup = JSONObject()
        .put("trips", JSONArray().put(JSONObject().put("id", "trip_old").put("title", "Hill run").put("createdAtMs", 1)))
        .put("garage", GarageBackup(listOf(ownCar), ownCar.id, mapOf(GarageAchievement.BETA_TESTER to 3L)).toJson())
    private val drive = FakeDrive(
        context,
        mutableMapOf(
            DriveBackupClient.BACKUP_FILE_NAME to backup.toString(),
            GarageBackup.pictureFileName(ownCar.id) to JSONObject().put("id", ownCar.id).toString()
        )
    )
    private val trips = TripRepository(
        context, db.localTripDao(), prefs, drive,
        garageRepository = GarageRepository(context, db.garageCarDao())
    )

    @After fun tearDown() = db.close()

    private fun inDrive() = JSONObject(drive.files.getValue(DriveBackupClient.BACKUP_FILE_NAME))
    private fun carsInDrive() = inDrive().getJSONObject("garage").getJSONArray("cars").length()

    @Test fun aCutOffRestoreNeverReplacesTheBackup() = runTest {
        prefs.setDriveFolder("folder", "My Drive / Kudari")
        drive.failOn = GarageBackup.pictureFileName(ownCar.id)
        assertTrue(trips.restoreFromDriveAndSync(applyRemotePreferences = true).isFailure)
        assertTrue(LocalBackupPreferencesStore(context).backupSettings.value.driveRestorePending)

        // A change on the phone wants to back up while the connection is still bad.
        assertTrue(runCatching { trips.syncToDrive() }.isFailure)
        assertEquals(backup.toString(), drive.files[DriveBackupClient.BACKUP_FILE_NAME])

        // Once it works again, the rest comes back first and only then goes up.
        drive.failOn = null
        trips.syncToDrive()
        assertEquals(listOf("own-car"), db.garageCarDao().getCars().map { it.id })
        assertEquals(1, carsInDrive())
        assertEquals("trip_old", inDrive().getJSONArray("trips").getJSONObject(0).getString("id"))
        assertFalse(LocalBackupPreferencesStore(context).backupSettings.value.driveRestorePending)
    }

    @Test fun afterARestoreChangesGoUpAsTheyAre() = runTest {
        prefs.setDriveFolder("folder", "My Drive / Kudari")
        assertTrue(trips.restoreFromDriveAndSync(applyRemotePreferences = true).isSuccess)
        db.localTripDao().deleteTripById("trip_old")
        trips.syncToDrive()
        assertEquals(0, inDrive().getJSONArray("trips").length())
        assertEquals(1, carsInDrive())
    }

    @Test fun aPhoneThatAlreadyBacksUpIsNotRestoredAgain() {
        assertFalse(prefs.backupSettings.value.driveRestorePending)
    }

    @Test fun aReinstallBringsTheDrivesBackBeforeBackingUp() = runTest {
        // Android's own backup returned the settings, folder included, but not the drives.
        prefs.setDriveFolder("folder", "My Drive / Kudari")
        prefs.setDriveRestored("folder")
        assertFalse(LocalBackupPreferencesStore(context).backupSettings.value.driveRestorePending)
        context.noBackupFilesDir.listFiles()?.forEach { it.delete() }

        val reinstalled = LocalBackupPreferencesStore(context)
        assertTrue(reinstalled.backupSettings.value.driveRestorePending)
        TripRepository(
            context, db.localTripDao(), reinstalled, drive,
            garageRepository = GarageRepository(context, db.garageCarDao())
        ).syncToDrive()
        assertEquals(listOf("trip_old"), db.localTripDao().getAllTripIds())
        assertEquals(1, inDrive().getJSONArray("trips").length())
        assertFalse(LocalBackupPreferencesStore(context).backupSettings.value.driveRestorePending)
    }

    @Test fun anUpdateOfAPhoneWithDrivesDoesNotRestore() {
        prefs.setDriveFolder("folder", "My Drive / Kudari")
        prefs.setDriveRestored("folder")
        context.noBackupFilesDir.listFiles()?.forEach { it.delete() }
        val saved = context.getDatabasePath(KudariDatabase.DATABASE_NAME)
        saved.parentFile?.mkdirs()
        saved.writeText("")
        assertFalse(LocalBackupPreferencesStore(context).backupSettings.value.driveRestorePending)
        saved.delete()
    }

    @Test fun savedDrivesReadTheirSamplesWhenAsked() {
        val samples = listOf(SpeedSample(1, 31.5, 45.0, 0.2), SpeedSample(2, 32.0, 45.0, 0.1))
        val entity = splitOne().copy(speedSamplesJson = encodeSpeedSamplesJson(samples))
        assertEquals(samples, entity.toDriveTrip().parsedSpeedSamples())
        assertEquals(entity.toDriveTrip(), entity.toDriveTrip())
        assertNotEquals(entity.toDriveTrip(), splitOne().toDriveTrip())
        assertEquals(entity.toDriveTrip().speedSamples, samples.map { it.toFirestoreMap() })
        assertEquals(0, splitOne().copy(speedSamplesJson = "not json").toDriveTrip().speedSamples.size)
    }

    private fun splitOne() = TripRepository.splitSnapshotTrips(backup).readable.single()
}
