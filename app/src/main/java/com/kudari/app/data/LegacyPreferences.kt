package com.kudari.app.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Opens [name], first moving over any settings saved under [legacyName] (the file name the app
 * used while it was called DrivePulse). The old file is deleted only after the copy is written,
 * so a failed copy leaves it in place and the move is tried again next time.
 */
@Suppress("UNCHECKED_CAST")
fun Context.preferencesMovedFrom(legacyName: String, name: String): SharedPreferences {
    val prefs = getSharedPreferences(name, Context.MODE_PRIVATE)
    val legacy = getSharedPreferences(legacyName, Context.MODE_PRIVATE)
    val old = legacy.all
    if (old.isEmpty()) return prefs
    if (prefs.all.isEmpty()) {
        val editor = prefs.edit()
        for ((key, value) in old) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value as Set<String>)
            }
        }
        if (!editor.commit()) return prefs
    }
    legacy.edit().clear().commit()
    deleteSharedPreferences(legacyName)
    return prefs
}
