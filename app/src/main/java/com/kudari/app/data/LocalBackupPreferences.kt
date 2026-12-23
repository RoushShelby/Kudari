package com.kudari.app.data

import android.content.Context
import android.net.Uri
import com.kudari.app.model.DriverPreferences
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.navigation.VoiceDirectionStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

enum class ProfileAvatarMode {
    /** Uses the signed-in Google account photo when available, or the default grey rally wheel locally. */
    AUTO,

    /** Uses a custom image selected by the user via the Android Photo Picker. */
    CUSTOM,

    /** Explicitly displays the default grey rally steering wheel icon. */
    RALLY_WHEEL;

    companion object {
        fun fromKey(key: String?): ProfileAvatarMode =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: AUTO
    }
}

data class BackupStorageSettings(
    val cloudBackupEnabled: Boolean = true,
    val continueWithoutSignIn: Boolean = false,
    val showCurrentSpeedWhileDriving: Boolean = true,
    val avatarMode: ProfileAvatarMode = ProfileAvatarMode.AUTO,
    val customAvatarPath: String? = null,
    /** Google Drive folder the driver picked for backups; null until they choose one. */
    val driveFolderId: String? = null,
    /** Human readable path of the picked folder, e.g. "My Drive / Kudari". */
    val driveFolderName: String? = null,
    /** A folder was picked but what it holds hasn't been brought back yet, so it must not be written over. */
    val driveRestorePending: Boolean = false,
    val lastDriveBackupAtMs: Long = 0L,
    /** Opt-in: time custom stages even after going over a posted limit. Off by default. */
    val timeStagesOverLimit: Boolean = false,
    /** Read turn-by-turn directions out loud while following a route. On by default. */
    val voiceDirectionsEnabled: Boolean = true,
    /** What is read out loud: directions and alerts, alerts only, or nothing. */
    val voiceMode: com.kudari.app.navigation.VoiceMode = com.kudari.app.navigation.VoiceMode.DIRECTIONS,
    /** Casual sentences or rally pace notes, independent of the app's look. */
    val voiceDirectionStyle: VoiceDirectionStyle = VoiceDirectionStyle.CASUAL,
    /** Text-to-speech voice picked in Settings > Driving; null uses the phone's default voice. */
    val voiceName: String? = null,
    /** Speech speed, 1.0 is normal. */
    val voiceRate: Float = 1.0f,
    /** Voice pitch, 1.0 is normal. */
    val voicePitch: Float = 1.0f,
    /** Start a drive when the car starts moving and end it after a long stop. On by default. */
    val autoDriveDetection: Boolean = true,
    /** Pause music and podcasts while a direction is read, instead of only lowering them. */
    val pauseMusicForDirections: Boolean = false,
    /** How early spoken directions and pace notes come (Very early, Early, Normal, Late). */
    val calloutTiming: com.kudari.app.navigation.CalloutTiming = com.kudari.app.navigation.CalloutTiming.NORMAL,
    /** Show the speed limit sign (posted limits, and estimates marked EST). On by default. */
    val showSpeedLimits: Boolean = true
)

class LocalBackupPreferencesStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.preferencesMovedFrom(LEGACY_PREFS_NAME, PREFS_NAME)

    init {
        askForRestoreAfterReinstall()
    }

    private val _backupSettings = MutableStateFlow(loadBackupSettings())
    val backupSettings: StateFlow<BackupStorageSettings> = _backupSettings.asStateFlow()

    private val _localDriverPreferences = MutableStateFlow(loadDriverPreferences())
    val localDriverPreferences: StateFlow<DriverPreferences> = _localDriverPreferences.asStateFlow()

    /**
     * After a reinstall, Android's own backup brings these settings back, with the Drive folder in
     * them, but never the drives. The folder then looks ready to use, and the first backup would
     * replace all the drives in it with this phone's empty list. So on the first start of an install
     * without drives, what the folder holds has to come back first.
     */
    private fun askForRestoreAfterReinstall() {
        val marker = File(appContext.noBackupFilesDir, INSTALL_MARKER)
        if (marker.exists()) return
        val hasDrives = listOf(KudariDatabase.DATABASE_NAME, KudariDatabase.LEGACY_DATABASE_NAME)
            .any { appContext.getDatabasePath(it).exists() }
        if (!hasDrives && !prefs.getString(KEY_DRIVE_FOLDER_ID, null).isNullOrBlank() &&
            !prefs.edit().putBoolean(KEY_DRIVE_RESTORE_PENDING, true).commit()
        ) return
        runCatching { marker.createNewFile() }
    }

    private fun loadBackupSettings(): BackupStorageSettings {
        // One-time switch to casual directions: rally pace notes were the old default, and a
        // proper rally voice comes later. Drivers can still pick pace notes in Settings.
        if (!prefs.getBoolean(KEY_CASUAL_VOICE_APPLIED, false)) {
            prefs.edit()
                .putString(KEY_VOICE_STYLE, VoiceDirectionStyle.CASUAL.name)
                .putBoolean(KEY_CASUAL_VOICE_APPLIED, true)
                .apply()
        }
        val rawPath = prefs.getString(KEY_CUSTOM_AVATAR_PATH, null)?.takeIf { path ->
            path.isNotBlank() && File(path).exists()
        }
        val rawMode = ProfileAvatarMode.fromKey(prefs.getString(KEY_AVATAR_MODE, ProfileAvatarMode.AUTO.name))
        val effectiveMode = if (rawMode == ProfileAvatarMode.CUSTOM && rawPath == null) {
            ProfileAvatarMode.AUTO
        } else {
            rawMode
        }
        return BackupStorageSettings(
            cloudBackupEnabled = prefs.getBoolean(KEY_CLOUD_BACKUP_ENABLED, true),
            continueWithoutSignIn = prefs.getBoolean(KEY_CONTINUE_LOCAL, false),
            showCurrentSpeedWhileDriving = prefs.getBoolean(KEY_SHOW_SPEED_WHILE_DRIVING, true),
            avatarMode = effectiveMode,
            customAvatarPath = rawPath,
            driveFolderId = prefs.getString(KEY_DRIVE_FOLDER_ID, null)?.takeIf { it.isNotBlank() },
            driveFolderName = prefs.getString(KEY_DRIVE_FOLDER_NAME, null)?.takeIf { it.isNotBlank() },
            driveRestorePending = prefs.getBoolean(KEY_DRIVE_RESTORE_PENDING, false),
            lastDriveBackupAtMs = prefs.getLong(KEY_LAST_DRIVE_BACKUP, 0L),
            timeStagesOverLimit = prefs.getBoolean(KEY_TIME_STAGES_OVER_LIMIT, false),
            voiceDirectionsEnabled = loadVoiceMode().speaksDirections,
            voiceMode = loadVoiceMode(),
            voiceDirectionStyle = VoiceDirectionStyle.fromKey(prefs.getString(KEY_VOICE_STYLE, null)),
            voiceName = prefs.getString(KEY_VOICE_NAME, null)?.takeIf { it.isNotBlank() },
            voiceRate = prefs.getFloat(KEY_VOICE_RATE, 1.0f).coerceIn(VOICE_TUNE_MIN, VOICE_TUNE_MAX),
            voicePitch = prefs.getFloat(KEY_VOICE_PITCH, 1.0f).coerceIn(VOICE_TUNE_MIN, VOICE_TUNE_MAX),
            autoDriveDetection = prefs.getBoolean(KEY_AUTO_DRIVE, true),
            pauseMusicForDirections = prefs.getBoolean(KEY_PAUSE_MUSIC, false),
            calloutTiming = com.kudari.app.navigation.CalloutTiming.fromKey(prefs.getString(KEY_CALLOUT_TIMING, null)),
            showSpeedLimits = prefs.getBoolean(KEY_SHOW_SPEED_LIMITS, true)
        )
    }

    private fun loadDriverPreferences(): DriverPreferences {
        // One-time switch to the remade navy map so existing installs get the new look.
        if (!prefs.getBoolean(KEY_NAVY_MAP_APPLIED, false)) {
            prefs.edit()
                .putString(KEY_MAP_STYLE, MapStyle.MODERN.name)
                .putBoolean(KEY_NAVY_MAP_APPLIED, true)
                .apply()
        }
        return buildDriverPreferences()
    }

    private fun buildDriverPreferences(): DriverPreferences = DriverPreferences(
        userId = LOCAL_USER_ID,
        mapStyle = MapStyle.fromKey(prefs.getString(KEY_MAP_STYLE, MapStyle.MODERN.name)).name,
        lineStyle = RouteLineStyle.fromKey(prefs.getString(KEY_LINE_STYLE, RouteLineStyle.NEON_SOLID.name)).name,
        lineColorKey = RouteLineColor.fromKey(prefs.getString(KEY_LINE_COLOR, RouteLineColor.AMBER.name)).name,
        lineWidthDp = prefs.getFloat(KEY_LINE_WIDTH, 5.5f).toDouble().coerceIn(2.0, 12.0),
        useMetricUnits = prefs.getBoolean(KEY_METRIC_UNITS, false),
        defaultSpeedLimitMph = prefs.getLong(KEY_DEFAULT_LIMIT, 45L).coerceIn(15L, 90L),
        vibrationAlertEnabled = prefs.getBoolean(KEY_VIBRATION, true),
        avoidTolls = prefs.getBoolean(KEY_AVOID_TOLLS, false)
    )

    fun setCloudBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLOUD_BACKUP_ENABLED, enabled).apply()
        _backupSettings.update { it.copy(cloudBackupEnabled = enabled) }
    }

    fun setDriveFolder(folderId: String?, folderName: String?) {
        prefs.edit()
            .putString(KEY_DRIVE_FOLDER_ID, folderId)
            .putString(KEY_DRIVE_FOLDER_NAME, folderName)
            .putBoolean(KEY_DRIVE_RESTORE_PENDING, folderId != null)
            .apply()
        _backupSettings.update {
            it.copy(driveFolderId = folderId, driveFolderName = folderName, driveRestorePending = folderId != null)
        }
    }

    /** Everything in [folderId] is on this phone now, so backups may replace it. */
    fun setDriveRestored(folderId: String) {
        if (_backupSettings.value.driveFolderId != folderId) return
        prefs.edit().putBoolean(KEY_DRIVE_RESTORE_PENDING, false).apply()
        _backupSettings.update { it.copy(driveRestorePending = false) }
    }

    fun setLastDriveBackupAt(timeMs: Long) {
        prefs.edit().putLong(KEY_LAST_DRIVE_BACKUP, timeMs).apply()
        _backupSettings.update { it.copy(lastDriveBackupAtMs = timeMs) }
    }

    /** Re-reads values another process component (e.g. Android Auto) may have written. */
    fun reloadFromDisk() {
        _backupSettings.value = loadBackupSettings()
    }

    fun setContinueWithoutSignIn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONTINUE_LOCAL, enabled).apply()
        _backupSettings.update { it.copy(continueWithoutSignIn = enabled) }
    }

    fun setTimeStagesOverLimit(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TIME_STAGES_OVER_LIMIT, enabled).apply()
        _backupSettings.update { it.copy(timeStagesOverLimit = enabled) }
    }

    fun setVoiceDirectionsEnabled(enabled: Boolean) {
        setVoiceMode(if (enabled) com.kudari.app.navigation.VoiceMode.DIRECTIONS else com.kudari.app.navigation.VoiceMode.OFF)
    }

    fun setVoiceMode(mode: com.kudari.app.navigation.VoiceMode) {
        prefs.edit()
            .putString(KEY_VOICE_MODE, mode.name)
            .putBoolean(KEY_VOICE_DIRECTIONS, mode.speaksDirections)
            .apply()
        _backupSettings.update { it.copy(voiceMode = mode, voiceDirectionsEnabled = mode.speaksDirections) }
    }

    /** The saved voice mode; older installs only saved directions on or off. */
    private fun loadVoiceMode(): com.kudari.app.navigation.VoiceMode =
        com.kudari.app.navigation.VoiceMode.fromKey(prefs.getString(KEY_VOICE_MODE, null))
            ?: if (prefs.getBoolean(KEY_VOICE_DIRECTIONS, true)) {
                com.kudari.app.navigation.VoiceMode.DIRECTIONS
            } else {
                com.kudari.app.navigation.VoiceMode.OFF
            }

    fun setVoiceDirectionStyle(style: VoiceDirectionStyle) {
        prefs.edit().putString(KEY_VOICE_STYLE, style.name).apply()
        _backupSettings.update { it.copy(voiceDirectionStyle = style) }
    }

    fun setVoiceName(name: String?) {
        prefs.edit().putString(KEY_VOICE_NAME, name).apply()
        _backupSettings.update { it.copy(voiceName = name) }
    }

    fun setVoiceRate(rate: Float) {
        val safe = rate.coerceIn(VOICE_TUNE_MIN, VOICE_TUNE_MAX)
        prefs.edit().putFloat(KEY_VOICE_RATE, safe).apply()
        _backupSettings.update { it.copy(voiceRate = safe) }
    }

    fun setVoicePitch(pitch: Float) {
        val safe = pitch.coerceIn(VOICE_TUNE_MIN, VOICE_TUNE_MAX)
        prefs.edit().putFloat(KEY_VOICE_PITCH, safe).apply()
        _backupSettings.update { it.copy(voicePitch = safe) }
    }

    fun setPauseMusicForDirections(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_MUSIC, enabled).apply()
        _backupSettings.update { it.copy(pauseMusicForDirections = enabled) }
    }

    fun setAutoDriveDetection(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DRIVE, enabled).apply()
        _backupSettings.update { it.copy(autoDriveDetection = enabled) }
    }

    fun setCalloutTiming(timing: com.kudari.app.navigation.CalloutTiming) {
        prefs.edit().putString(KEY_CALLOUT_TIMING, timing.name).apply()
        _backupSettings.update { it.copy(calloutTiming = timing) }
    }

    fun setShowSpeedLimits(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_SPEED_LIMITS, enabled).apply()
        _backupSettings.update { it.copy(showSpeedLimits = enabled) }
    }

    fun setShowCurrentSpeedWhileDriving(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_SPEED_WHILE_DRIVING, enabled).apply()
        _backupSettings.update { it.copy(showCurrentSpeedWhileDriving = enabled) }
    }

    /**
     * Copies a photo selected from the zero-permission Android Photo Picker into app-private
     * internal storage so it persists across restarts without storage permissions.
     */
    fun saveCustomAvatarFromUri(uri: Uri): Boolean {
        return try {
            val previousPath = _backupSettings.value.customAvatarPath
            val destFile = File(appContext.filesDir, "profile_avatar_${System.currentTimeMillis()}.img")
            val copied = appContext.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false

            if (!copied || !destFile.exists() || destFile.length() == 0L) {
                destFile.delete()
                return false
            }

            if (!previousPath.isNullOrBlank() && previousPath != destFile.absolutePath) {
                runCatching { File(previousPath).delete() }
            }

            prefs.edit()
                .putString(KEY_CUSTOM_AVATAR_PATH, destFile.absolutePath)
                .putString(KEY_AVATAR_MODE, ProfileAvatarMode.CUSTOM.name)
                .apply()

            _backupSettings.update {
                it.copy(
                    avatarMode = ProfileAvatarMode.CUSTOM,
                    customAvatarPath = destFile.absolutePath
                )
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun setAvatarMode(mode: ProfileAvatarMode) {
        val currentPath = _backupSettings.value.customAvatarPath
        val resolvedMode = if (mode == ProfileAvatarMode.CUSTOM && currentPath.isNullOrBlank()) {
            ProfileAvatarMode.AUTO
        } else {
            mode
        }
        prefs.edit().putString(KEY_AVATAR_MODE, resolvedMode.name).apply()
        _backupSettings.update { it.copy(avatarMode = resolvedMode) }
    }

    fun clearCustomAvatarAndReset(targetMode: ProfileAvatarMode = ProfileAvatarMode.AUTO) {
        val previousPath = _backupSettings.value.customAvatarPath
        if (!previousPath.isNullOrBlank()) {
            runCatching { File(previousPath).delete() }
        }
        val safeMode = if (targetMode == ProfileAvatarMode.CUSTOM) ProfileAvatarMode.AUTO else targetMode
        prefs.edit()
            .remove(KEY_CUSTOM_AVATAR_PATH)
            .putString(KEY_AVATAR_MODE, safeMode.name)
            .apply()
        _backupSettings.update {
            it.copy(
                avatarMode = safeMode,
                customAvatarPath = null
            )
        }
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
            .putBoolean(KEY_AVOID_TOLLS, safe.avoidTolls)
            .apply()
        _localDriverPreferences.value = safe
    }

    companion object {
        const val LOCAL_USER_ID = "local_device"
        private const val INSTALL_MARKER = "kudari-installed"
        private const val PREFS_NAME = "kudari_storage_prefs"
        // Pre-rename file name; settings saved there are moved to PREFS_NAME on first open.
        private const val LEGACY_PREFS_NAME = "drivepulse_storage_prefs"
        private const val KEY_CLOUD_BACKUP_ENABLED = "cloud_backup_enabled"
        private const val KEY_CONTINUE_LOCAL = "continue_without_sign_in"
        private const val KEY_SHOW_SPEED_WHILE_DRIVING = "show_current_speed_while_driving"
        private const val KEY_AVATAR_MODE = "profile_avatar_mode"
        private const val KEY_CUSTOM_AVATAR_PATH = "custom_avatar_path"
        private const val KEY_MAP_STYLE = "map_style"
        private const val KEY_NAVY_MAP_APPLIED = "navy_map_look_applied"
        private const val KEY_LINE_STYLE = "line_style"
        private const val KEY_LINE_COLOR = "line_color"
        private const val KEY_LINE_WIDTH = "line_width_dp"
        private const val KEY_METRIC_UNITS = "use_metric_units"
        private const val KEY_DEFAULT_LIMIT = "default_speed_limit_mph"
        private const val KEY_VIBRATION = "vibration_alert_enabled"
        private const val KEY_AVOID_TOLLS = "avoid_tolls"
        private const val KEY_DRIVE_FOLDER_ID = "drive_backup_folder_id"
        private const val KEY_DRIVE_FOLDER_NAME = "drive_backup_folder_name"
        private const val KEY_DRIVE_RESTORE_PENDING = "drive_restore_pending"
        private const val KEY_LAST_DRIVE_BACKUP = "drive_last_backup_at_ms"
        private const val KEY_TIME_STAGES_OVER_LIMIT = "time_stages_over_limit"
        private const val KEY_VOICE_DIRECTIONS = "voice_directions_enabled"
        private const val KEY_VOICE_MODE = "voice_mode"
        private const val KEY_VOICE_STYLE = "voice_direction_style"
        private const val KEY_CASUAL_VOICE_APPLIED = "casual_voice_default_applied"
        private const val KEY_VOICE_NAME = "voice_name"
        private const val KEY_VOICE_RATE = "voice_rate"
        private const val KEY_VOICE_PITCH = "voice_pitch"
        private const val KEY_AUTO_DRIVE = "auto_drive_detection"
        private const val KEY_PAUSE_MUSIC = "pause_music_for_directions"
        private const val KEY_CALLOUT_TIMING = "callout_timing"
        private const val KEY_SHOW_SPEED_LIMITS = "show_speed_limits"
        /** Range of the speed and pitch sliders. */
        const val VOICE_TUNE_MIN = 0.5f
        const val VOICE_TUNE_MAX = 2.0f
    }
}
