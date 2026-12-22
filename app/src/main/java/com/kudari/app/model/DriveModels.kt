package com.kudari.app.model

import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.kudari.app.ui.theme.CloudWhite
import com.kudari.app.ui.theme.HyperMint
import com.kudari.app.ui.theme.SignalCrimson
import com.kudari.app.ui.theme.SignalMagenta
import com.kudari.app.ui.theme.SolarAmber
import com.kudari.app.ui.theme.TrailCyan
import java.util.Locale

private val DarkTarmacOsmColorFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.528f, -1.316f, -0.132f, 0f, 238f,
            -0.392f, -0.396f, -0.132f, 0f, 236f,
            -0.392f, -1.316f, 0.788f, 0f, 232f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private val RallyMonoOsmColorFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToSaturation(0.18f) }
)

data class VectorMapTheme(
    val ground: Color,
    val grid: Color,
    val water: Color,
    val waterRim: Color,
    val park: Color,
    val parkRim: Color,
    val buildingFill: Color,
    val buildingRim: Color,
    val roadCasing: Color,
    val roadMinor: Color,
    val roadSecondary: Color,
    val roadPrimary: Color,
    val roadPrimaryCasing: Color,
    val motorwayFill: Color,
    val motorwayCasing: Color,
    val railColor: Color,
    val labelText: Color,
    val labelHalo: Color,
    val shieldBg: Color,
    val shieldBorder: Color,
    val shieldText: Color
)

private val DayVectorTheme = VectorMapTheme(
    ground = Color(0xFFF1F3F4),
    grid = Color(0xFFE5E8EC),
    water = Color(0xFFAADAFF),
    waterRim = Color(0xFF82C8FA),
    park = Color(0xFFCDEAC0),
    parkRim = Color(0xFFB3DBA3),
    buildingFill = Color(0xFFE3E6EB),
    buildingRim = Color(0xFFD2D7DF),
    roadCasing = Color(0xFF7C8696),
    roadMinor = Color(0xFFFFFFFF),
    roadSecondary = Color(0xFFFFFBEB),
    roadPrimary = Color(0xFFFEF08A),
    roadPrimaryCasing = Color(0xFFCA8A04),
    motorwayFill = Color(0xFFFDBA74),
    motorwayCasing = Color(0xFFEA580C),
    railColor = Color(0xFF9AA2AF),
    labelText = Color(0xFF18181B),
    labelHalo = Color(0xFFFFFFFF),
    shieldBg = Color(0xFFFFFFFF),
    shieldBorder = Color(0xFF52525B),
    shieldText = Color(0xFF18181B)
)


private val LightVectorTheme = VectorMapTheme(
    ground = Color(0xFFFAFAFA),
    grid = Color(0xFFECECEE),
    water = Color(0xFFDCEAFB),
    waterRim = Color(0xFFC2DDF7),
    park = Color(0xFFECEFF1),
    parkRim = Color(0xFFDFE3E8),
    buildingFill = Color(0xFFF0F0F2),
    buildingRim = Color(0xFFE4E4E7),
    roadCasing = Color(0xFF8E8E98),
    roadMinor = Color(0xFFFFFFFF),
    roadSecondary = Color(0xFFFFFFFF),
    roadPrimary = Color(0xFFFFFFFF),
    roadPrimaryCasing = Color(0xFF52525B),
    motorwayFill = Color(0xFF52525B),
    motorwayCasing = Color(0xFF27272A),
    railColor = Color(0xFFB4B4BC),
    labelText = Color(0xFF27272A),
    labelHalo = Color(0xFFFFFFFF),
    shieldBg = Color(0xFFFFFFFF),
    shieldBorder = Color(0xFF71717A),
    shieldText = Color(0xFF18181B)
)



