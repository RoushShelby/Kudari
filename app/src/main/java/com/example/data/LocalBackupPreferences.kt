package com.example.data

import android.content.Context
import com.example.model.DriverPreferences
import com.example.model.MapStyle
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class BackupStorageSettings(
    val cloudBackupEnabled: Boolean = true,
    val continueWithoutSignIn: Boolean = false
)

class LocalBackupPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _backupSettings = MutableStateFlow(loadBackupSettings())
    val backupSettings: StateFlow<BackupStorageSettings> = _backupSettings.asStateFlow()

    private val _localDriverPreferences = MutableStateFlow(loadDriverPreferences())
    val localDriverPreferences: StateFlow<DriverPreferences> = _localDriverPreferences.asStateFlow()

    private fun loadBackupSettings(): BackupStorageSettings = BackupStorageSettings(
        cloudBackupEnabled = prefs.getBoolean(KEY_CLOUD_BACKUP_ENABLED, true),
        continueWithoutSignIn = prefs.getBoolean(KEY_CONTINUE_LOCAL, false)
    )

    private fun loadDriverPreferences(): DriverPreferences = DriverPreferences(
        userId = LOCAL_USER_ID,
        mapStyle = MapStyle.fromKey(prefs.getString(KEY_MAP_STYLE, MapStyle.DAYLIGHT.name)).name,
        lineStyle = RouteLineStyle.fromKey(prefs.getString(KEY_LINE_STYLE, RouteLineStyle.NEON_SOLID.name)).name,
        lineColorKey = RouteLineColor.fromKey(prefs.getString(KEY_LINE_COLOR, RouteLineColor.AMBER.name)).name,
        lineWidthDp = prefs.getFloat(KEY_LINE_WIDTH, 5.5f).toDouble().coerceIn(2.0, 12.0),
        useMetricUnits = prefs.getBoolean(KEY_METRIC_UNITS, false),
        defaultSpeedLimitMph = prefs.getLong(KEY_DEFAULT_LIMIT, 45L).coerceIn(15L, 90L),
        vibrationAlertEnabled = prefs.getBoolean(KEY_VIBRATION, true)
    )

    fun setCloudBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLOUD_BACKUP_ENABLED, enabled).apply()
        _backupSettings.update { it.copy(cloudBackupEnabled = enabled) }
    }

    fun setContinueWithoutSignIn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONTINUE_LOCAL, enabled).apply()
        _backupSettings.update { it.copy(continueWithoutSignIn = enabled) }
    }

    fun saveDriverPreferences(updated: DriverPreferences) {
        val safe = updated.copy(
            mapStyle = MapStyle.fromKey(updated.mapStyle).name,
            lineStyle = RouteLineStyle.fromKey(updated.lineStyle).name,
            lineColorKey = RouteLineColor.fromKey(updated.lineColorKey).name,
            lineWidthDp = updated.lineWidthDp.coerceIn(2.0, 12.0),
            defaultSpeedLimitMph = updated.defaultSpeedLimitMph.coerceIn(15L, 90L)
        )
        prefs.edit()
            .putString(KEY_MAP_STYLE, safe.mapStyle)
            .putString(KEY_LINE_STYLE, safe.lineStyle)
            .putString(KEY_LINE_COLOR, safe.lineColorKey)
            .putFloat(KEY_LINE_WIDTH, safe.lineWidthDp.toFloat())
            .putBoolean(KEY_METRIC_UNITS, safe.useMetricUnits)
            .putLong(KEY_DEFAULT_LIMIT, safe.defaultSpeedLimitMph)
            .putBoolean(KEY_VIBRATION, safe.vibrationAlertEnabled)
            .apply()
        _localDriverPreferences.value = safe
    }

    companion object {
        const val LOCAL_USER_ID = "local_device"
        private const val PREFS_NAME = "drivepulse_storage_prefs"
        private const val KEY_CLOUD_BACKUP_ENABLED = "cloud_backup_enabled"
        private const val KEY_CONTINUE_LOCAL = "continue_without_sign_in"
        private const val KEY_MAP_STYLE = "map_style"
        private const val KEY_LINE_STYLE = "line_style"
        private const val KEY_LINE_COLOR = "line_color"
        private const val KEY_LINE_WIDTH = "line_width_dp"
        private const val KEY_METRIC_UNITS = "use_metric_units"
        private const val KEY_DEFAULT_LIMIT = "default_speed_limit_mph"
        private const val KEY_VIBRATION = "vibration_alert_enabled"
    }
}
