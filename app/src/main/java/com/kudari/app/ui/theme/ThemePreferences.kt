package com.kudari.app.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import com.kudari.app.data.preferencesMovedFrom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class AppThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System");

    companion object {
        fun fromKey(raw: String?): AppThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

/** Where the app's color palette comes from. */
enum class ThemeColorSource(val label: String) {
    /** Kudari's built-in rally orange on zinc. */
    KUDARI("Kudari"),
    /** Android 12+ system colors taken from the phone's current wallpaper. */
    MATERIAL_YOU("Material You"),
    /** Dominant colors pulled from a photo the user picks. */
    PHOTO("From photo"),
    /** Colors the user picks by hand. */
    CUSTOM("Custom");

    companion object {
        fun fromKey(raw: String?): ThemeColorSource? = entries.firstOrNull { it.name == raw }
    }
}

data class AppThemeSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val colorSource: ThemeColorSource = ThemeColorSource.KUDARI,
    /** Seeds chosen from the last uploaded photo, or null if no photo has been used yet. */
    val photoSeeds: SeedPalette? = null,
    /** Every distinct color extracted from the last uploaded photo, so roles can be swapped. */
    val photoColors: List<Int> = emptyList(),
    val customSeeds: SeedPalette = SeedPalette.KudariDefault,
    /** Rally (default) or the original Minimal look. */
    val uiStyle: AppUiStyle = AppUiStyle.RALLY,
    /** False until the first-launch setup (look and colors) has been finished. */
    val setupDone: Boolean = true
) {
    val useDynamicColor: Boolean get() = colorSource == ThemeColorSource.MATERIAL_YOU

    /** The seed palette the theme should be generated from, or null for Kudari / Material You. */
    val activeSeeds: SeedPalette?
        get() = when (colorSource) {
            ThemeColorSource.PHOTO -> photoSeeds
            ThemeColorSource.CUSTOM -> customSeeds
            else -> null
        }
}

class ThemePreferencesStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.preferencesMovedFrom(LEGACY_PREFS_NAME, PREFS_NAME)

    private val _settings = MutableStateFlow(loadInitial())
    val settings: StateFlow<AppThemeSettings> = _settings.asStateFlow()

    private fun loadInitial(): AppThemeSettings {
        val mode = AppThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name))
        val storedSource = ThemeColorSource.fromKey(prefs.getString(KEY_COLOR_SOURCE, null))
        // Older builds only stored a Material You on/off flag.
        val legacyDynamic = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        var source = storedSource
            ?: if (legacyDynamic) ThemeColorSource.MATERIAL_YOU else ThemeColorSource.KUDARI
        if (source == ThemeColorSource.MATERIAL_YOU && !dynamicColorSupported) {
            source = ThemeColorSource.KUDARI
        }
        val photoSeeds = SeedPalette.decode(prefs.getString(KEY_PHOTO_SEEDS, null))
        if (source == ThemeColorSource.PHOTO && photoSeeds == null) source = ThemeColorSource.KUDARI
        val photoColors = prefs.getString(KEY_PHOTO_COLORS, null)
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            .orEmpty()
        val customSeeds = SeedPalette.decode(prefs.getString(KEY_CUSTOM_SEEDS, null))
            ?: SeedPalette.KudariDefault
        return AppThemeSettings(
            themeMode = mode,
            colorSource = source,
            photoSeeds = photoSeeds,
            photoColors = photoColors,
            customSeeds = customSeeds,
            uiStyle = AppUiStyle.fromKey(prefs.getString(KEY_UI_STYLE, null)),
            setupDone = prefs.getBoolean(KEY_SETUP_DONE, false) || !isFreshInstall()
        )
    }

    /**
     * Only a fresh install gets the first-launch setup. An update keeps whatever the user already
     * chose: either they've changed a theme setting before, or the app has been updated since it
     * was installed.
     */
    private fun isFreshInstall(): Boolean {
        if (prefs.contains(KEY_UI_STYLE) || prefs.contains(KEY_COLOR_SOURCE) || prefs.contains(KEY_THEME_MODE)) {
            return false
        }
        return try {
            @Suppress("DEPRECATION")
            val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        } catch (e: Exception) {
            false
        }
    }

    /** Saves the first-launch choices and marks setup as done. */
    fun completeSetup(uiStyle: AppUiStyle, colorSource: ThemeColorSource) {
        setUiStyle(uiStyle)
        setColorSource(colorSource)
        prefs.edit().putBoolean(KEY_SETUP_DONE, true).apply()
        _settings.update { it.copy(setupDone = true) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _settings.update { it.copy(themeMode = mode) }
    }

    fun setUiStyle(style: AppUiStyle) {
        prefs.edit().putString(KEY_UI_STYLE, style.name).apply()
        _settings.update { it.copy(uiStyle = style) }
    }

    /** Kept for the existing Material You switch: on picks Material You, off goes back to Kudari. */
    fun setUseDynamicColor(enabled: Boolean) {
        setColorSource(if (enabled) ThemeColorSource.MATERIAL_YOU else ThemeColorSource.KUDARI)
    }

    fun setColorSource(source: ThemeColorSource) {
        val resolved = when {
            source == ThemeColorSource.MATERIAL_YOU && !dynamicColorSupported -> ThemeColorSource.KUDARI
            source == ThemeColorSource.PHOTO && _settings.value.photoSeeds == null -> return
            else -> source
        }
        prefs.edit()
            .putString(KEY_COLOR_SOURCE, resolved.name)
            .putBoolean(KEY_DYNAMIC_COLOR, resolved == ThemeColorSource.MATERIAL_YOU)
            .apply()
        _settings.update { it.copy(colorSource = resolved) }
    }

    /** Stores colors extracted from a newly picked photo and switches the theme to use them. */
    fun applyPhotoColors(colors: List<Int>) {
        val seeds = SeedPalette.fromExtracted(colors) ?: return
        prefs.edit()
            .putString(KEY_PHOTO_COLORS, colors.joinToString(","))
            .putString(KEY_PHOTO_SEEDS, seeds.encode())
            .putString(KEY_COLOR_SOURCE, ThemeColorSource.PHOTO.name)
            .putBoolean(KEY_DYNAMIC_COLOR, false)
            .apply()
        _settings.update {
            it.copy(colorSource = ThemeColorSource.PHOTO, photoSeeds = seeds, photoColors = colors)
        }
    }

    fun setPhotoSeeds(seeds: SeedPalette) {
        prefs.edit().putString(KEY_PHOTO_SEEDS, seeds.encode()).apply()
        _settings.update { it.copy(photoSeeds = seeds) }
    }

    fun setCustomSeeds(seeds: SeedPalette) {
        prefs.edit()
            .putString(KEY_CUSTOM_SEEDS, seeds.encode())
            .putString(KEY_COLOR_SOURCE, ThemeColorSource.CUSTOM.name)
            .putBoolean(KEY_DYNAMIC_COLOR, false)
            .apply()
        _settings.update { it.copy(customSeeds = seeds, colorSource = ThemeColorSource.CUSTOM) }
    }

    /** The look and colors as they are kept in the driver's Google Drive backup. */
    fun backupJson(): JSONObject {
        val s = _settings.value
        return JSONObject()
            .put(KEY_THEME_MODE, s.themeMode.name)
            .put(KEY_UI_STYLE, s.uiStyle.name)
            .put(KEY_COLOR_SOURCE, s.colorSource.name)
            .put(KEY_CUSTOM_SEEDS, s.customSeeds.encode())
            .also { json ->
                s.photoSeeds?.let { json.put(KEY_PHOTO_SEEDS, it.encode()) }
                if (s.photoColors.isNotEmpty()) json.put(KEY_PHOTO_COLORS, s.photoColors.joinToString(","))
            }
    }

    /**
     * Brings back the look and colors from a backup. Anything missing, as in backups made before
     * they were included, keeps its current value.
     */
    fun restore(backup: JSONObject?) {
        if (backup == null) return
        val saved = BACKED_UP_KEYS.filter { backup.has(it) }
        if (saved.isEmpty()) return
        val edit = prefs.edit()
        saved.forEach { edit.putString(it, backup.optString(it)) }
        edit.apply()
        // Read back the same way as on launch, which also covers a phone without Material You.
        _settings.value = loadInitial()
    }

    companion object {
        val dynamicColorSupported: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        private const val PREFS_NAME = "kudari_theme_prefs"
        // Pre-rename file name; settings saved there are moved to PREFS_NAME on first open.
        private const val LEGACY_PREFS_NAME = "drivepulse_theme_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "use_dynamic_color"
        private const val KEY_COLOR_SOURCE = "color_source"
        private const val KEY_PHOTO_SEEDS = "photo_seeds"
        private const val KEY_PHOTO_COLORS = "photo_colors"
        private const val KEY_CUSTOM_SEEDS = "custom_seeds"
        private const val KEY_UI_STYLE = "ui_style"
        private const val KEY_SETUP_DONE = "first_run_setup_done"
        private val BACKED_UP_KEYS = listOf(
            KEY_THEME_MODE, KEY_UI_STYLE, KEY_COLOR_SOURCE, KEY_PHOTO_SEEDS, KEY_PHOTO_COLORS, KEY_CUSTOM_SEEDS
        )
    }
}

/** Gives screens access to the theme store without threading callbacks through every layer. */
val LocalThemePreferencesStore = staticCompositionLocalOf<ThemePreferencesStore?> { null }