private val MinimalDarkVectorTheme = VectorMapTheme(
    ground = Color(0xFF0E0E11),
    grid = Color(0xFF18181D),
    water = Color(0xFF162130),
    waterRim = Color(0xFF223147),
    park = Color(0xFF171F1B),
    parkRim = Color(0xFF222E28),
    buildingFill = Color(0xFF17171C),
    buildingRim = Color(0xFF24242C),
    roadCasing = Color(0xFF26262E),
    roadMinor = Color(0xFF4A4A56),
    roadSecondary = Color(0xFF5A5A68),
    roadPrimary = Color(0xFF6C6C7C),
    roadPrimaryCasing = Color(0xFF8A8A9C),
    motorwayFill = Color(0xFF7A7A8C),
    motorwayCasing = Color(0xFFA1A1B4),
    railColor = Color(0xFF32323D),
    labelText = Color(0xFFF4F4F5),
    labelHalo = Color(0xFF09090B),
    shieldBg = Color(0xFF18181B),
    shieldBorder = Color(0xFF52525B),
    shieldText = Color(0xFFFAFAFA)
)

/** Rally map, day: grass ground, packed-dirt roads with a darker verge, deep green woods. */
private val RallyDirtVectorTheme = VectorMapTheme(
    ground = Color(0xFF6E8C45),
    grid = Color(0xFF62803C),
    water = Color(0xFF4F8DA6),
    waterRim = Color(0xFF3E7891),
    park = Color(0xFF3F6A2C),
    parkRim = Color(0xFF355C25),
    buildingFill = Color(0xFFB9A684),
    buildingRim = Color(0xFF8E7B5B),
    roadCasing = Color(0xFF6B5A3C),
    roadMinor = Color(0xFFB0916A),
    roadSecondary = Color(0xFFB0916A),
    roadPrimary = Color(0xFFA88A62),
    roadPrimaryCasing = Color(0xFF6B5A3C),
    motorwayFill = Color(0xFFA0825A),
    motorwayCasing = Color(0xFF5E4E33),
    railColor = Color(0xFF5B5446),
    labelText = Color(0xFFFFF8EC),
    labelHalo = Color(0xFF2A2116),
    shieldBg = Color(0xFF2A2116),
    shieldBorder = Color(0xFFD07A35),
    shieldText = Color(0xFFFFF3E0)
)

/** Rally map, night: dark grass, dusty dirt roads under headlights. */
private val RallyDirtDarkVectorTheme = VectorMapTheme(
    ground = Color(0xFF26361C),
    grid = Color(0xFF2E4022),
    water = Color(0xFF17323F),
    waterRim = Color(0xFF1F4252),
    park = Color(0xFF1A2C14),
    parkRim = Color(0xFF162511),
    buildingFill = Color(0xFF4A4030),
    buildingRim = Color(0xFF5E523D),
    roadCasing = Color(0xFF2C2418),
    roadMinor = Color(0xFF6E5A40),
    roadSecondary = Color(0xFF6E5A40),
    roadPrimary = Color(0xFF6A563C),
    roadPrimaryCasing = Color(0xFF2C2418),
    motorwayFill = Color(0xFF64513A),
    motorwayCasing = Color(0xFFB0602A),
    railColor = Color(0xFF3D3A30),
    labelText = Color(0xFFF2E8D6),
    labelHalo = Color(0xFF120E0A),
    shieldBg = Color(0xFF2A2219),
    shieldBorder = Color(0xFFD07A35),
    shieldText = Color(0xFFF5E6CF)
)

/**
 * Kudari's signature map look: near-black navy ground, muted slate streets, outlined building
 * footprints and quiet gray uppercase street names, so the orange route and position dot pop.
 */
private val NavyVectorTheme = VectorMapTheme(
    ground = Color(0xFF0B0E14),
    grid = Color(0xFF141A24),
    water = Color(0xFF0E1E33),
    waterRim = Color(0xFF15304F),
    park = Color(0xFF0D1214),
    parkRim = Color(0xFF131A1E),
    buildingFill = Color(0xFF242A35),
    buildingRim = Color(0xFF3A4251),
    roadCasing = Color(0xFF1E2532),
    roadMinor = Color(0xFF465068),
    roadSecondary = Color(0xFF566179),
    roadPrimary = Color(0xFF6A7690),
    roadPrimaryCasing = Color(0xFF8792AC),
    motorwayFill = Color(0xFF7C89A6),
    motorwayCasing = Color(0xFF9AA6C2),
    railColor = Color(0xFF2A303C),
    labelText = Color(0xFFD3DAE6),
    labelHalo = Color(0xFF0B0E14),
    shieldBg = Color(0xFF1A2030),
    shieldBorder = Color(0xFF4A5468),
    shieldText = Color(0xFFE2E8F0)
)

