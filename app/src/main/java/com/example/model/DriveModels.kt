package com.example.model

import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.example.ui.theme.CloudWhite
import com.example.ui.theme.HyperMint
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalMagenta
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.TrailCyan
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
    roadCasing = Color(0xFFC9CFD8),
    roadMinor = Color(0xFFFFFFFF),
    roadSecondary = Color(0xFFFFFBEB),
    roadPrimary = Color(0xFFFEF08A),
    roadPrimaryCasing = Color(0xFFCA8A04),
    motorwayFill = Color(0xFFFDBA74),
    motorwayCasing = Color(0xFFEA580C),
    railColor = Color(0xFFB4BBC6),
    labelText = Color(0xFF27272A),
    labelHalo = Color(0xFFFFFFFF),
    shieldBg = Color(0xFFFFFFFF),
    shieldBorder = Color(0xFF52525B),
    shieldText = Color(0xFF18181B)
)

private val RallyVectorTheme = VectorMapTheme(
    ground = Color(0xFFF6F3EC),
    grid = Color(0xFFE6E0D4),
    water = Color(0xFF93C5FD),
    waterRim = Color(0xFF60A5FA),
    park = Color(0xFFBBF7D0),
    parkRim = Color(0xFF86EFAC),
    buildingFill = Color(0xFFE7E2D8),
    buildingRim = Color(0xFFD4CEC2),
    roadCasing = Color(0xFFC4BDB0),
    roadMinor = Color(0xFFFFFFFF),
    roadSecondary = Color(0xFFFEF3C7),
    roadPrimary = Color(0xFFFCD34D),
    roadPrimaryCasing = Color(0xFFB45309),
    motorwayFill = Color(0xFFFB923C),
    motorwayCasing = Color(0xFFC2410C),
    railColor = Color(0xFFA8A29E),
    labelText = Color(0xFF1C1917),
    labelHalo = Color(0xFFFAF8F5),
    shieldBg = Color(0xFFFFF7ED),
    shieldBorder = Color(0xFFEA580C),
    shieldText = Color(0xFF9A3412)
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
    roadCasing = Color(0xFFD4D4D8),
    roadMinor = Color(0xFFFFFFFF),
    roadSecondary = Color(0xFFFFFFFF),
    roadPrimary = Color(0xFFF4F4F5),
    roadPrimaryCasing = Color(0xFFA1A1AA),
    motorwayFill = Color(0xFF52525B),
    motorwayCasing = Color(0xFF27272A),
    railColor = Color(0xFFD4D4D8),
    labelText = Color(0xFF3F3F46),
    labelHalo = Color(0xFFFFFFFF),
    shieldBg = Color(0xFFFFFFFF),
    shieldBorder = Color(0xFF71717A),
    shieldText = Color(0xFF18181B)
)

private val NightVectorTheme = VectorMapTheme(
    ground = Color(0xFF0E131F),
    grid = Color(0xFF172033),
    water = Color(0xFF132642),
    waterRim = Color(0xFF1F3B63),
    park = Color(0xFF122620),
    parkRim = Color(0xFF1B3A30),
    buildingFill = Color(0xFF161E2E),
    buildingRim = Color(0xFF232F46),
    roadCasing = Color(0xFF090D16),
    roadMinor = Color(0xFF1D2536),
    roadSecondary = Color(0xFF253046),
    roadPrimary = Color(0xFF2E3B54),
    roadPrimaryCasing = Color(0xFF475569),
    motorwayFill = Color(0xFF34415A),
    motorwayCasing = Color(0xFF64748B),
    railColor = Color(0xFF334155),
    labelText = Color(0xFFE2E8F0),
    labelHalo = Color(0xFF0B101A),
    shieldBg = Color(0xFF182235),
    shieldBorder = Color(0xFF64748B),
    shieldText = Color(0xFFF8FAFC)
)

