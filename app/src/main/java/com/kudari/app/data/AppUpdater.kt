package com.kudari.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.kudari.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A newer Kudari build published as a GitHub release. */
data class AvailableUpdate(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val apkSizeBytes: Long
)

/**
 * The built-in updater for sideloaded installs. It reads the latest GitHub release of this
 * repository, downloads its APK and hands it to Android's package installer. Android only installs
 * it over the current app when both are signed with the same key, which CI guarantees.
 * Installs from Google Play never use it: Play updates those itself.
 */
class AppUpdater(context: Context) {
    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** False for Play installs, where updates come from the Play Store. */
    fun isEnabled(): Boolean = !installedFromPlay(appContext)

    /** The latest release if it is newer than this build, or null when up to date. */
    suspend fun checkForUpdate(): Result<AvailableUpdate?> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Kudari-Android/${BuildConfig.VERSION_NAME}")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    throw IOException("No published releases can be read yet.")
                }
                if (!response.isSuccessful) throw IOException("Update check failed (HTTP ${response.code}).")
                val release = parseLatestRelease(response.body.string())
                    ?: throw IOException("The latest release has no APK.")
                Result.success(release.takeIf { isNewer(it.versionCode, BuildConfig.VERSION_CODE) })
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Update check failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Published releases, newest first, with their notes split into features and fixes. Used for the
     * update pop-up (everything since the installed build), "What's new" and Settings > Past updates.
     */
    suspend fun fetchReleaseHistory(): Result<List<ReleaseEntry>> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Kudari-Android/${BuildConfig.VERSION_NAME}")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Couldn't load release notes (HTTP ${response.code}).")
                Result.success(ReleaseHistory.parse(response.body.string()))
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Release history failed: ${e.message}")
            Result.failure(e)
        }
    }

    /** The update's APK if an earlier start already downloaded all of it, so it installs at once. */
    fun downloadedApk(update: AvailableUpdate): File? {
        val file = File(File(appContext.cacheDir, UPDATE_DIR), apkFileName(update))
        if (!file.isFile) return null
        return file.takeIf { update.apkSizeBytes <= 0 || it.length() == update.apkSizeBytes }
    }

    /**
     * True on Wi-Fi or another unmetered network. The pop-up only downloads an update by itself
     * there, so a 70 MB APK never eats mobile data without a tap.
     */
    fun onUnmeteredNetwork(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        return runCatching {
            cm.activeNetwork != null && !cm.isActiveNetworkMetered
        }.getOrDefault(false)
    }

    /** True when this install replaced an older one (not a fresh install). */
    fun wasUpdatedSinceInstall(): Boolean = runCatching {
        @Suppress("DEPRECATION")
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        info.lastUpdateTime > info.firstInstallTime
    }.getOrDefault(false)

    /** The newest build whose "What's new" the driver has seen; 0 before this feature ran. */
    fun lastSeenWhatsNew(): Int = prefs().getInt(KEY_WHATS_NEW_SEEN, 0)

    fun markWhatsNewSeen(versionCode: Int) {
        prefs().edit().putInt(KEY_WHATS_NEW_SEEN, versionCode).apply()
    }

    /** Downloads the update's APK into the app's cache; [onProgress] gets 0..1. */
    suspend fun download(update: AvailableUpdate, onProgress: (Float) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            val dir = File(appContext.cacheDir, UPDATE_DIR).apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val target = File(dir, apkFileName(update))
            try {
                val request = Request.Builder()
                    .url(update.apkUrl)
                    .header("User-Agent", "Kudari-Android/${BuildConfig.VERSION_NAME}")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Download failed (HTTP ${response.code}).")
                    val body = response.body
                    val total = body.contentLength().takeIf { it > 0 } ?: update.apkSizeBytes
                    body.byteStream().use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                done += n
                                if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (update.apkSizeBytes > 0 && target.length() != update.apkSizeBytes) {
                    throw IOException("The download was incomplete. Try again.")
                }
                Result.success(target)
            } catch (e: Exception) {
                target.delete()
                e.rethrowIfCancellation()
                Log.w(TAG, "Update download failed: ${e.message}")
                Result.failure(e)
            }
        }

    /**
     * Opens Android's installer for [apk]. If Kudari may not install apps yet, opens the setting
     * that allows it instead and returns false, so the driver can tap Install again afterwards.
     */
    fun launchInstaller(apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { appContext.startActivity(settings) }
            return false
        }
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.updates", apk)
        val install = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            appContext.startActivity(install)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No package installer: ${e.message}")
            false
        }
    }

    /** Remembers that the driver chose "Later" for this version, so the prompt doesn't nag. */
    fun dismissPrompt(versionCode: Int) {
        prefs().edit().putInt(KEY_DISMISSED, versionCode).apply()
    }

    fun wasPromptDismissed(versionCode: Int): Boolean = prefs().getInt(KEY_DISMISSED, 0) >= versionCode

    /**
     * Automatic updates: the start-up pop-up downloads the update on Wi-Fi, so it is one Install tap
     * away, and a daily notification says when one is out. Off by default; while off, the pop-up still
     * shows a new version but downloads nothing until the driver taps Download.
     */
    fun autoChecksEnabled(): Boolean = prefs().getBoolean(KEY_AUTO, false)

    fun setAutoChecksEnabled(enabled: Boolean) {
        prefs().edit().putBoolean(KEY_AUTO, enabled).apply()
        if (enabled) UpdateCheckWorker.schedule(appContext) else UpdateCheckWorker.cancel(appContext)
    }

    /** The last version the daily check posted a notification for. */
    fun lastNotifiedVersion(): Int = prefs().getInt(KEY_NOTIFIED, 0)

    fun markNotified(versionCode: Int) {
        prefs().edit().putInt(KEY_NOTIFIED, versionCode).apply()
    }

    private fun apkFileName(update: AvailableUpdate) = "Kudari-${update.versionName}.apk"

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "AppUpdater"
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/RoushShelby/Kudari/releases/latest"
        const val RELEASES_URL = "https://api.github.com/repos/RoushShelby/Kudari/releases?per_page=30"
        private const val UPDATE_DIR = "updates"
        private const val APK_MIME = "application/vnd.android.package-archive"
        private const val PREFS = "kudari_updates"
        private const val KEY_DISMISSED = "dismissed_version_code"
        private const val KEY_NOTIFIED = "notified_version_code"
        private const val KEY_AUTO = "auto_update_checks"
        private const val KEY_WHATS_NEW_SEEN = "whats_new_seen_version_code"
        private const val PLAY_STORE = "com.android.vending"

        /** Release tags are v1.5.<CI run number>; the run number is the app's versionCode. */
        fun versionCodeFromTag(tag: String): Int? =
            Regex("""^v?\d+\.\d+\.(\d+)$""").find(tag.trim())?.groupValues?.get(1)?.toIntOrNull()

        /** The version people see: from the release's name ("Kudari v1.5.0, ..."), or else its tag. */
        fun versionNameOf(release: JSONObject): String =
            Regex("""\bv(\d+\.\d+\.\d+)\b""").find(release.optString("name"))?.groupValues?.get(1)
                ?: release.optString("tag_name").removePrefix("v")

        fun isNewer(candidate: Int, installed: Int): Boolean = candidate > installed

        /** Reads GitHub's "latest release" JSON. Null when it has no usable tag or APK. */
        fun parseLatestRelease(json: String): AvailableUpdate? {
            val root = JSONObject(json)
            if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
            val tag = root.optString("tag_name")
            val code = versionCodeFromTag(tag) ?: return null
            val assets = root.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                    val notes = root.optString("body").takeUnless { root.isNull("body") }.orEmpty().trim()
                    return AvailableUpdate(
                        versionCode = code,
                        versionName = versionNameOf(root),
                        notes = notes,
                        apkUrl = url,
                        apkSizeBytes = asset.optLong("size", 0L)
                    )
                }
            }
            return null
        }

        fun installedFromPlay(context: Context): Boolean {
            val pm = context.packageManager
            val installer = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pm.getInstallSourceInfo(context.packageName).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstallerPackageName(context.packageName)
                }
            } catch (e: Exception) {
                null
            }
            return installer == PLAY_STORE
        }
    }
}