/**
 * The four map looks. Old saved keys (from when there were more color-only variants) map onto the
 * closest of these in [fromKey].
 */
enum class MapStyle(
    val displayName: String,
    val subtitle: String,
    val tileUrlTemplate: String,
    val isDarkCanvas: Boolean,
    val fallbackBgColor: Color,
    val fallbackGridColor: Color,
    val tileColorFilter: ColorFilter? = null,
    val vectorTheme: VectorMapTheme? = null,
    val darkVectorTheme: VectorMapTheme? = null,
    /** Whether the tilted view raises buildings into 3D blocks (otherwise they stay flat). */
    val buildings3d: Boolean = false,
    /** How strongly the app's theme colors tint this map (0 = keep its own colors). */
    val themeTint: Float = 0f
) {
    MODERN(
        displayName = "Modern",
        subtitle = "Theme colors, 3D buildings",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = true,
        fallbackBgColor = Color(0xFF0B0E14),
        fallbackGridColor = Color(0xFF141A24),
        vectorTheme = DayVectorTheme,
        darkVectorTheme = NavyVectorTheme,
        buildings3d = true,
        themeTint = 1f
    ),
    MINIMAL(
        displayName = "Minimal",
        subtitle = "Quiet neutral greys",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = false,
        fallbackBgColor = Color(0xFFFAFAFA),
        fallbackGridColor = Color(0xFFE4E4E7),
        vectorTheme = LightVectorTheme,
        darkVectorTheme = MinimalDarkVectorTheme,
        themeTint = 0.35f
    ),
    RALLY(
        displayName = "Rally",
        subtitle = "Dirt stage, trees, fences",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = false,
        fallbackBgColor = Color(0xFFE9DCC3),
        fallbackGridColor = Color(0xFFDDCDB0),
        vectorTheme = RallyDirtVectorTheme,
        darkVectorTheme = RallyDirtDarkVectorTheme,
        themeTint = 0.35f
    ),
    SATELLITE(
        displayName = "Satellite",
        subtitle = "Aerial imagery",
        tileUrlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
        isDarkCanvas = true,
        fallbackBgColor = Color(0xFF0E1B1A),
        fallbackGridColor = Color(0xFF1A2F2C),
        vectorTheme = null,
        darkVectorTheme = null
    );

    fun resolveVectorTheme(isDarkTheme: Boolean): VectorMapTheme? =
        if (isDarkTheme) darkVectorTheme ?: vectorTheme else vectorTheme

    companion object {
        fun fromKey(raw: String?): MapStyle = when (raw) {
            "NAVY", "STREET" -> MODERN
            "MIDNIGHT", "SILVER" -> MINIMAL
            "DAYLIGHT" -> RALLY
            else -> entries.firstOrNull { it.name == raw } ?: MODERN
        }
    }
}

/**
 * Blends a map's own colors with the app's theme, so the map matches the chosen palette
 * (Kudari, Material You, wallpaper or custom). [accent] is the theme's primary color and
 * [surface] its background. [strength] 1 = full Modern tint (ground, buildings, roads and
 * highways), lower values only touch the highway and shield accents.
 */
