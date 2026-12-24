package com.kudari.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * An update never loses drives. Each older database is built from its committed schema with a drive
 * in it, then opened by the current app, where Room checks every table against the newest schema.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseUpgradeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun drivesSurviveTheUpgradeFromTheReleasedVersion() = upgradeFrom(1)

    @Test fun drivesSurviveTheUpgradeFromTheFirstGarageTestBuild() = upgradeFrom(2)

    @Test fun drivesSurviveTheUpgradeFromTheEarlierTestBuilds() = upgradeFrom(3)

    @Test fun theNewestSchemaIsTheOneCommitted() = upgradeFrom(4)

    private fun upgradeFrom(version: Int) = runTest {
        val name = "upgrade_$version.db"
        create(name, version)
        val db = Room.databaseBuilder(context, KudariDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val trip = db.localTripDao().getAllTrips().single()
            assertEquals("Old drive", trip.title)
            assertEquals(1609.344, trip.distanceMeters, 0.0)
            assertEquals("", trip.vehicleId)
            assertEquals("old", db.garageCarDao().observeDrives().first().single().id)
            assertEquals(if (version == 1) 0 else 1, db.garageCarDao().getCars().size)
            assertTrue("old cars keep their chibi picture", db.garageCarDao().getCars().none { it.photoFirst })
        } finally {
            db.close()
        }
    }

    private fun create(name: String, version: Int) {
        val schema = JSONObject(File("schemas/com.kudari.app.data.KudariDatabase/$version.json").readText())
            .getJSONObject("database")
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                insertSample(db, table, entity)
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version
        }
    }

    /** One row, with a plain value in every column that has no default. */
    private fun insertSample(db: SQLiteDatabase, table: String, entity: JSONObject) {
        val known = mapOf("id" to "old", "title" to "Old drive", "distanceMeters" to 1609.344)
        val fields = entity.getJSONArray("fields")
        val columns = (0 until fields.length()).map { fields.getJSONObject(it) }.filter { !it.has("defaultValue") }
        val names = columns.joinToString { "`${it.getString("columnName")}`" }
        val values = columns.map {
            known[it.getString("columnName")] ?: if (it.getString("affinity") == "TEXT") "" else 0
        }
        db.execSQL("INSERT INTO `$table` ($names) VALUES (${values.joinToString { "?" }})", values.toTypedArray<Any>())
    }
}
