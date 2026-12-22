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
 * small square version drawn on the map. Drives point at a car through `local_trips.vehicleId`.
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
    @ColumnInfo(defaultValue = "garage") val backgroundKey: String = GarageBackground.DEFAULT.key
)

/** Distance and drive count for one car, from the drives linked to it. */
data class GarageCarTotals(
    val vehicleId: String,
    val drives: Int,
    val distanceMeters: Double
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

    @Query("DELETE FROM garage_cars WHERE id = :id")
    suspend fun deleteCar(id: String)

    /** Drives stay when their car is removed; they just stop belonging to it. */
    @Query("UPDATE local_trips SET vehicleId = '' WHERE vehicleId = :id")
    suspend fun unlinkDrives(id: String)

    @Query(
        "SELECT vehicleId, COUNT(*) AS drives, COALESCE(SUM(distanceMeters), 0) AS distanceMeters " +
            "FROM local_trips WHERE vehicleId != '' GROUP BY vehicleId"
    )
    fun observeTotals(): Flow<List<GarageCarTotals>>
}
