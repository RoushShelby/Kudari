package com.kudari.app.data.garage

import org.json.JSONArray
import org.json.JSONObject

/** A color scheme for a card. [onDark] and [onLight] are ARGB accents for a dark and a light card. */
enum class CardScheme(val key: String, val label: String, val onDark: Long, val onLight: Long) {
    ORANGE("orange", "Orange", 0xFFFF7A3D, 0xFFE85D1F),
    RED("red", "Red", 0xFFFB7185, 0xFFBE123C),
    GOLD("gold", "Gold", 0xFFFBBF24, 0xFFA16207),
    GREEN("green", "Green", 0xFF4ADE80, 0xFF15803D),
    BLUE("blue", "Blue", 0xFF38BDF8, 0xFF0369A1),
    PURPLE("purple", "Purple", 0xFFC084FC, 0xFF7E22CE),
    SILVER("silver", "Silver", 0xFFD4D4D8, 0xFF3F3F46);

    companion object {
        fun fromKey(key: String?): CardScheme? = entries.firstOrNull { it.key == key }
    }
}

/** How the driver's own Garage cards look. The background belongs to each car. */
data class CarCardStyle(
    /** What the card shows, in order. */
    val stats: List<CardStat> = DEFAULT_STATS,
    /** Null for the color of the car's rarity. */
    val scheme: CardScheme? = null,
    /** Null for the shiniest finish the car has unlocked. */
    val finish: CardFinish? = null,
    /** What friends see behind a car that stands in front of the driver's own picture: a small copy of it, or a built-in scene. */
    val scene: GarageBackground = GarageBackground.OWN
) {
    /** Whether [car]'s card comes with a small copy of the driver's own background. */
    fun sendsOwnScene(car: GarageCarEntity): Boolean =
        scene == GarageBackground.OWN && car.backgroundKey == GarageBackground.OWN.key

    fun toJson(): JSONObject = JSONObject()
        .put("stats", JSONArray(stats.map { it.name }))
        .put("scheme", scheme?.key.orEmpty())
        .put("finish", finish?.key.orEmpty())
        .put("scene", scene.key)

    companion object {
        val DEFAULT_STATS = listOf(CardStat.DISTANCE, CardStat.DRIVES, CardStat.NEW_ROAD)

        fun fromJson(json: JSONObject): CarCardStyle = CarCardStyle(
            stats = json.optJSONArray("stats")?.names()
                ?.mapNotNull { name -> CardStat.entries.firstOrNull { it.name == name } }?.distinct()
                ?: DEFAULT_STATS,
            scheme = CardScheme.fromKey(json.optString("scheme")),
            finish = CardFinish.fromKey(json.optString("finish")),
            scene = GarageBackground.entries.firstOrNull { it.key == json.optString("scene") } ?: GarageBackground.OWN
        )
    }
}

/** A number the shared drive card can show. */
enum class DriveStat(val label: String) {
    DISTANCE("Distance"),
    TIME("Time"),
    TOP_SPEED("Top speed"),
    AVG_SPEED("Avg speed"),
    PEAK_G("Peak g"),
    ALERTS("Alerts")
}

/** The layouts of the shared drive card, each with the stats it starts with. */
enum class ShareCardStyle(val label: String, val defaultStats: List<DriveStat>) {
    STATS("Full stats", DriveStat.entries.toList()),
    ROUTE("Route", listOf(DriveStat.DISTANCE, DriveStat.TIME, DriveStat.TOP_SPEED)),
    RALLY("Rally timing", listOf(DriveStat.TIME, DriveStat.DISTANCE, DriveStat.TOP_SPEED, DriveStat.AVG_SPEED, DriveStat.PEAK_G)),
    MINIMAL("Minimal", listOf(DriveStat.DISTANCE, DriveStat.TIME, DriveStat.TOP_SPEED, DriveStat.AVG_SPEED))
}

/** What is behind the shared drive card: a drawn pattern, or one of the Garage scenes. */
enum class DriveCardBackground(val key: String, val label: String, val scene: GarageBackground? = null) {
    PLAIN("plain", "Plain"),
    CARBON("carbon", "Carbon"),
    CONTOURS("contours", "Contours"),
    CHECKERED("checkered", "Checkered"),
    RALLY("rally", "Rally start", GarageBackground.RALLY),
    GARAGE("garage", "Garage", GarageBackground.GARAGE),
    MINIMAL("minimal", "Studio", GarageBackground.MINIMAL),
    OWN("own", "Your own", GarageBackground.OWN);

    companion object {
        fun fromKey(key: String?): DriveCardBackground = entries.firstOrNull { it.key == key } ?: PLAIN
    }
}

