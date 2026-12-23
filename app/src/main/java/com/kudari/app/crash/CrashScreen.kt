package com.kudari.app.crash

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.TypedValue
import android.widget.ScrollView
import android.widget.TextView
import com.kudari.app.BuildConfig
import kotlin.system.exitProcess

/**
 * TEMPORARY, for finding the Moto E4 crash: shows why Kudari stopped, so the driver can take a photo.
 * Remove before this branch is merged.
 *
 * A provider, because Android starts those before anything else in the app.
 */
class CrashWatcher : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context ?: return true
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { show(app, "On thread ${thread.name}\n" + describe(error)) }
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
        runCatching { showNativeCrash(app) }
        return true
    }

    /** The real cause first, so it fits in one photo. */
    private fun describe(error: Throwable): String =
        generateSequence(error) { it.cause }.take(8).toList().asReversed().joinToString("\n\n") { e ->
            "$e\n" + e.stackTrace.take(22).joinToString("\n") { "  $it" }
        }

    /** A crash inside the map library can't be caught, but it is in the app's own log at the next start. */
    private fun showNativeCrash(app: Context) {
        val log = ProcessBuilder("logcat", "-d", "-v", "threadtime").redirectErrorStream(true).start()
            .inputStream.bufferedReader().readLines()
        val at = log.indexOfLast { "Fatal signal" in it }
        if (at < 0) return
        val prefs = app.getSharedPreferences("crash_watcher", Context.MODE_PRIVATE)
        if (prefs.getString("shown", null) == log[at]) return
        prefs.edit().putString("shown", log[at]).commit()
        show(app, "Inside the map or another native library\n" + log.subList(maxOf(0, at - 40), at + 1).asReversed().joinToString("\n"))
    }

    private fun show(app: Context, text: String) {
        val phone = "Kudari ${BuildConfig.VERSION_NAME}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.HARDWARE}"
        app.startActivity(
            Intent(app, CrashScreen::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(CrashScreen.TEXT, "$phone\n$text".take(20_000))
        )
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/** Runs in its own process, so it stays up when Kudari is gone. */
class CrashScreen : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val report = TextView(this).apply {
            text = buildString {
                append("Kudari stopped. Please send a photo of this screen.\n\n")
                append(intent.getStringExtra(TEXT).orEmpty())
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(android.graphics.Color.BLACK)
            setBackgroundColor(android.graphics.Color.WHITE)
            setTextIsSelectable(true)
            setPadding(pad, pad * 3, pad, pad * 3)
        }
        setContentView(ScrollView(this).apply { addView(report) })
    }

    companion object {
        const val TEXT = "text"
    }
}
