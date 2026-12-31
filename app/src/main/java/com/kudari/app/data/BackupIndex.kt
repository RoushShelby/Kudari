package com.kudari.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

/** Which version of a drive is on the phone, without the drive itself. */
data class TripVersion(val id: String, val updatedAtMs: Long)

/**
 * The list of what belongs to a Google Drive backup, kept in one small file. Each drive has a file
 * of its own, so a backup only uploads what changed.
 *
 * A changed drive gets a new file name and the index is replaced last. Until then the index still
 * names the files of the backup before, which are all still there, so a backup that is cut off
 * anywhere leaves the last complete one as it was.
 *
 * Up to 1.5.0 everything was in one file ([DriveBackupClient.BACKUP_FILE_NAME]). That file is read
 * when there is no index, and it is never changed or removed.
 */
data class BackupIndex(
    /** When this folder got its first index. An older app's file from after this has drives of its own. */
    val startedAtMs: Long,
    val drives: List<Entry>,
    /** The settings, looks, cars and unreadable drives, in the same shape as the old single file. */
    val rest: JSONObject
) {
    data class Entry(val id: String, val file: String)

    fun toJson(): JSONObject {
        val list = JSONArray()
        drives.forEach { list.put(JSONObject().put("id", it.id).put("file", it.file)) }
        return JSONObject(rest.toString())
            .put("version", VERSION)
            .put("startedAtMs", startedAtMs)
            .put("drives", list)
    }

    companion object {
        const val FILE_NAME = "kudari_index.json"
        const val VERSION = 2
        private const val DRIVE_PREFIX = "kudari_drive_"

        /** Throws when the index can't be read, so that it is never replaced by mistake. */
        fun parse(text: String): BackupIndex {
            val json = try {
                JSONObject(text)
            } catch (e: org.json.JSONException) {
                throw IOException("The backup's list of drives can't be read", e)
            }
            if (json.optInt("version") > VERSION) {
                throw IOException("This backup was made by a newer Kudari. Update the app to use it.")
            }
            val list = json.optJSONArray("drives") ?: throw IOException("The backup has no list of drives")
            val drives = (0 until list.length()).map { i ->
                val entry = list.optJSONObject(i)
                val id = entry?.optString("id").orEmpty()
                val file = entry?.optString("file").orEmpty()
                if (id.isBlank() || !isDriveFile(file)) throw IOException("The backup's list of drives is damaged")
                Entry(id, file)
            }
            return BackupIndex(json.optLong("startedAtMs"), drives, json)
        }

        fun isDriveFile(name: String) = name.startsWith(DRIVE_PREFIX) && name.endsWith(".json")

        /** Another name for every version of a drive. */
        fun fileName(trip: TripVersion): String {
            val id = trip.id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,80}")) }
                ?: UUID.nameUUIDFromBytes(trip.id.toByteArray()).toString()
            return "$DRIVE_PREFIX${id}_${trip.updatedAtMs}.json"
        }

        /** Stands in for a drive whose file couldn't be read, so that the next index still names it. */
        fun keepFile(entry: Entry): JSONObject = JSONObject().put("id", entry.id).put(KEPT_FILE, entry.file)

        fun keptFile(kept: JSONObject): Entry? =
            kept.optString(KEPT_FILE).takeIf(::isDriveFile)?.let { Entry(kept.optString("id"), it) }

        private const val KEPT_FILE = "kudariBackupFile"
    }
}
