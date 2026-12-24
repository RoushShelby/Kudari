package com.kudari.app.data

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Result of restoring a Google Drive backup. */
data class RestoreOutcome(val restored: Int, val unreadable: Int)

/** A backup's trips split into ones this version can read and raw ones it must keep unchanged. */
data class SnapshotTrips(val readable: List<LocalTripEntity>, val unreadable: List<JSONObject>)

/**
 * Drives found in a Google Drive backup that this version of Kudari could not read (for example,
 * saved by a newer version). They are kept in a small file and written back into every upload, so
 * backing up never deletes a drive just because this phone could not open it.
 */
class UnreadableBackupTrips(private val dir: File) {
    private val file get() = File(dir, FILE_NAME)

    fun load(): List<JSONObject> {
        val f = file
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (e: Exception) {
            Log.w(TAG, "Kept backup drives file unreadable: ${e.message}")
            emptyList()
        }
    }

    fun save(trips: List<JSONObject>) {
        val f = file
        if (trips.isEmpty()) {
            if (f.exists()) f.delete()
            return
        }
        val arr = JSONArray()
        trips.forEach { arr.put(it) }
        // Written aside first, so a full phone or a crash never leaves half a file.
        val tmp = File(dir, "$FILE_NAME.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(f)) {
            tmp.delete()
            throw java.io.IOException("Could not keep drives from the backup")
        }
    }

    companion object {
        private const val TAG = "UnreadableBackupTrips"
        const val FILE_NAME = "drive-backup-unreadable-trips.json"
    }
}