fun VectorMapTheme.tintedWith(accent: Color, surface: Color, strength: Float): VectorMapTheme {
    if (strength <= 0f) return this
    val s = strength.coerceIn(0f, 1f)
    fun mix(a: Color, b: Color, t: Float): Color {
        val k = (t * s).coerceIn(0f, 1f)
        return Color(
            red = a.red + (b.red - a.red) * k,
            green = a.green + (b.green - a.green) * k,
            blue = a.blue + (b.blue - a.blue) * k,
            alpha = 1f
        )
    }
    val full = s >= 0.99f
    val tintedSurface = mix(surface, accent, 0.10f)
    return copy(
        ground = if (full) mix(ground, surface, 0.65f) else ground,
        grid = if (full) mix(grid, tintedSurface, 0.5f) else grid,
        park = if (full) mix(park, tintedSurface, 0.25f) else park,
        parkRim = if (full) mix(parkRim, tintedSurface, 0.25f) else parkRim,
        buildingFill = if (full) mix(buildingFill, tintedSurface, 0.45f) else buildingFill,
        buildingRim = if (full) mix(buildingRim, accent, 0.18f) else buildingRim,
        roadMinor = if (full) mix(roadMinor, tintedSurface, 0.25f) else roadMinor,
        roadSecondary = if (full) mix(roadSecondary, tintedSurface, 0.2f) else roadSecondary,
        roadPrimaryCasing = mix(roadPrimaryCasing, accent, 0.35f),
        motorwayFill = mix(motorwayFill, accent, 0.45f),
        motorwayCasing = mix(motorwayCasing, accent, 0.7f),
        labelHalo = if (full) mix(labelHalo, surface, 0.65f) else labelHalo,
        shieldBorder = mix(shieldBorder, accent, 0.9f)
    )
}

enum class RouteLineStyle(
    val displayName: String,
    val description: String
) {
    NEON_SOLID("Neon Glow", "Luminous halo & core ribbon"),
    SPEED_HEATMAP("Speed Heat", "Dynamic green-amber-red by speed"),
    DASHED_TACTICAL("Tactical Dash", "Precision segmented trail"),
    DOTTED_PULSE("Pulse Dots", "Breadcrumb telemetry beacons"),
    DOUBLE_RAIL("Twin Rail", "Dual parallel highway tracks");

    companion object {
        fun fromKey(raw: String?): RouteLineStyle =
            entries.firstOrNull { it.name == raw } ?: NEON_SOLID
    }
}

enum class RouteLineColor(
    val displayName: String,
    val color: Color
) {
    AMBER("Rally Gold", SolarAmber),
    CRIMSON("FIA Red", SignalCrimson),
    MINT("Stage Green", HyperMint),
    CYAN("Cyan", TrailCyan),
    MAGENTA("Coral", SignalMagenta),
    WHITE("Obsidian", CloudWhite);

    companion object {
        fun fromKey(raw: String?): RouteLineColor =
            entries.firstOrNull { it.name == raw } ?: AMBER
    }
}

enum class RecordingState {
    IDLE,
    RECORDING,
    PAUSED
}

enum class CongestionLevel(val label: String) {
    CLEAR("Clear Flow"),
    MODERATE("Moderate Traffic"),
    HEAVY("Heavy Congestion")
}

data class GeoPointData(
    val lat: Double,
    val lng: Double,
    val speedMph: Double = 0.0,
    val bearing: Float = 0f,
    val timestampMs: Long = System.currentTimeMillis()
)

data class SpeedSample(
    val elapsedSeconds: Long,
    val speedMph: Double,
    val speedLimitMph: Double,
    val accelerationMs2: Double,
    val lateralG: Double = 0.0,
    val longitudinalG: Double = 0.0,
    /**
     * False when no real limit was known for this second (limits off, off road, or only a guess
     * from the road type). [speedLimitMph] then holds whatever the sign showed, often the default,
     * and must not be read as the limit: stats and graphs skip it.
     */
    val limitKnown: Boolean = true
) {
    fun toFirestoreMap(): Map<String, Any> = buildMap<String, Any> {
        put("t", elapsedSeconds)
        put("speed", speedMph)
        put("limit", speedLimitMph)
        put("accel", accelerationMs2)
        put("latG", lateralG)
        put("lonG", longitudinalG)
        // Only written when false, so older trips and backups read as known, as they always did.
        if (!limitKnown) put("limitKnown", false)
    }

    companion object {
        fun fromMap(map: Map<*, *>): SpeedSample = SpeedSample(
            elapsedSeconds = (map["t"] as? Number)?.toLong() ?: 0L,
            speedMph = (map["speed"] as? Number)?.toDouble() ?: 0.0,
            speedLimitMph = (map["limit"] as? Number)?.toDouble() ?: 45.0,
            accelerationMs2 = (map["accel"] as? Number)?.toDouble() ?: 0.0,
            lateralG = (map["latG"] as? Number)?.toDouble() ?: 0.0,
            longitudinalG = (map["lonG"] as? Number)?.toDouble() ?: 0.0,
            limitKnown = map["limitKnown"] as? Boolean ?: true
        )
    }
}

