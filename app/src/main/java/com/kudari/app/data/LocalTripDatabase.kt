package com.kudari.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.kudari.app.data.garage.GarageCarDao
import com.kudari.app.data.garage.GarageCarEntity
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.Timestamp
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.SoftReference
import java.util.Date

@Entity(tableName = "local_trips")
data class LocalTripEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val destinationLabel: String,
    val distanceMeters: Double,
    val durationSeconds: Long,
    val maxSpeedMph: Double,
    val avgSpeedMph: Double,
    val avgAccelerationMs2: Double,
    val maxAccelerationMs2: Double,
    val speedLimitViolations: Long,
    val maxExcessSpeedMph: Double,
    val speedingDurationSeconds: Long,
    val mapStyle: String,
    val lineStyle: String,
    val lineColorKey: String,
    val trafficSummary: String,
    val speedSamplesJson: String,
    val routePointsJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val syncedToCloud: Boolean,
    /** The Garage car this drive was driven in, or empty when none was picked. */
    @ColumnInfo(defaultValue = "")
    val vehicleId: String = ""
)

/** Enough of a saved drive to tell whether it changed. Every change to a drive sets a new updatedAtMs. */
data class LocalTripRow(
    val id: String,
    val title: String,
    val vehicleId: String,
    val distanceMeters: Double,
    val updatedAtMs: Long
)

@Dao
interface LocalTripDao {
    /** Every drive, newest first, without its samples and route. */
    @Query("SELECT id, title, vehicleId, distanceMeters, updatedAtMs FROM local_trips ORDER BY createdAtMs DESC")
    fun observeTripRows(): Flow<List<LocalTripRow>>

    @Query("SELECT * FROM local_trips WHERE id IN (:tripIds)")
    suspend fun getTrips(tripIds: List<String>): List<LocalTripEntity>

    @Query("SELECT COUNT(*) FROM local_trips WHERE syncedToCloud = 0")
    fun observeUnsyncedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrip(trip: LocalTripEntity)

    @Query("SELECT * FROM local_trips ORDER BY createdAtMs DESC")
    suspend fun getAllTrips(): List<LocalTripEntity>

    @Query("SELECT id FROM local_trips")
    suspend fun getAllTripIds(): List<String>

    @Query("SELECT syncedToCloud FROM local_trips WHERE id = :tripId")
    suspend fun isTripSynced(tripId: String): Boolean?

    @Query("UPDATE local_trips SET syncedToCloud = 1 WHERE id IN (:tripIds) AND updatedAtMs <= :snapshotAtMs")
    suspend fun markTripsSynced(tripIds: List<String>, snapshotAtMs: Long)

    @Query("UPDATE local_trips SET syncedToCloud = 0")
    suspend fun markAllTripsUnsynced()

    @Query("UPDATE local_trips SET title = :newTitle, updatedAtMs = :updatedAtMs, syncedToCloud = 0 WHERE id = :tripId")
    suspend fun renameTrip(tripId: String, newTitle: String, updatedAtMs: Long)

    @Query("DELETE FROM local_trips WHERE id = :tripId")
    suspend fun deleteTripById(tripId: String)

    @Query("SELECT id, updatedAtMs FROM local_trips ORDER BY createdAtMs DESC")
    suspend fun getTripVersions(): List<TripVersion>

    @Query("SELECT * FROM local_trips WHERE id = :tripId")
    suspend fun getTrip(tripId: String): LocalTripEntity?
}

@Database(
    entities = [LocalTripEntity::class, GarageCarEntity::class],
    version = 4,
    exportSchema = true,
    // 1 -> 2: the Garage (garage_cars table) and local_trips.vehicleId. Existing drives keep an empty vehicleId.
    // 2 -> 3: garage_cars.presetKey and backgroundKey (version 2 only ever shipped in a PR test build).
    // 3 -> 4: garage_cars.photoFirst (version 3 only ever shipped in PR test builds).
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4)
    ]
)
abstract class KudariDatabase : RoomDatabase() {
    abstract fun localTripDao(): LocalTripDao
    abstract fun garageCarDao(): GarageCarDao

    companion object {
        @Volatile
        private var instance: KudariDatabase? = null

        const val DATABASE_NAME = "kudari_local_trips.db"

        // The file name the app used while it was called DrivePulse. Moved once on first open.
        const val LEGACY_DATABASE_NAME = "drivepulse_local_trips.db"

        fun getInstance(context: Context): KudariDatabase {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val app = context.applicationContext
                    moveLegacyDatabaseFiles(app.getDatabasePath(DATABASE_NAME).parentFile)
                    Room.databaseBuilder(app, KudariDatabase::class.java, DATABASE_NAME)
                        .build()
                        .also { instance = it }
                }
            }
        }

        /**
         * Renames the pre-rename DrivePulse database (and its WAL, shared-memory and journal
         * files) to the Kudari name so existing trips carry over. Runs before Room opens the
         * database. The side files move first and the main file last; if any rename fails, the
         * moved files go back so the old database stays whole and the move is retried next launch.
         */
        internal fun moveLegacyDatabaseFiles(databaseDir: File?) {
            if (databaseDir == null) return
            val legacy = File(databaseDir, LEGACY_DATABASE_NAME)
            val current = File(databaseDir, DATABASE_NAME)
            if (!legacy.exists() || current.exists()) return
            val moved = mutableListOf<Pair<File, File>>()
            for (suffix in listOf("-wal", "-shm", "-journal", "")) {
                val from = File(databaseDir, LEGACY_DATABASE_NAME + suffix)
                if (!from.exists()) continue
                val to = File(databaseDir, DATABASE_NAME + suffix)
                if (to.exists() || !from.renameTo(to)) {
                    moved.asReversed().forEach { (src, dst) -> dst.renameTo(src) }
                    return
                }
                moved += from to to
            }
        }
    }
}