private val RallyDarkVectorTheme = VectorMapTheme(
    ground = Color(0xFF0F1115),
    grid = Color(0xFF191D24),
    water = Color(0xFF132438),
    waterRim = Color(0xFF1D3552),
    park = Color(0xFF14241D),
    parkRim = Color(0xFF1E362B),
    buildingFill = Color(0xFF181C24),
    buildingRim = Color(0xFF252B37),
    roadCasing = Color(0xFF090A0D),
    roadMinor = Color(0xFF1E222B),
    roadSecondary = Color(0xFF262B36),
    roadPrimary = Color(0xFF313642),
    roadPrimaryCasing = Color(0xFF574028),
    motorwayFill = Color(0xFF3A3430),
    motorwayCasing = Color(0xFF9A4A1C),
    railColor = Color(0xFF383E4A),
    labelText = Color(0xFFE4E4E7),
    labelHalo = Color(0xFF0A0C10),
    shieldBg = Color(0xFF1C1F26),
    shieldBorder = Color(0xFFEA580C),
    shieldText = Color(0xFFFED7AA)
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
    roadCasing = Color(0xFF08080A),
    roadMinor = Color(0xFF1D1D23),
    roadSecondary = Color(0xFF26262E),
    roadPrimary = Color(0xFF30303B),
    roadPrimaryCasing = Color(0xFF454554),
    motorwayFill = Color(0xFF3A3A47),
    motorwayCasing = Color(0xFF58586B),
    railColor = Color(0xFF32323D),
    labelText = Color(0xFFE4E4E7),
    labelHalo = Color(0xFF09090B),
    shieldBg = Color(0xFF18181B),
    shieldBorder = Color(0xFF52525B),
    shieldText = Color(0xFFFAFAFA)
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
    roadCasing = Color(0xFF0B0E14),
    roadMinor = Color(0xFF161B25),
    roadSecondary = Color(0xFF1D2330),
    roadPrimary = Color(0xFF283041),
    roadPrimaryCasing = Color(0xFF131822),
    motorwayFill = Color(0xFF323B4E),
    motorwayCasing = Color(0xFF161B25),
    railColor = Color(0xFF2A303C),
    labelText = Color(0xFF98A1B0),
    labelHalo = Color(0xFF0B0E14),
    shieldBg = Color(0xFF1A2030),
    shieldBorder = Color(0xFF4A5468),
    shieldText = Color(0xFFE2E8F0)
)

enum class MapStyle(
    val displayName: String,
    val subtitle: String,
    val tileUrlTemplate: String,
    val isDarkCanvas: Boolean,
    val fallbackBgColor: Color,
    val fallbackGridColor: Color,
    val tileColorFilter: ColorFilter? = null,
    val vectorTheme: VectorMapTheme? = null,
    val darkVectorTheme: VectorMapTheme? = null
) {
    NAVY(
        displayName = "Kudari Navy",
        subtitle = "Dark Navy with 2D & 3D Buildings",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = true,
        fallbackBgColor = Color(0xFF0B0E14),
        fallbackGridColor = Color(0xFF141A24),
        vectorTheme = NavyVectorTheme,
        darkVectorTheme = NavyVectorTheme
    ),
    MIDNIGHT(
        displayName = "Daylight Vector",
        subtitle = "Clean Vector Roads & Labels",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = false,
        fallbackBgColor = Color(0xFFF1F3F4),
        fallbackGridColor = Color(0xFFE2E5E9),
        vectorTheme = DayVectorTheme,
        darkVectorTheme = NightVectorTheme
    ),
    DAYLIGHT(
        displayName = "Rally Stage",
        subtitle = "Warm Stage Vector Style",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = false,
        fallbackBgColor = Color(0xFFF6F3EC),
        fallbackGridColor = Color(0xFFE6E0D4),
        vectorTheme = RallyVectorTheme,
        darkVectorTheme = RallyDarkVectorTheme
    ),
    SILVER(
        displayName = "Minimal Light",
        subtitle = "Crisp Minimal Vector",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = false,
        fallbackBgColor = Color(0xFFFAFAFA),
        fallbackGridColor = Color(0xFFE4E4E7),
        vectorTheme = LightVectorTheme,
        darkVectorTheme = MinimalDarkVectorTheme
    ),
    STREET(
        displayName = "Night Stage",
        subtitle = "Dark Navigation Vector",
        tileUrlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        isDarkCanvas = true,
        fallbackBgColor = Color(0xFF0E131F),
        fallbackGridColor = Color(0xFF172033),
        vectorTheme = NightVectorTheme,
        darkVectorTheme = NightVectorTheme
    ),
    SATELLITE(
        displayName = "Satellite",
        subtitle = "Aerial Terrain Imagery",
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
        fun fromKey(raw: String?): MapStyle =
            entries.firstOrNull { it.name == raw } ?: NAVY
    }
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
    val longitudinalG: Double = 0.0
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "t" to elapsedSeconds,
        "speed" to speedMph,
        "limit" to speedLimitMph,
        "accel" to accelerationMs2,
        "latG" to lateralG,
        "lonG" to longitudinalG
    )

    companion object {
        fun fromMap(map: Map<*, *>): SpeedSample = SpeedSample(
            elapsedSeconds = (map["t"] as? Number)?.toLong() ?: 0L,
            speedMph = (map["speed"] as? Number)?.toDouble() ?: 0.0,
            speedLimitMph = (map["limit"] as? Number)?.toDouble() ?: 45.0,
            accelerationMs2 = (map["accel"] as? Number)?.toDouble() ?: 0.0,
            lateralG = (map["latG"] as? Number)?.toDouble() ?: 0.0,
            longitudinalG = (map["lonG"] as? Number)?.toDouble() ?: 0.0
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
    val maneuvers: List<com.example.navigation.RouteManeuver> = emptyList(),
    /** True when the driver asked to avoid tolls but the router could not honour it. */
    val tollAvoidanceUnavailable: Boolean = false
)

data class DestinationSuggestion(
    val displayName: String,
    val shortName: String,
    val lat: Double,
    val lng: Double,
    val distanceMeters: Double? = null,
    val category: String? = null
)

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
    val mapStyle: String = MapStyle.NAVY.name,
    val lineStyle: String = RouteLineStyle.NEON_SOLID.name,
    val lineColorKey: String = RouteLineColor.AMBER.name,
    val trafficSummary: String = "",
    val speedSamples: List<Map<String, Any>> = emptyList(),
    val routePoints: List<Map<String, Any>> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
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
    val lng: Double
)

