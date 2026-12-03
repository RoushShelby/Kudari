package com.example.ui.theme

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AppThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System");

    companion object {
        fun fromKey(raw: String?): AppThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

data class AppThemeSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val useDynamicColor: Boolean = false
)

class ThemePreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadInitial())
    val settings: StateFlow<AppThemeSettings> = _settings.asStateFlow()

    private fun loadInitial(): AppThemeSettings {
        val mode = AppThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name))
        val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val dynamic = dynamicSupported && prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        return AppThemeSettings(
            themeMode = mode,
            useDynamicColor = dynamic
        )
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _settings.update { it.copy(themeMode = mode) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        val allowed = enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, allowed).apply()
        _settings.update { it.copy(useDynamicColor = allowed) }
    }

    private companion object {
        const val PREFS_NAME = "drivepulse_theme_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DYNAMIC_COLOR = "use_dynamic_color"
    }
}
