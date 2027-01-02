package com.kudari.app.data.garage

import org.json.JSONObject

/** The bodies of the toy cars. [key] is how their pictures are named in `assets/garage/toy`. */
enum class ToyShape(val key: String, val label: String) {
    COUPE("coupe", "Coupe"),
    HATCH("hatch", "Hatchback"),
    SEDAN("sedan", "Sedan"),
    SPORT("sport", "Sport sedan"),
    SUV("suv", "SUV")
}

enum class ToyPaint(val label: String, val argb: Int) {
    BLACK("Black", 0xFF1C1C1F.toInt()),
    GRAY("Gray", 0xFF62666C.toInt()),
    SILVER("Silver", 0xFFA4A8AE.toInt()),
    WHITE("White", 0xFFF0F0EC.toInt()),
    RED("Red", 0xFFD32F2F.toInt()),
    ORANGE("Orange", 0xFFE8681C.toInt()),
    YELLOW("Yellow", 0xFFF2C21B.toInt()),
    GREEN("Green", 0xFF2E7D3A.toInt()),
    BLUE("Blue", 0xFF1E4FC2.toInt()),
    PURPLE("Purple", 0xFF6A3FB0.toInt())
}

enum class ToyWheels(val label: String, val argb: Int) {
    BRONZE("Bronze", 0xFFC49A62.toInt()),
    SILVER("Silver", 0xFFC4C7CC.toInt()),
    WHITE("White", 0xFFFFFFFF.toInt()),
    BLACK("Black", 0xFF38383C.toInt())
}

/** How one Garage car looks as a toy car on the map. */
data class ToyLook(
    val shape: ToyShape,
    /** Null for the color of the Garage car itself. */
    val paint: ToyPaint? = null,
    val wheels: ToyWheels = ToyWheels.BRONZE,
    val scoop: Boolean = false,
    val wing: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("shape", shape.name)
        .put("paint", paint?.name.orEmpty())
        .put("wheels", wheels.name)
        .put("scoop", scoop)
        .put("wing", wing)

    companion object {
        /** The look of a car the driver hasn't changed. A car of their own can have any shape, so it gets a sport sedan. */
        fun of(preset: GaragePreset?): ToyLook = when (preset?.body) {
            GaragePreset.Body.COUPE -> ToyLook(ToyShape.COUPE, wing = true)
            GaragePreset.Body.HATCH -> ToyLook(ToyShape.HATCH, scoop = true, wing = true)
            GaragePreset.Body.SEDAN -> ToyLook(ToyShape.SEDAN)
            null -> ToyLook(ToyShape.SPORT)
        }

        /** Anything this version of Kudari doesn't know stays as in [base]. */
        fun fromJson(json: JSONObject, base: ToyLook): ToyLook = ToyLook(
            shape = ToyShape.entries.firstOrNull { it.name == json.optString("shape") } ?: base.shape,
            paint = ToyPaint.entries.firstOrNull { it.name == json.optString("paint") },
            wheels = ToyWheels.entries.firstOrNull { it.name == json.optString("wheels") } ?: base.wheels,
            scoop = json.optBoolean("scoop", base.scoop),
            wing = json.optBoolean("wing", base.wing)
        )
    }
}