enum class PoiCategory(
    val rallyCode: String,
    val displayName: String,
    val pinColorLight: Color,
    val pinColorDark: Color,
    val labelColorLight: Color,
    val labelColorDark: Color
) {
    FOOD_DRINK(
        rallyCode = "PIT",
        displayName = "Food Pit Stop",
        pinColorLight = Color(0xFFD9480F),
        pinColorDark = Color(0xFFFF7A3D),
        labelColorLight = Color(0xFF9C3209),
        labelColorDark = Color(0xFFFFB088)
    ),
    AUTO_PARTS(
        rallyCode = "SVC",
        displayName = "Service & Parts",
        pinColorLight = Color(0xFF0284C7),
        pinColorDark = Color(0xFF38BDF8),
        labelColorLight = Color(0xFF0369A1),
        labelColorDark = Color(0xFF7DD3FC)
    ),
    SHOPPING(
        rallyCode = "SUP",
        displayName = "Supply Point",
        pinColorLight = Color(0xFFB45309),
        pinColorDark = Color(0xFFFBBF24),
        labelColorLight = Color(0xFF92400E),
        labelColorDark = Color(0xFFFDE68A)
    ),
    HEALTH(
        rallyCode = "MED",
        displayName = "Medical Point",
        pinColorLight = Color(0xFFDC2626),
        pinColorDark = Color(0xFFF87171),
        labelColorLight = Color(0xFFB91C1C),
        labelColorDark = Color(0xFFFCA5A5)
    ),
    LODGING(
        rallyCode = "BIV",
        displayName = "Bivouac Stay",
        pinColorLight = Color(0xFF7C3AED),
        pinColorDark = Color(0xFFA78BFA),
        labelColorLight = Color(0xFF6D28D9),
        labelColorDark = Color(0xFFC4B5FD)
    ),
    OUTDOORS(
        rallyCode = "SEC",
        displayName = "Stage Sector",
        pinColorLight = Color(0xFF15803D),
        pinColorDark = Color(0xFF4ADE80),
        labelColorLight = Color(0xFF166534),
        labelColorDark = Color(0xFF86EFAC)
    ),
    CIVIC(
        rallyCode = "CP",
        displayName = "Control Point",
        pinColorLight = Color(0xFF334155),
        pinColorDark = Color(0xFF94A3B8),
        labelColorLight = Color(0xFF1E293B),
        labelColorDark = Color(0xFFCBD5E1)
    );

    companion object {
        fun fromOsmTags(cls: String, subclass: String = ""): PoiCategory? {
            val c = cls.lowercase(Locale.US).trim()
            val s = subclass.lowercase(Locale.US).trim()
            return when {
                s in setOf("car_parts", "car_repair", "tyres", "car", "motorcycle", "car_wash", "fuel", "charging_station") ||
                    c in setOf("fuel", "car_parts", "car_repair", "car", "parking") -> AUTO_PARTS

                s in setOf("restaurant", "fast_food", "cafe", "bakery", "bar", "pub", "ice_cream", "food_court", "coffee", "biergarten") ||
                    c in setOf("restaurant", "fast_food", "cafe", "bar", "pub", "bakery", "ice_cream", "food_and_drink") -> FOOD_DRINK

                s in setOf("supermarket", "convenience", "grocery", "department_store", "mall", "hardware", "doityourself", "electronics", "clothes", "shoes", "furniture", "variety_store", "wholesale", "alcohol", "beverages", "books", "gift", "pet", "florist", "hairdresser") ||
                    c in setOf("shop", "grocery", "supermarket", "clothing_store", "hardware", "shopping", "commercial") -> SHOPPING

                s in setOf("hospital", "clinic", "pharmacy", "dentist", "doctors", "veterinary") ||
                    c in setOf("hospital", "pharmacy", "doctors", "dentist", "clinic", "health") -> HEALTH

                s in setOf("hotel", "motel", "hostel", "guest_house", "chalet") ||
                    c in setOf("lodging", "hotel", "motel") -> LODGING

                s in setOf("park", "playground", "stadium", "golf_course", "garden", "camp_site", "attraction", "museum", "zoo", "theme_park", "cinema", "theatre") ||
                    c in setOf("park", "pitch", "stadium", "museum", "attraction", "campsite", "entertainment") -> OUTDOORS

                s in setOf("school", "college", "university", "library", "bank", "atm", "post_office", "police", "fire_station", "townhall") ||
                    c in setOf("school", "college", "library", "bank", "post", "police", "town_hall") -> CIVIC

                else -> null
            }
        }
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
    val mapStyle: String = MapStyle.NAVY.name,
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