/** How the driver's shared drive cards look. It is kept, so the next card starts the same way. */
data class DriveCardLook(
    val style: ShareCardStyle = ShareCardStyle.STATS,
    /** Null follows the app's theme. */
    val dark: Boolean? = null,
    /** The stats picked for each layout, in order. A layout left out shows its own defaults. */
    val stats: Map<ShareCardStyle, List<DriveStat>> = emptyMap(),
    val background: DriveCardBackground = DriveCardBackground.PLAIN,
    val scheme: CardScheme = CardScheme.ORANGE,
    val finish: CardFinish = CardFinish.PLAIN,
    val showRoute: Boolean = true,
    val showDate: Boolean = true,
    val showCar: Boolean = false,
    /** The social media handle from the driver's Garage cards, when they have typed one in. */
    val showHandle: Boolean = false
) {
    val shownStats: List<DriveStat> get() = stats[style] ?: style.defaultStats

    /** Adds [stat] at the end of the current layout's stats, or takes it off. */
    fun toggled(stat: DriveStat): DriveCardLook {
        val now = shownStats
        return copy(stats = stats + (style to if (stat in now) now - stat else now + stat))
    }

    /** The picked finish, but never one that [level] has not unlocked. */
    fun finishAt(level: Int): CardFinish = minOf(finish, CardFinish.unlockedAt(level))

    fun toJson(): JSONObject = JSONObject()
        .put("style", style.name)
        .put("theme", when (dark) { null -> ""; true -> "dark"; false -> "light" })
        .put("stats", JSONObject().also { all -> stats.forEach { (s, list) -> all.put(s.name, JSONArray(list.map { it.name })) } })
        .put("background", background.key)
        .put("scheme", scheme.key)
        .put("finish", finish.key)
        .put("showRoute", showRoute)
        .put("showDate", showDate)
        .put("showCar", showCar)
        .put("showHandle", showHandle)

    companion object {
        fun fromJson(json: JSONObject): DriveCardLook {
            val picked = json.optJSONObject("stats")
            return DriveCardLook(
                style = ShareCardStyle.entries.firstOrNull { it.name == json.optString("style") } ?: ShareCardStyle.STATS,
                dark = when (json.optString("theme")) { "dark" -> true; "light" -> false; else -> null },
                stats = ShareCardStyle.entries.mapNotNull { s ->
                    picked?.optJSONArray(s.name)?.names()
                        ?.mapNotNull { name -> DriveStat.entries.firstOrNull { it.name == name } }?.distinct()
                        ?.let { s to it }
                }.toMap(),
                background = DriveCardBackground.fromKey(json.optString("background")),
                scheme = CardScheme.fromKey(json.optString("scheme")) ?: CardScheme.ORANGE,
                finish = CardFinish.fromKey(json.optString("finish")) ?: CardFinish.PLAIN,
                showRoute = json.optBoolean("showRoute", true),
                showDate = json.optBoolean("showDate", true),
                showCar = json.optBoolean("showCar", false),
                showHandle = json.optBoolean("showHandle", false)
            )
        }
    }
}

/** What can be left off the card of the car being driven, at the top of the Garage. */
enum class GarageCarPart(val label: String) {
    LEVEL("Level and XP"),
    MILES("Distance"),
    DRIVES("Drives"),
    NEW_ROADS("Distance explored"),
    BACKGROUNDS("Picture and background buttons")
}

/** The parts of the Garage under the car being driven. */
enum class GarageSection(val label: String, val canHide: Boolean = true) {
    MAP_MARKER("Map marker"),
    OTHER_CARS("Your other cars"),
    ACHIEVEMENTS("Achievements"),
    ROAD_BOOK("Road Book"),
    /** Always there, or a second car could not be added. */
    ADD_CAR("Add a car", canHide = false),
    FRIENDS("Friends")
}

/** What the driver wants to see in their Garage, and in which order. */
data class GarageLayout(
    val hiddenParts: Set<GarageCarPart> = emptySet(),
    val order: List<GarageSection> = GarageSection.entries.toList(),
    val hiddenSections: Set<GarageSection> = emptySet()
) {
    val shownSections: List<GarageSection> get() = order.filter { !it.canHide || it !in hiddenSections }

    fun shows(part: GarageCarPart): Boolean = part !in hiddenParts

    fun with(part: GarageCarPart, shown: Boolean) =
        copy(hiddenParts = if (shown) hiddenParts - part else hiddenParts + part)

    fun with(section: GarageSection, shown: Boolean) =
        copy(hiddenSections = if (shown || !section.canHide) hiddenSections - section else hiddenSections + section)

    /** Moves [section] one place up (-1) or down (1). */
    fun moved(section: GarageSection, by: Int): GarageLayout {
        val from = order.indexOf(section)
        val to = from + by
        if (from < 0 || to !in order.indices) return this
        return copy(order = order.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun toJson(): JSONObject = JSONObject()
        .put("hiddenParts", JSONArray(hiddenParts.map { it.name }))
        .put("order", JSONArray(order.map { it.name }))
        .put("hiddenSections", JSONArray(hiddenSections.map { it.name }))
        .put("markerFirst", true)

    companion object {
        private val ORDER_1_5 = listOf(
            GarageSection.OTHER_CARS, GarageSection.ACHIEVEMENTS, GarageSection.ROAD_BOOK,
            GarageSection.MAP_MARKER, GarageSection.ADD_CAR, GarageSection.FRIENDS
        )

        fun fromJson(json: JSONObject): GarageLayout {
            fun sections(key: String) = json.optJSONArray(key)?.names().orEmpty()
                .mapNotNull { name -> GarageSection.entries.firstOrNull { it.name == name } }.distinct()
            // Up to 1.5.0 the map marker sat below the Road Book, where it was easy to miss. Hiding any
            // part also saved that order, so only an order the driver changed is kept.
            val saved = sections("order").takeIf { json.has("markerFirst") || it != ORDER_1_5 }.orEmpty()
            return GarageLayout(
                hiddenParts = json.optJSONArray("hiddenParts")?.names().orEmpty()
                    .mapNotNull { name -> GarageCarPart.entries.firstOrNull { it.name == name } }.toSet(),
                // Sections added to Kudari later go after the ones the driver has already ordered.
                order = saved + (GarageSection.entries - saved.toSet()),
                hiddenSections = sections("hiddenSections").filter { it.canHide }.toSet()
            )
        }
    }
}

private fun JSONArray.names(): List<String> = (0 until length()).map { optString(it) }