data class RoutePointSample(
    val lat: Double,
    val lng: Double,
    val speedMph: Double
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "lat" to lat,
        "lng" to lng,
        "speed" to speedMph
    )

    companion object {
        fun fromMap(map: Map<*, *>): RoutePointSample = RoutePointSample(
            lat = (map["lat"] as? Number)?.toDouble() ?: 0.0,
            lng = (map["lng"] as? Number)?.toDouble() ?: 0.0,
            speedMph = (map["speed"] as? Number)?.toDouble() ?: 0.0
        )
    }
}

data class RouteOption(
    val id: String,
    val name: String,
    val distanceMeters: Double,
    val durationSeconds: Long,
    val trafficDelaySeconds: Long,
    val congestionLevel: CongestionLevel,
    val points: List<GeoPointData>,
    val recommended: Boolean,
    val sourceLabel: String,
    val maneuvers: List<com.kudari.app.navigation.RouteManeuver> = emptyList(),
    /** True when the driver asked to avoid tolls but the router could not honour it. */
    val tollAvoidanceUnavailable: Boolean = false,
    /** Crashes, jams and closures on this route, for the "on your route" warning. */
    val trafficAlerts: List<RouteTrafficAlert> = emptyList()
)

/** One crash, jam or hazard found along a route. */
data class RouteTrafficAlert(
    val id: String,
    val type: RoadReportType,
    val label: String
)

data class DestinationSuggestion(
    val displayName: String,
    val shortName: String,
    val lat: Double,
    val lng: Double,
    val distanceMeters: Double? = null,
    val category: String? = null,
    /**
     * True when the source gave only an address and [shortName] is the words the driver typed.
     * A result from another source with the place's real name replaces it.
     */
    val nameGuessed: Boolean = false,
    /** The driver's own name for a saved place, such as "Work" or "Mom's". Null when none is set. */
    val label: String? = null
) {
    /** What to call the place on screen: the driver's label when there is one, else its name. */
    val title: String get() = label?.takeIf { it.isNotBlank() } ?: shortName
}

data class MinuteUpdateItem(
    val id: Long,
    val minuteMark: Int,
    val timeLabel: String,
    val distanceDeltaMeters: Double,
    val avgSpeedMph: Double,
    val avgAccelMs2: Double,
    val violationsCount: Int,
    val trafficStatus: String,
    val bestRouteSummary: String
)

@Keep
data class DriveTrip(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val destinationLabel: String = "",
    val distanceMeters: Double = 0.0,
    val durationSeconds: Long = 0L,
    val maxSpeedMph: Double = 0.0,
    val avgSpeedMph: Double = 0.0,
    val avgAccelerationMs2: Double = 0.0,
    val maxAccelerationMs2: Double = 0.0,
    val speedLimitViolations: Long = 0L,
    val maxExcessSpeedMph: Double = 0.0,
    val speedingDurationSeconds: Long = 0L,
    val mapStyle: String = MapStyle.MODERN.name,
    val lineStyle: String = RouteLineStyle.NEON_SOLID.name,
    val lineColorKey: String = RouteLineColor.AMBER.name,
    val trafficSummary: String = "",
    val speedSamples: List<Map<String, Any>> = emptyList(),
    val routePoints: List<Map<String, Any>> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    /** The Garage car this drive was driven in, or empty when none was picked. */
    val vehicleId: String = ""
) {
    fun parsedSpeedSamples(): List<SpeedSample> =
        speedSamples.map { SpeedSample.fromMap(it) }

    fun parsedRoutePoints(): List<RoutePointSample> =
        routePoints.map { RoutePointSample.fromMap(it) }
}

