package com.kudari.app.data.garage

import org.json.JSONArray
import org.json.JSONObject

/**
 * The Garage as it is kept in the driver's Google Drive backup: the cars, which one is being
 * driven, and the driver's achievements. Levels and XP come back with the drives. Own car
 * pictures are kept next to the backup, in one file each.
 */
data class GarageBackup(
    val cars: List<GarageCarEntity>,
    val activeCarId: String?,
    /** When each achievement was earned, in ms. */
    val achievements: Map<GarageAchievement, Long>
) {
    fun toJson(): JSONObject {
        val array = JSONArray()
        for (car in cars) {
            array.put(
                JSONObject()
                    .put("id", car.id)
                    .put("name", car.name)
                    .put("createdAtMs", car.createdAtMs)
                    .put("updatedAtMs", car.updatedAtMs)
                    .put("presetKey", car.presetKey)
                    .put("backgroundKey", car.backgroundKey)
                    .put("photoFirst", car.photoFirst)
            )
        }
        return JSONObject()
            .put("cars", array)
            .put("activeCarId", activeCarId.orEmpty())
            .put("achievements", JSONObject(achievements.mapKeys { it.key.key }))
    }

    companion object {
        /** Car ids name folders on the phone, so nothing else is let through. */
        fun isCarId(id: String): Boolean = id.matches(Regex("[A-Za-z0-9-]{1,64}"))

        fun pictureFileName(carId: String): String = "kudari_car_$carId.json"

        fun fromJson(json: JSONObject): GarageBackup {
            val array = json.optJSONArray("cars") ?: JSONArray()
            val cars = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                .filter { isCarId(it.optString("id")) }
                .map {
                    val created = it.optLong("createdAtMs")
                    GarageCarEntity(
                        id = it.getString("id"),
                        name = GarageRepository.cleanName(it.optString("name")),
                        createdAtMs = created,
                        updatedAtMs = it.optLong("updatedAtMs", created),
                        presetKey = GaragePreset.fromKey(it.optString("presetKey"))?.key.orEmpty(),
                        backgroundKey = GarageBackground.fromKey(it.optString("backgroundKey")).key,
                        photoFirst = it.optBoolean("photoFirst")
                    )
                }
            val earned = json.optJSONObject("achievements") ?: JSONObject()
            return GarageBackup(
                cars = cars,
                activeCarId = json.optString("activeCarId").takeIf(::isCarId),
                achievements = GarageAchievement.entries.filter { earned.has(it.key) }
                    .associateWith { earned.optLong(it.key) }
            )
        }
    }
}
