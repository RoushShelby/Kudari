package com.kudari.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Backing up only what changed, without ever losing the backup that was there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phones = mutableListOf<Phone>()

    private inner class Phone(val drive: FakeBackupDrive) {
        val db = Room.inMemoryDatabaseBuilder(context, KudariDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.localTripDao()
        val prefs = LocalBackupPreferencesStore(context).also { it.setDriveFolder("folder", "My Drive / Kudari") }
        val trips = TripRepository(
            context, dao, prefs, drive,
            garageRepository = GarageRepository(context, db.garageCarDao())
        )

        suspend fun titles() = dao.getAllTrips().associate { it.id to it.title }
        suspend fun restore() = trips.restoreFromDriveAndSync(applyRemotePreferences = true)
        suspend fun sync() = trips.syncToDrive()
    }

    private fun phone(drive: FakeBackupDrive) = Phone(drive).also { phones += it }

    /** What someone gets who sets up a new phone with this folder. The folder itself isn't touched. */
    private suspend fun onANewPhone(drive: FakeBackupDrive): Map<String, String> {
        val new = phone(drive.copy().also { it.reconnect() })
        val outcome = new.restore().getOrThrow()
        assertEquals(0, outcome.unreadable)
        return new.titles().also { new.db.close() }
    }

    @After fun close() = phones.forEach { it.db.close() }

    private fun drive(id: String, title: String, at: Long) = LocalTripEntity(
        id = id, userId = "me", title = title, destinationLabel = "Work", distanceMeters = 1234.5, durationSeconds = 60,
        maxSpeedMph = 40.0, avgSpeedMph = 30.0, avgAccelerationMs2 = 0.1, maxAccelerationMs2 = 0.4,
        speedLimitViolations = 1, maxExcessSpeedMph = 2.0, speedingDurationSeconds = 3, mapStyle = "MODERN",
        lineStyle = "NEON_SOLID", lineColorKey = "AMBER", trafficSummary = "Clear",
        speedSamplesJson = encodeSpeedSamplesJson(listOf(SpeedSample(1, 31.5, 45.0, 0.2))),
        routePointsJson = encodeRoutePointsJson(listOf(RoutePointSample(30.0, -97.0, 31.5), RoutePointSample(30.1, -97.0, 32.0))),
        createdAtMs = at, updatedAtMs = at, syncedToCloud = false
    )

    /** Exactly what Kudari 1.5.0 wrote, with everything in one file. */
    private fun oldBackup(vararg ids: String, exportedAtMs: Long = 5_000) = """
        {"app":"Kudari","version":1,"exportedAtMs":$exportedAtMs,
        "preferences":{"mapStyle":"SATELLITE","lineStyle":"DOUBLE_RAIL","lineColorKey":"AMBER","lineWidthDp":7,
        "useMetricUnits":true,"defaultSpeedLimitMph":50,"vibrationAlertEnabled":false},
        "trips":[${ids.joinToString(",") { oldTrip(it) }}],
        "garage":{"cars":[{"id":"car-1","name":"My WRX","createdAtMs":5,"updatedAtMs":5,"presetKey":"","backgroundKey":"","photoFirst":false}],
        "activeCarId":"car-1","achievements":{}}}
    """.trimIndent()

    private fun oldTrip(id: String) = """
        {"id":"$id","userId":"me","title":"Old $id","destinationLabel":"Home","distanceMeters":2500.5,"durationSeconds":300,
        "maxSpeedMph":61.5,"avgSpeedMph":33.25,"avgAccelerationMs2":0.5,"maxAccelerationMs2":2.5,"speedLimitViolations":2,
        "maxExcessSpeedMph":6.5,"speedingDurationSeconds":12,"mapStyle":"MODERN","lineStyle":"SPEED_HEATMAP","lineColorKey":"AMBER",
        "trafficSummary":"Clear","speedSamples":[{"t":1,"speed":31.5,"limit":45,"accel":0.2,"latG":0,"lonG":0},
        {"t":2,"speed":32,"limit":45,"accel":0.1,"latG":0,"lonG":0,"limitKnown":false}],
        "routePoints":[{"lat":30.5,"lng":-97.5,"speed":31.5},{"lat":30.6,"lng":-97.5,"speed":32}],
        "createdAtMs":1000,"updatedAtMs":2000,"vehicleId":"car-1"}
    """.trimIndent()

    private val oldName = DriveBackupClient.BACKUP_FILE_NAME

    @Test fun aBackupFrom150ComesBackWhole() = runTest {
        val folder = FakeBackupDrive(context, linkedMapOf(oldName to oldBackup("a", "b")))
        val phone = phone(folder)
        assertEquals(RestoreOutcome(restored = 2, unreadable = 0), phone.restore().getOrThrow())

        val trip = phone.dao.getTrip("a")!!
        assertEquals("Old a", trip.title)
        assertEquals("Home", trip.destinationLabel)
        assertEquals(2500.5, trip.distanceMeters, 0.0)
        assertEquals(300L, trip.durationSeconds)
        assertEquals("SPEED_HEATMAP", trip.lineStyle)
        assertEquals("car-1", trip.vehicleId)
        assertEquals(1000L, trip.createdAtMs)
        assertEquals(2000L, trip.updatedAtMs)
        assertEquals(listOf(31.5, 32.0), parseSpeedSamplesJson(trip.speedSamplesJson).map { it.speedMph })
        assertEquals(listOf(true, false), parseSpeedSamplesJson(trip.speedSamplesJson).map { it.limitKnown })
        assertEquals(listOf(30.5, 30.6), parseRoutePointsJson(trip.routePointsJson).map { it.lat })
        assertEquals(listOf("My WRX"), phone.db.garageCarDao().getCars().map { it.name })
        val settings = phone.prefs.localDriverPreferences.value
        assertTrue(settings.useMetricUnits)
        assertEquals("SATELLITE", settings.mapStyle)
        assertEquals(50L, settings.defaultSpeedLimitMph)

        // It is now also there the new way, the old file is as it was, and both can be restored.
        assertEquals(oldBackup("a", "b"), folder.files[oldName])
        val saved = phone.dao.getAllTrips().map { it.copy(syncedToCloud = false) }
        folder.files.remove(oldName)
        val next = phone(folder.copy())
        next.restore().getOrThrow()
        assertEquals(saved, next.dao.getAllTrips().map { it.copy(syncedToCloud = false) })
        assertEquals(listOf("My WRX"), next.db.garageCarDao().getCars().map { it.name })
    }

    @Test fun onlyWhatChangedIsUploaded() = runTest {
        val folder = FakeBackupDrive(context)
        val phone = phone(folder)
        phone.dao.upsertTrip(drive("a", "A", 1))
        phone.dao.upsertTrip(drive("b", "B", 2))
        phone.sync()
        assertEquals(setOf("kudari_drive_a_1.json", "kudari_drive_b_2.json", BackupIndex.FILE_NAME), folder.files.keys)
        assertEquals(0, phone.dao.getAllTrips().count { !it.syncedToCloud })

        folder.forget()
        phone.dao.upsertTrip(drive("c", "C", 3))
        phone.sync()
        assertEquals(listOf("kudari_drive_c_3.json", BackupIndex.FILE_NAME), folder.written)
        assertEquals(listOf(BackupIndex.FILE_NAME), folder.read)
        assertEquals(emptyList<String>(), folder.trashed)

        folder.forget()
        phone.dao.renameTrip("a", "A again", 4)
        phone.dao.deleteTripById("b")
        phone.sync()
        assertEquals(listOf("kudari_drive_a_4.json", BackupIndex.FILE_NAME), folder.written)
        assertEquals(setOf("kudari_drive_a_1.json", "kudari_drive_b_2.json"), folder.trashed.toSet())
        assertEquals(mapOf("a" to "A again", "c" to "C"), onANewPhone(folder))
    }

    /** Cuts [change]'s backup off at every request, both ways, and looks at what a new phone would get. */
    private suspend fun cutOffEverywhere(
        start: suspend () -> Phone,
        change: suspend (Phone) -> Unit,
        before: Map<String, String>,
        after: Map<String, String>
    ) {
        for (arrives in listOf(false, true)) {
            var step = 1
            var sawBefore = false
            while (true) {
                val phone = start()
                change(phone)
                phone.drive.reconnect()
                phone.drive.lastOneArrives = arrives
                phone.drive.dropAt = step
                val finished = runCatching { phone.sync() }.isSuccess
                // Clearing old files comes last and may fail without failing the backup.
                val found = onANewPhone(phone.drive)
                if (finished) assertEquals(after, found) else assertTrue("Step $step left $found", found == before || found == after)
                if (found == before) sawBefore = true
                val cutOff = phone.drive.requestsReached(step)

                // And the next try finishes the job, whatever was left behind.
                phone.drive.reconnect()
                phone.sync()
                assertEquals(after, onANewPhone(phone.drive))
                assertEquals(after.size, phone.drive.files.keys.count(BackupIndex::isDriveFile))
                assertEquals(0, phone.dao.getAllTrips().count { !it.syncedToCloud })
                phone.db.close()
                if (!cutOff) break
                step++
            }
            assertTrue("Only $step steps", step > 4)
            assertTrue(sawBefore)
        }
    }

    @Test fun aBackupCutOffAnywhereLeavesAWholeOne() = runTest {
        cutOffEverywhere(
            start = {
                phone(FakeBackupDrive(context)).also {
                    it.prefs.setDriveRestored("folder")
                    it.dao.upsertTrip(drive("a", "A", 1))
                    it.dao.upsertTrip(drive("b", "B", 2))
                    it.sync()
                }
            },
            change = {
                it.dao.renameTrip("a", "A again", 4)
                it.dao.deleteTripById("b")
                it.dao.upsertTrip(drive("c", "C", 5))
                it.dao.upsertTrip(drive("d", "D", 6))
            },
            before = mapOf("a" to "A", "b" to "B"),
            after = mapOf("a" to "A again", "c" to "C", "d" to "D")
        )
    }

    @Test fun theFirstBackupAfterUpdatingFrom150CanBeCutOffAnywhere() = runTest {
        val old = oldBackup("a", "b")
        cutOffEverywhere(
            start = {
                // 1.5.0 had backed up both drives, so they count as backed up.
                phone(FakeBackupDrive(context, linkedMapOf(oldName to old))).also { phone ->
                    phone.prefs.setDriveRestored("folder")
                    TripRepository.splitSnapshotTrips(JSONObject(old)).readable.forEach { phone.dao.upsertTrip(it) }
                }
            },
            change = {
                it.dao.upsertTrip(drive("c", "C", 9_000))
                assertEquals(old, it.drive.files[oldName])
            },
            before = mapOf("a" to "Old a", "b" to "Old b"),
            after = mapOf("a" to "Old a", "b" to "Old b", "c" to "C")
        )
    }

    @Test fun aDriveDeletedAfterUpdatingDoesNotComeBackFromTheOldFile() = runTest {
        val folder = FakeBackupDrive(context, linkedMapOf(oldName to oldBackup("a", "b")))
        val phone = phone(folder)
        phone.restore().getOrThrow()
        phone.dao.deleteTripById("a")
        phone.sync()
        assertEquals(mapOf("b" to "Old b"), onANewPhone(folder))
        assertEquals(oldBackup("a", "b"), folder.files[oldName])
    }

    @Test fun drivesFromAPhoneStillOn150ComeBackToo() = runTest {
        val folder = FakeBackupDrive(context)
        val phone = phone(folder)
        phone.dao.upsertTrip(drive("a", "A", 1))
        phone.sync()
        folder.files[oldName] = oldBackup("b", exportedAtMs = System.currentTimeMillis() + 60_000)
        assertEquals(mapOf("a" to "A", "b" to "Old b"), onANewPhone(folder))
    }

    @Test fun aRestoreThatIsCutOffGoesOnFromThere() = runTest {
        val folder = FakeBackupDrive(context)
        val phone = phone(folder)
        listOf("a", "b", "c").forEachIndexed { i, id -> phone.dao.upsertTrip(drive(id, id, i + 1L)) }
        phone.sync()
        val whole = LinkedHashMap(folder.files)

        val new = phone(folder)
        folder.failOn = "kudari_drive_a_1.json"
        assertTrue(new.restore().isFailure)
        assertEquals(setOf("b", "c"), new.titles().keys)
        assertTrue(runCatching { new.sync() }.isFailure)
        assertEquals(whole, folder.files)

        folder.failOn = null
        folder.forget()
        new.sync()
        assertEquals(setOf("a", "b", "c"), new.titles().keys)
        assertEquals(listOf("kudari_drive_a_1.json"), folder.read.filter(BackupIndex::isDriveFile))
        assertEquals(whole.keys, folder.files.keys)
    }

    @Test fun aDriveThatCannotBeReadStaysInTheBackup() = runTest {
        val folder = FakeBackupDrive(context)
        val phone = phone(folder)
        phone.dao.upsertTrip(drive("a", "A", 1))
        phone.dao.upsertTrip(drive("b", "B", 2))
        phone.sync()
        val broken = "kudari_drive_a_1.json"
        folder.files[broken] = "not json"

        val new = phone(folder)
        assertEquals(RestoreOutcome(restored = 1, unreadable = 1), new.restore().getOrThrow())
        new.dao.upsertTrip(drive("c", "C", 3))
        new.sync()
        assertEquals("not json", folder.files[broken])
        assertEquals(setOf("a", "b", "c"), BackupIndex.parse(folder.files.getValue(BackupIndex.FILE_NAME)).drives.map { it.id }.toSet())
    }

    @Test fun aBackupFromANewerKudariIsLeftAlone() = runTest {
        val newer = """{"version":${BackupIndex.VERSION + 1},"drives":[]}"""
        val folder = FakeBackupDrive(context, linkedMapOf(BackupIndex.FILE_NAME to newer, "kudari_drive_x_1.json" to "{}"))
        val phone = phone(folder)
        phone.prefs.setDriveRestored("folder")
        phone.dao.upsertTrip(drive("a", "A", 1))
        assertTrue(runCatching { phone.sync() }.isFailure)
        assertTrue(phone.restore().isFailure)
        assertEquals(mapOf(BackupIndex.FILE_NAME to newer, "kudari_drive_x_1.json" to "{}"), folder.files)
        assertFalse(phone.dao.getTrip("a")!!.syncedToCloud)
    }

    @Test fun oddIdsStillMakeSafeFileNames() {
        val name = BackupIndex.fileName(TripVersion("../a'b c", 7))
        assertTrue(name, name.matches(Regex("kudari_drive_[a-f0-9-]{36}_7\\.json")))
        assertNull(BackupIndex.keptFile(JSONObject().put("id", "a")))
    }
}