enum class RoadReportType(
    val displayName: String,
    val shortBadge: String,
    val color: Color
) {
    POLICE("Police", "POL", Color(0xFF3B82F6)),
    ACCIDENT("Accident", "ACC", SignalCrimson),
    HAZARD("Hazard", "HZD", SolarAmber),
    TRAFFIC_JAM("Heavy Jam", "JAM", Color(0xFFFF6D00)),
    SPEED_CAMERA("Speed Cam", "CAM", SignalMagenta);

    companion object {
        fun fromKey(raw: String?): RoadReportType =
            entries.firstOrNull { it.name == raw } ?: HAZARD
    }
}

@Keep
data class RoadReport(
    val id: String = "",
    val reporterId: String = "",
    val reportType: String = RoadReportType.HAZARD.name,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val note: String = "",
    val confirmations: Long = 1L,
    val active: Boolean = true,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class OsmRoadMarker(
    val id: String,
    val type: RoadReportType,
    val label: String,
    val lat: Double,
    val lng: Double,
    /** Delay the source reports for this incident, in seconds (0 when unknown). */
    val delaySeconds: Long = 0L
)

/** Marker outline used for a place category, so categories read at a glance by shape and color. */
enum class PoiShape { CIRCLE, DIAMOND, SQUARE, TRIANGLE, HEXAGON }

/**
 * The few general place types shown on the map. Each has its own color and marker shape.
 * [rallyCode] is a short tag kept for compact labels.
 */
enum class PoiCategory(
    val rallyCode: String,
    val displayName: String,
    val shape: PoiShape,
    val pinColorLight: Color,
    val pinColorDark: Color,
    val labelColorLight: Color,
    val labelColorDark: Color
) {
    FOOD_DRINK(
        rallyCode = "FOOD",
        displayName = "Food",
        shape = PoiShape.CIRCLE,
        pinColorLight = Color(0xFFEA580C),
        pinColorDark = Color(0xFFFB923C),
        labelColorLight = Color(0xFF9A3412),
        labelColorDark = Color(0xFFFED7AA)
    ),
    GAS(
        rallyCode = "GAS",
        displayName = "Gas",
        shape = PoiShape.DIAMOND,
        pinColorLight = Color(0xFF16A34A),
        pinColorDark = Color(0xFF4ADE80),
        labelColorLight = Color(0xFF166534),
        labelColorDark = Color(0xFFBBF7D0)
    ),
    AUTO_PARTS(
        rallyCode = "AUTO",
        displayName = "Auto Service",
        shape = PoiShape.SQUARE,
        pinColorLight = Color(0xFF2563EB),
        pinColorDark = Color(0xFF60A5FA),
        labelColorLight = Color(0xFF1E40AF),
        labelColorDark = Color(0xFFBFDBFE)
    ),
    SHOPPING(
        rallyCode = "SHOP",
        displayName = "Stores",
        shape = PoiShape.TRIANGLE,
        pinColorLight = Color(0xFFCA8A04),
        pinColorDark = Color(0xFFFACC15),
        labelColorLight = Color(0xFF854D0E),
        labelColorDark = Color(0xFFFEF08A)
    ),
    HEALTH(
        rallyCode = "MED",
        displayName = "Medical",
        shape = PoiShape.HEXAGON,
        pinColorLight = Color(0xFFDC2626),
        pinColorDark = Color(0xFFF87171),
        labelColorLight = Color(0xFF991B1B),
        labelColorDark = Color(0xFFFECACA)
    );

    companion object {
        fun fromOsmTags(cls: String, subclass: String = ""): PoiCategory? {
            val c = cls.lowercase(Locale.US).trim()
            val s = subclass.lowercase(Locale.US).trim()
            return when {
                s in setOf("fuel", "charging_station") || c in setOf("fuel", "charging_station") -> GAS

                s in setOf("car_parts", "car_repair", "tyres", "car", "motorcycle", "car_wash") ||
                    c in setOf("car_parts", "car_repair", "car", "car_wash") -> AUTO_PARTS

                s in setOf("restaurant", "fast_food", "cafe", "bakery", "bar", "pub", "ice_cream", "food_court", "coffee", "biergarten") ||
                    c in setOf("restaurant", "fast_food", "cafe", "bar", "pub", "bakery", "ice_cream", "food_and_drink") -> FOOD_DRINK

                s in setOf("supermarket", "convenience", "grocery", "department_store", "mall", "hardware", "doityourself", "electronics", "variety_store", "wholesale") ||
                    c in setOf("grocery", "supermarket", "convenience", "hardware", "shopping") -> SHOPPING

                s in setOf("hospital", "clinic", "pharmacy", "doctors", "urgent_care") ||
                    c in setOf("hospital", "pharmacy", "doctors", "clinic", "health") -> HEALTH

                else -> null
            }
        }

        fun fromKey(raw: String?): PoiCategory? = entries.firstOrNull { it.name == raw }
    }
}

data class MapPoiItem(
    val id: String,
    val name: String,
    val category: PoiCategory,
    val lat: Double,
    val lng: Double,
    val rank: Int = 50
)

@Keep
data class DriverPreferences(
    val userId: String = "",
    val mapStyle: String = MapStyle.MODERN.name,
    val lineStyle: String = RouteLineStyle.NEON_SOLID.name,
    val lineColorKey: String = RouteLineColor.AMBER.name,
    val lineWidthDp: Double = 5.5,
    val useMetricUnits: Boolean = false,
    val defaultSpeedLimitMph: Long = 45L,
    val vibrationAlertEnabled: Boolean = true,
    val avoidTolls: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

object UnitFormatter {
    private const val MPH_TO_KMH = 1.609344
    private const val METERS_PER_MILE = 1609.344

    fun speedValue(mph: Double, useMetric: Boolean): Double =
        if (useMetric) mph * MPH_TO_KMH else mph

    fun speedUnit(useMetric: Boolean): String = if (useMetric) "km/h" else "mph"

    fun formatSpeedInt(mph: Double, useMetric: Boolean): String =
        String.format(Locale.US, "%d", speedValue(mph, useMetric).toInt().coerceAtLeast(0))

    fun formatSpeedDecimal(mph: Double, useMetric: Boolean): String =
        String.format(Locale.US, "%.1f %s", speedValue(mph, useMetric).coerceAtLeast(0.0), speedUnit(useMetric))

    fun formatDistance(meters: Double, useMetric: Boolean): String {
        val safeMeters = meters.coerceAtLeast(0.0)
        return if (useMetric) {
            if (safeMeters < 1000.0) {
                String.format(Locale.US, "%.0f m", safeMeters)
            } else {
                String.format(Locale.US, "%.2f km", safeMeters / 1000.0)
            }
        } else {
            val miles = safeMeters / METERS_PER_MILE
            if (miles < 0.1) {
                String.format(Locale.US, "%.0f ft", safeMeters * 3.28084)
            } else {
                String.format(Locale.US, "%.2f mi", miles)
            }
        }
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatEta(durationSeconds: Long): String {
        val mins = (durationSeconds / 60L).coerceAtLeast(1L)
        return if (mins >= 60L) {
            "${mins / 60}h ${mins % 60}m"
        } else {
            "$mins min"
        }
    }

    const val GRAVITY_MS2 = 9.80665

    fun ms2ToG(ms2: Double): Double = ms2 / GRAVITY_MS2

    fun formatGForce(accelMs2: Double): String =
        String.format(Locale.US, "%.2f g", (accelMs2 / GRAVITY_MS2).coerceAtLeast(0.0))

    fun formatGValue(g: Double): String =
        String.format(Locale.US, "%.2f g", g.coerceAtLeast(0.0))

    fun formatSignedG(g: Double): String =
        String.format(Locale.US, "%+.2f g", g)

    fun formatAccel(ms2: Double): String = formatGForce(ms2)
}
