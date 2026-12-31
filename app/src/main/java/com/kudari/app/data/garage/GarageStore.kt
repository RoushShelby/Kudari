package com.kudari.app.data.garage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.json.JSONException
import org.json.JSONObject

/** What the map draws at the driver's position. */
enum class MapMarkerMode {
    /** A small 3D car in the color of the Garage car being driven, or the arrow when there is none. */
    TOY,
    /** The Garage car's own picture in a round badge, or the arrow when there is none. */
    BADGE,
    /** A rally paper plane arrow, without a car. */
    ARROW;

    companion object {
        /** 1.5.0 saved "CAR" for its only car marker and "DOT" for the dot the arrow replaced. */
        fun fromKey(key: String?): MapMarkerMode =
            if (key == "DOT") ARROW else entries.firstOrNull { it.name == key } ?: TOY
    }
}

/** Things achievements count that aren't saved anywhere else. [key] is what they are saved as. */
enum class GarageCounter(val key: String) {
    CARD_FLIPS("card_flips"),
    GARAGE_CHANGES("garage_changes")
}

/** Small Garage settings: which car is being driven and what the map marker shows. */
class GarageStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The car new drives are logged to and the map marker shows, or null for none. */
    var activeCarId: String?
        get() = prefs.getString(KEY_ACTIVE_CAR, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_ACTIVE_CAR, value).apply()
        }

    var markerMode: MapMarkerMode
        get() = MapMarkerMode.fromKey(prefs.getString(KEY_MARKER_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_MARKER_MODE, value.name).apply()
        }

    /** Every achievement this driver has, with when it was earned in ms. */
    val achievements: Map<GarageAchievement, Long>
        get() = GarageAchievement.entries
            .filter { prefs.contains(KEY_ACHIEVEMENT + it.key) }
            .associateWith { prefs.getLong(KEY_ACHIEVEMENT + it.key, 0L) }

    /** Gives an achievement. One the driver already has keeps the earlier time. */
    fun earn(achievement: GarageAchievement, atMs: Long = System.currentTimeMillis()) {
        val key = KEY_ACHIEVEMENT + achievement.key
        if (prefs.contains(key) && prefs.getLong(key, 0L) <= atMs) return
        prefs.edit().putLong(key, atMs).apply()
    }

    /** Sets when an achievement was earned, or takes it back with null. */
    fun correct(achievement: GarageAchievement, atMs: Long?) {
        val key = KEY_ACHIEVEMENT + achievement.key
        prefs.edit().apply { if (atMs == null) remove(key) else putLong(key, atMs) }.apply()
    }

    /** [achievements], and again whenever one is added, on any screen or by a restored backup. */
    fun observeAchievements(): Flow<Map<GarageAchievement, Long>> =
        changes(KEY_ACHIEVEMENT).map { achievements }.distinctUntilChanged()

    /** How often the driver did something in the Garage that no drive can tell. */
    fun count(counter: GarageCounter): Int = prefs.getInt(KEY_COUNT + counter.key, 0)

    fun countUp(counter: GarageCounter) {
        prefs.edit().putInt(KEY_COUNT + counter.key, count(counter) + 1).apply()
    }

    /** Emits now, and every time a count goes up. */
    fun observeCounts(): Flow<Unit> = changes(KEY_COUNT)

    /** The counts, for the Drive backup. */
    fun countsJson(): JSONObject = JSONObject().also { all -> GarageCounter.entries.forEach { all.put(it.key, count(it)) } }

    /** Brings back counts from a backup. This phone's own count stays when it is higher. */
    fun restoreCounts(json: JSONObject?) {
        GarageCounter.entries.forEach { counter ->
            val saved = json?.optInt(counter.key) ?: 0
            if (saved > count(counter)) prefs.edit().putInt(KEY_COUNT + counter.key, saved).apply()
        }
    }

    /** Emits now, and whenever something saved under a name that starts with [prefix] changes. */
    private fun changes(prefix: String): Flow<Unit> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(prefix)) trySend(Unit)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    /** The Beta Tester achievement: this driver used Kudari before its Play Store release. */
    val betaTester: Boolean
        get() = GarageAchievement.BETA_TESTER in achievements

    /** The name on the cards this driver shares, or empty. Never filled in from their account. */
    var driverName: String
        get() = prefs.getString(KEY_DRIVER_NAME, null).orEmpty()
        set(value) {
            prefs.edit().putString(KEY_DRIVER_NAME, FriendCard.cleanDriver(value)).apply()
        }

    /** The folder of the driver's own background picture, or null when they haven't picked one. */
    var ownSceneId: String?
        get() = prefs.getString(KEY_OWN_SCENE, null)?.takeIf(GarageBackup::isCarId)
        set(value) {
            prefs.edit().putString(KEY_OWN_SCENE, value).apply()
        }

    /** What the Garage tab shows. */
    var layout: GarageLayout
        get() = look(KEY_LAYOUT)?.let(GarageLayout::fromJson) ?: GarageLayout()
        set(value) {
            if (value != layout) countUp(GarageCounter.GARAGE_CHANGES)
            saveLook(KEY_LAYOUT, value.toJson())
        }

    /** How this driver's Garage cards look. */
    var carCardStyle: CarCardStyle
        get() = look(KEY_CAR_CARD)?.let(CarCardStyle::fromJson) ?: CarCardStyle()
        set(value) {
            if (value != carCardStyle) countUp(GarageCounter.GARAGE_CHANGES)
            saveLook(KEY_CAR_CARD, value.toJson())
        }

    /** How the drive cards this driver shares look. */
    var driveCardLook: DriveCardLook
        get() = look(KEY_DRIVE_CARD)?.let(DriveCardLook::fromJson) ?: DriveCardLook()
        set(value) = saveLook(KEY_DRIVE_CARD, value.toJson())

    /** How the cards for a whole month look: like the drive cards, until the driver changes them. */
    var monthCardLook: DriveCardLook
        get() = look(KEY_MONTH_CARD)?.let(DriveCardLook::fromJson) ?: driveCardLook
        set(value) = saveLook(KEY_MONTH_CARD, value.toJson())

    /** The looks the driver has changed, for the Drive backup. */
    fun looksJson(): JSONObject = JSONObject().also { all ->
        LOOK_KEYS.forEach { key -> look(key)?.let { all.put(key, it) } }
    }

    /** Brings back looks from a backup, except those already changed on this phone. */
    fun restoreLooks(json: JSONObject?) {
        LOOK_KEYS.forEach { key ->
            val saved = json?.optJSONObject(key)
            if (saved != null && look(key) == null) saveLook(key, saved)
        }
    }

    private fun look(key: String): JSONObject? = prefs.getString(key, null)?.let {
        try {
            JSONObject(it)
        } catch (_: JSONException) {
            null
        }
    }

    private fun saveLook(key: String, value: JSONObject) {
        prefs.edit().putString(key, value.toString()).apply()
    }

    /** The social media handle on the cards this driver shares, or null. Only what they typed in. */
    var social: SocialHandle?
        get() = SocialPlatform.fromKey(prefs.getString(KEY_SOCIAL_PLATFORM, null))
            ?.let { SocialHandle.read(it, prefs.getString(KEY_SOCIAL_HANDLE, null).orEmpty()) }
        set(value) {
            prefs.edit()
                .putString(KEY_SOCIAL_PLATFORM, value?.platform?.name)
                .putString(KEY_SOCIAL_HANDLE, value?.handle)
                .apply()
        }

    /** The cars whose real photo their owner lets friends have. Never on by itself: a photo can show a license plate. */
    var sharedPhotoCars: Set<String>
        get() = prefs.getStringSet(KEY_SHARED_PHOTOS, null)?.toSet().orEmpty()
        set(value) {
            prefs.edit().putStringSet(KEY_SHARED_PHOTOS, value).apply()
        }

    /** Own pictures already in the Drive backup, as "folder id/car id", so each is sent once. */
    var backedUpArt: Set<String>
        get() = prefs.getStringSet(KEY_BACKED_UP_ART, null)?.toSet().orEmpty()
        set(value) {
            prefs.edit().putStringSet(KEY_BACKED_UP_ART, value).apply()
        }

    companion object {
        const val PREFS_NAME = "kudari_garage"
        private const val KEY_DRIVER_NAME = "driver_name"
        private const val KEY_OWN_SCENE = "own_scene"
        private const val KEY_LAYOUT = "garage_layout"
        private const val KEY_CAR_CARD = "car_card"
        private const val KEY_DRIVE_CARD = "drive_card"
        private const val KEY_MONTH_CARD = "month_card"
        private val LOOK_KEYS = listOf(KEY_LAYOUT, KEY_CAR_CARD, KEY_DRIVE_CARD, KEY_MONTH_CARD)
        private const val KEY_SOCIAL_PLATFORM = "social_platform"
        private const val KEY_SOCIAL_HANDLE = "social_handle"
        private const val KEY_ACTIVE_CAR = "active_car_id"
        private const val KEY_MARKER_MODE = "map_marker_mode"
        private const val KEY_ACHIEVEMENT = "achievement_"
        private const val KEY_COUNT = "count_"
        private const val KEY_SHARED_PHOTOS = "shared_photo_cars"
        private const val KEY_BACKED_UP_ART = "backed_up_art"

        /**
         * A newly added car becomes the car being driven, and the map marker switches to it, so
         * it shows up on the map straight away. The rally arrow stays one tap away.
         */
        const val NEW_CAR_BECOMES_MARKER = true
    }
}
