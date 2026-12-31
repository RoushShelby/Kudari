package com.kudari.app.data.garage

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A car in the driver's Garage. Its pictures live in the app's private files, under
 * `garage/<id>/`: `art.png` is the cut-out car shown on its card and `marker.png` is the
 * small square version drawn on the map. A photo of the real car is kept beside them. Drives point at a car through `local_trips.vehicleId`.
 */
@Entity(tableName = "garage_cars")
data class GarageCarEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    /** The preset it was made from, such as `hatch-red`, or empty for the driver's own image. */
    @ColumnInfo(defaultValue = "") val presetKey: String = "",
    /** The scene its card shows: a [GarageBackground] key. */
    @ColumnInfo(defaultValue = "garage") val backgroundKey: String = GarageBackground.DEFAULT.key,
    /** Whether its card shows the photo of the real car, in place of the chibi car in its scene. */
    @ColumnInfo(defaultValue = "0") val photoFirst: Boolean = false
)

/** What the Garage needs from a saved drive, without its route. */
data class GarageDriveRow(
    val id: String,
    val vehicleId: String,
    val createdAtMs: Long,
    val distanceMeters: Double,
    val durationSeconds: Long = 0
)

@Dao
interface GarageCarDao {
    @Query("SELECT * FROM garage_cars ORDER BY createdAtMs ASC")
    fun observeCars(): Flow<List<GarageCarEntity>>

    @Query("SELECT * FROM garage_cars ORDER BY createdAtMs ASC")
    suspend fun getCars(): List<GarageCarEntity>

    @Query("SELECT * FROM garage_cars WHERE id = :id")
    suspend fun getCar(id: String): GarageCarEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCar(car: GarageCarEntity)

    @Query("UPDATE garage_cars SET name = :name, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun renameCar(id: String, name: String, updatedAtMs: Long)

    @Query("UPDATE garage_cars SET backgroundKey = :backgroundKey, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun setBackground(id: String, backgroundKey: String, updatedAtMs: Long)

    @Query("UPDATE garage_cars SET photoFirst = :photoFirst, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun setPhotoFirst(id: String, photoFirst: Boolean, updatedAtMs: Long)

    @Query("UPDATE garage_cars SET presetKey = :presetKey, photoFirst = 0, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun setChibi(id: String, presetKey: String, updatedAtMs: Long)

    @Query("DELETE FROM garage_cars WHERE id = :id")
    suspend fun deleteCar(id: String)

    /** Drives stay when their car is removed; they just stop belonging to it. */
    @Query("UPDATE local_trips SET vehicleId = '', updatedAtMs = :nowMs, syncedToCloud = 0 WHERE vehicleId = :id")
    suspend fun unlinkDrives(id: String, nowMs: Long)

    /** Gives a car the drives saved before [beforeMs] that belong to no car. */
    @Query(
        "UPDATE local_trips SET vehicleId = :id, updatedAtMs = :nowMs, syncedToCloud = 0 " +
            "WHERE vehicleId = '' AND createdAtMs < :beforeMs"
    )
    suspend fun adoptDrives(id: String, beforeMs: Long, nowMs: Long)

    /** Moves one drive to another car. */
    @Query("UPDATE local_trips SET vehicleId = :id, updatedAtMs = :nowMs, syncedToCloud = 0 WHERE id = :tripId")
    suspend fun setDriveCar(tripId: String, id: String, nowMs: Long)

    @Query("SELECT id, vehicleId, createdAtMs, distanceMeters, durationSeconds FROM local_trips")
    fun observeDrives(): Flow<List<GarageDriveRow>>

    @Query("SELECT routePointsJson FROM local_trips WHERE id = :tripId")
    suspend fun getRouteJson(tripId: String): String?
}
