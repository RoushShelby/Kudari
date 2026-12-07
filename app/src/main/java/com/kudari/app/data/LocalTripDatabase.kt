package com.kudari.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.Timestamp
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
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
    val syncedToCloud: Boolean
)

@Dao
interface LocalTripDao {
    @Query("SELECT * FROM local_trips ORDER BY createdAtMs DESC")
    fun observeAllTrips(): Flow<List<LocalTripEntity>>

    @Query("SELECT COUNT(*) FROM local_trips WHERE syncedToCloud = 0")
    fun observeUnsyncedCount(): Flow<Int>

    @Query("SELECT * FROM local_trips WHERE syncedToCloud = 0 ORDER BY createdAtMs DESC")
    suspend fun getUnsyncedTrips(): List<LocalTripEntity>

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
}

@Database(entities = [LocalTripEntity::class], version = 1, exportSchema = true)
abstract class KudariDatabase : RoomDatabase() {
    abstract fun localTripDao(): LocalTripDao

    companion object {
        @Volatile
        private var instance: KudariDatabase? = null

        fun getInstance(context: Context): KudariDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KudariDatabase::class.java,
                    // Old file name kept on purpose: renaming it would orphan every saved trip.
                    "drivepulse_local_trips.db"
                ).build().also { instance = it }
            }
        }
    }
}

fun LocalTripEntity.toDriveTrip(): DriveTrip {
    val speedMaps = parseSpeedSamplesJson(speedSamplesJson).map { it.toFirestoreMap() }
    val routeMaps = parseRoutePointsJson(routePointsJson).map { it.toFirestoreMap() }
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
        speedSamples = speedMaps,
        routePoints = routeMaps,
        createdAt = Timestamp(Date(createdAtMs)),
        updatedAt = Timestamp(Date(updatedAtMs))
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
        syncedToCloud = syncedToCloud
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
                longitudinalG = obj.optDouble("lonG", 0.0)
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