/**
 * The samples or route of a saved drive, read from their saved text only when something shows them.
 * The list of drives holds every drive there is, and an hour of samples takes megabytes once read.
 */
private class SavedList<T : Any>(private val json: String, private val parse: (String) -> List<T>) : AbstractList<T>() {
    // Given back when memory runs low, and then read again.
    @Volatile private var read = SoftReference<List<T>>(null)

    private fun items(): List<T> = read.get() ?: parse(json).also { read = SoftReference(it) }

    override val size: Int get() = items().size
    override fun get(index: Int): T = items()[index]
    override fun iterator(): Iterator<T> = items().iterator()

    /** Comparing two lists of drives must not read them all. */
    override fun equals(other: Any?): Boolean = if (other is SavedList<*>) json == other.json else super.equals(other)
    override fun hashCode(): Int = super.hashCode()
}

fun LocalTripEntity.toDriveTrip(): DriveTrip {
    return DriveTrip(
        id = id,
        userId = userId,
        title = title,
        destinationLabel = destinationLabel,
        distanceMeters = distanceMeters,
        durationSeconds = durationSeconds,
        maxSpeedMph = maxSpeedMph,
        avgSpeedMph = avgSpeedMph,
        avgAccelerationMs2 = avgAccelerationMs2,
        maxAccelerationMs2 = maxAccelerationMs2,
        speedLimitViolations = speedLimitViolations,
        maxExcessSpeedMph = maxExcessSpeedMph,
        speedingDurationSeconds = speedingDurationSeconds,
        mapStyle = mapStyle,
        lineStyle = lineStyle,
        lineColorKey = lineColorKey,
        trafficSummary = trafficSummary,
        speedSamples = SavedList(speedSamplesJson) { json -> parseSpeedSamplesJson(json).map { it.toFirestoreMap() } },
        routePoints = SavedList(routePointsJson) { json -> parseRoutePointsJson(json).map { it.toFirestoreMap() } },
        createdAt = Timestamp(Date(createdAtMs)),
        updatedAt = Timestamp(Date(updatedAtMs)),
        vehicleId = vehicleId
    )
}

fun DriveTrip.toLocalEntity(
    syncedToCloud: Boolean,
    nowMs: Long = System.currentTimeMillis()
): LocalTripEntity {
    val createdMs = createdAt?.toDate()?.time ?: nowMs
    val updatedMs = updatedAt?.toDate()?.time ?: nowMs
    return LocalTripEntity(
        id = id,
        userId = userId,
        title = title,
        destinationLabel = destinationLabel,
        distanceMeters = distanceMeters,
        durationSeconds = durationSeconds,
        maxSpeedMph = maxSpeedMph,
        avgSpeedMph = avgSpeedMph,
        avgAccelerationMs2 = avgAccelerationMs2,
        maxAccelerationMs2 = maxAccelerationMs2,
        speedLimitViolations = speedLimitViolations,
        maxExcessSpeedMph = maxExcessSpeedMph,
        speedingDurationSeconds = speedingDurationSeconds,
        mapStyle = mapStyle,
        lineStyle = lineStyle,
        lineColorKey = lineColorKey,
        trafficSummary = trafficSummary,
        speedSamplesJson = encodeSpeedSamplesJson(parsedSpeedSamples()),
        routePointsJson = encodeRoutePointsJson(parsedRoutePoints()),
        createdAtMs = createdMs,
        updatedAtMs = updatedMs,
        syncedToCloud = syncedToCloud,
        vehicleId = vehicleId
    )
}

fun encodeSpeedSamplesJson(samples: List<SpeedSample>): String {
    val arr = JSONArray()
    samples.forEach { s ->
        arr.put(
            JSONObject().apply {
                put("t", s.elapsedSeconds)
                put("speed", s.speedMph)
                put("limit", s.speedLimitMph)
                put("accel", s.accelerationMs2)
                put("latG", s.lateralG)
                put("lonG", s.longitudinalG)
                if (!s.limitKnown) put("limitKnown", false)
            }
        )
    }
    return arr.toString()
}

fun parseSpeedSamplesJson(raw: String): List<SpeedSample> {
    if (raw.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        List(arr.length()) { idx ->
            val obj = arr.getJSONObject(idx)
            SpeedSample(
                elapsedSeconds = obj.optLong("t", 0L),
                speedMph = obj.optDouble("speed", 0.0),
                speedLimitMph = obj.optDouble("limit", 45.0),
                accelerationMs2 = obj.optDouble("accel", 0.0),
                lateralG = obj.optDouble("latG", 0.0),
                longitudinalG = obj.optDouble("lonG", 0.0),
                limitKnown = obj.optBoolean("limitKnown", true)
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

fun encodeRoutePointsJson(points: List<RoutePointSample>): String {
    val arr = JSONArray()
    points.forEach { p ->
        arr.put(
            JSONObject().apply {
                put("lat", p.lat)
                put("lng", p.lng)
                put("speed", p.speedMph)
            }
        )
    }
    return arr.toString()
}

fun parseRoutePointsJson(raw: String): List<RoutePointSample> {
    if (raw.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        List(arr.length()) { idx ->
            val obj = arr.getJSONObject(idx)
            RoutePointSample(
                lat = obj.optDouble("lat", 0.0),
                lng = obj.optDouble("lng", 0.0),
                speedMph = obj.optDouble("speed", 0.0)
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}
