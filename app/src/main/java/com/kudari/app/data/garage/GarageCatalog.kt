package com.kudari.app.data.garage

/**
 * The scenes a Garage car can stand in: 16:9 pictures in `assets/garage/backgrounds/`, and [OWN],
 * a picture the driver picked from their phone.
 * Every car stands the same way in all of them: [CAR_WIDTH] of the scene's width, centred on
 * [CAR_CENTER_X] so the gaps left and right match, with its wheels at [WHEEL_LINE] of the height.
 */
enum class GarageBackground(val key: String, val label: String) {
    RALLY("rally", "Rally start"),
    GARAGE("garage", "Garage"),
    MINIMAL("minimal", "Minimal"),
    OWN("own", "Your own");

    /** Null for the driver's own picture, which is in the app's files. */
    val assetPath: String? get() = if (this == OWN) null else "garage/backgrounds/$key.webp"

    companion object {
        val DEFAULT = GARAGE
        fun fromKey(key: String?): GarageBackground = entries.firstOrNull { it.key == key } ?: DEFAULT

        /** The scenes every Kudari has. */
        val builtIn: List<GarageBackground> = entries - OWN

        /** The built-in scene for a shared card, which stands in for an own background that isn't there. */
        fun shared(key: String?): GarageBackground = fromKey(key).takeIf { it != OWN } ?: DEFAULT

        /** Car width as a share of the scene's width. */
        const val CAR_WIDTH = 0.48f

        /** Where the middle of the car sits, as a share of the scene's width. */
        const val CAR_CENTER_X = 0.5f

        /** Where the bottom of the tires sits, as a share of the scene's height. */
        const val WHEEL_LINE = 0.96f
    }
}

/** A ready-made Garage car: one body style in one paint color. */
data class GaragePreset(val body: Body, val paint: Paint) {
    enum class Body(val key: String, val label: String) {
        COUPE("coupe", "Coupe"),
        SEDAN("sedan", "Sedan"),
        HATCH("hatch", "Rally hatch")
    }

    enum class Paint(val key: String, val label: String, val swatch: Long) {
        RED("red", "Red", 0xFFD32F2F),
        BLUE("blue", "Blue", 0xFF1E4FC2),
        YELLOW("yellow", "Yellow", 0xFFF2C21B)
    }

    val key: String get() = "${body.key}-${paint.key}"
    val assetPath: String get() = "garage/presets/$key.webp"
    val defaultName: String get() = "${paint.label} ${body.label.lowercase()}"

    companion object {
        val ALL: List<GaragePreset> = Body.entries.flatMap { b -> Paint.entries.map { GaragePreset(b, it) } }

        /** What friends see for a car that only has a real photo, while the photo isn't shared. */
        val STAND_IN = GaragePreset(Body.SEDAN, Paint.BLUE)

        fun fromKey(key: String?): GaragePreset? = ALL.firstOrNull { it.key == key }
    }
}

/**
 * Where the car itself is inside its picture, ignoring see-through shadow (alpha below 250).
 * [left]..[right] is its full width, [lowCenterX] the middle of its lower half (so a tall rear
 * wing or the mirrors don't pull it sideways), and [frontWheelY] the bottom of the front tire,
 * which stands on the scene's floor line. All in picture pixels.
 */
data class GarageCarMetrics(
    val left: Int,
    val right: Int,
    val lowCenterX: Float,
    val frontWheelY: Int
) {
    companion object {
        /** Reads the car's edges from ARGB pixels, or null when the picture is empty. */
        fun of(pixels: IntArray, width: Int, height: Int): GarageCarMetrics? {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return null
            val bottom = IntArray(width) { -1 }
            var top = height
            var maxY = -1
            var left = width
            var right = -1
            for (y in 0 until height) {
                val row = y * width
                for (x in 0 until width) {
                    if ((pixels[row + x] ushr 24) >= SOLID_ALPHA) {
                        bottom[x] = y
                        if (y < top) top = y
                        if (y > maxY) maxY = y
                        if (x < left) left = x
                        if (x > right) right = x
                    }
                }
            }
            if (right < left) return null
            // The lower half of the car, for its horizontal middle.
            val half = (top + maxY) / 2
            var lowLeft = width
            var lowRight = -1
            for (y in half..maxY) {
                val row = y * width
                for (x in left..right) {
                    if ((pixels[row + x] ushr 24) >= SOLID_ALPHA) {
                        if (x < lowLeft) lowLeft = x
                        if (x > lowRight) lowRight = x
                    }
                }
            }
            // Front tire: the lowest point in the front (left) 60% of the car, which faces front-left.
            val frontEnd = left + ((right - left) * 0.6f).toInt()
            var frontY = -1
            for (x in left..frontEnd) if (bottom[x] > frontY) frontY = bottom[x]
            return GarageCarMetrics(
                left = left,
                right = right,
                lowCenterX = if (lowRight >= lowLeft) (lowLeft + lowRight) / 2f else (left + right) / 2f,
                frontWheelY = if (frontY >= 0) frontY else maxY
            )
        }

        private const val SOLID_ALPHA = 250
    }
}

/**
 * Where a car picture goes in a scene, in scene pixels: [carLeft]/[carTop] is the picture's
 * top-left corner and [carWidth]/[carHeight] its drawn size.
 */
data class GarageCarPlacement(val carLeft: Float, val carTop: Float, val carWidth: Float, val carHeight: Float)

/**
 * Places a car picture in a scene: [GarageBackground.CAR_WIDTH] of the scene wide, front tire on
 * the [GarageBackground.WHEEL_LINE], and the lower body centred on [GarageBackground.CAR_CENTER_X].
 */
fun placeGarageCar(
    sceneWidth: Float,
    sceneHeight: Float,
    pictureWidth: Int,
    pictureHeight: Int,
    metrics: GarageCarMetrics
): GarageCarPlacement {
    val visibleW = (metrics.right - metrics.left + 1).coerceAtLeast(1)
    val scale = sceneWidth * GarageBackground.CAR_WIDTH / visibleW
    val top = sceneHeight * GarageBackground.WHEEL_LINE - (metrics.frontWheelY + 1) * scale
    val left = sceneWidth * GarageBackground.CAR_CENTER_X - metrics.lowCenterX * scale
    return GarageCarPlacement(left, top, pictureWidth * scale, pictureHeight * scale)
}
