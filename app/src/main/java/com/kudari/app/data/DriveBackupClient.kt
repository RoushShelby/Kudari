package com.kudari.app.data

import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** A folder in the driver's Google Drive. [id] "root" is the top of My Drive. */
data class DriveFolder(val id: String, val name: String)

/** A file that Kudari made in the driver's Google Drive. */
data class DriveFile(val id: String, val name: String)

/** Thrown when Google needs the driver to (re)grant Drive access in a consent screen. */
class DriveConsentRequiredException(val pendingIntent: PendingIntent?) :
    IOException("Google Drive access needs to be granted again. Open Settings and sign in.")

class DriveApiException(val code: Int, message: String) : IOException(message)

/**
 * Minimal Google Drive v3 REST client. Access tokens come from Google Identity Services'
 * AuthorizationClient, so no Firebase or google-services.json is involved.
 */
open class DriveBackupClient(
    context: Context,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val appContext = context.applicationContext

    /** Asks for a Drive token without UI. Throws [DriveConsentRequiredException] if UI is needed. */
    open suspend fun requireAccessToken(): String {
        val result = Identity.getAuthorizationClient(appContext).authorize(authorizationRequest()).await()
        if (result.hasResolution()) throw DriveConsentRequiredException(result.pendingIntent)
        return result.accessToken ?: throw DriveConsentRequiredException(null)
    }

    suspend fun fetchAccount(accessToken: String): GoogleDriveAccount = withContext(Dispatchers.IO) {
        val json = execute(
            Request.Builder()
                .url("$API/about?fields=user(displayName,emailAddress,photoLink,permissionId)")
                .bearer(accessToken)
                .build()
        ).let(::JSONObject)
        val user = json.optJSONObject("user") ?: JSONObject()
        val email = user.optString("emailAddress")
        GoogleDriveAccount(
            id = user.optString("permissionId").ifBlank { email },
            email = email,
            displayName = user.optString("displayName").ifBlank { email },
            photoUrl = user.optString("photoLink").takeIf { it.isNotBlank() }
        )
    }

    suspend fun listFolders(accessToken: String, parentId: String): List<DriveFolder> = withContext(Dispatchers.IO) {
        val folders = mutableListOf<DriveFolder>()
        var pageToken: String? = null
        do {
            val q = "'${escape(parentId)}' in parents and mimeType = '$FOLDER_MIME' and trashed = false"
            val url = buildString {
                append("$API/files?pageSize=200&orderBy=name&fields=nextPageToken,files(id,name)")
                append("&q=").append(URLEncoder.encode(q, "UTF-8"))
                if (pageToken != null) append("&pageToken=").append(URLEncoder.encode(pageToken, "UTF-8"))
            }
            val json = JSONObject(execute(Request.Builder().url(url).bearer(accessToken).build()))
            val files = json.optJSONArray("files")
            if (files != null) {
                for (i in 0 until files.length()) {
                    val f = files.getJSONObject(i)
                    folders += DriveFolder(f.getString("id"), f.optString("name"))
                }
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (pageToken != null && folders.size < 2000)
        folders
    }

    suspend fun createFolder(accessToken: String, name: String, parentId: String): DriveFolder = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("name", name)
            .put("mimeType", FOLDER_MIME)
            .put("parents", org.json.JSONArray().put(parentId))
            .toString()
            .toRequestBody(JSON_MEDIA)
        val json = JSONObject(
            execute(Request.Builder().url("$API/files?fields=id,name").bearer(accessToken).post(body).build())
        )
        DriveFolder(json.getString("id"), json.optString("name", name))
    }

    /** Confirms the folder still exists and is not trashed. */
    suspend fun folderExists(accessToken: String, folderId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject(
                execute(Request.Builder().url("$API/files/${folderId}?fields=id,trashed").bearer(accessToken).build())
            )
            !json.optBoolean("trashed", false)
        } catch (e: DriveApiException) {
            if (e.code == 404) false else throw e
        }
    }

    open suspend fun findFileId(accessToken: String, folderId: String, fileName: String): String? = withContext(Dispatchers.IO) {
        val q = "'${escape(folderId)}' in parents and name = '${escape(fileName)}' and trashed = false"
        val url = "$API/files?pageSize=1&orderBy=modifiedTime desc&fields=files(id)&q=" + URLEncoder.encode(q, "UTF-8")
        val files = JSONObject(execute(Request.Builder().url(url).bearer(accessToken).build())).optJSONArray("files")
        if (files != null && files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    /** Every file Kudari made in [folderId], the last changed first. */
    open suspend fun listFiles(accessToken: String, folderId: String): List<DriveFile> = withContext(Dispatchers.IO) {
        val q = "'${escape(folderId)}' in parents and mimeType != '$FOLDER_MIME' and trashed = false"
        val found = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val url = buildString {
                append("$API/files?pageSize=1000&orderBy=modifiedTime%20desc&fields=nextPageToken,files(id,name)")
                append("&q=").append(URLEncoder.encode(q, "UTF-8"))
                if (pageToken != null) append("&pageToken=").append(URLEncoder.encode(pageToken, "UTF-8"))
            }
            val json = JSONObject(execute(Request.Builder().url(url).bearer(accessToken).build()))
            val files = json.optJSONArray("files")
            if (files != null) {
                for (i in 0 until files.length()) {
                    val f = files.getJSONObject(i)
                    found += DriveFile(f.getString("id"), f.optString("name"))
                }
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (pageToken != null)
        found
    }

    /** Moves a file to the trash, where Google keeps it for 30 days. */
    open suspend fun trashFile(accessToken: String, fileId: String): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("trashed", true).toString().toRequestBody(JSON_MEDIA)
        execute(Request.Builder().url("$API/files/$fileId?fields=id").bearer(accessToken).patch(body).build())
        Unit
    }

    open suspend fun downloadText(accessToken: String, fileId: String): String = withContext(Dispatchers.IO) {
        execute(Request.Builder().url("$API/files/$fileId?alt=media").bearer(accessToken).build())
    }

    /** Creates or overwrites [fileName] inside [folderId] with [content]. Returns the file id. */
    open suspend fun uploadJson(
        accessToken: String,
        folderId: String,
        fileName: String,
        content: String,
        existingFileId: String? = null
    ): String = withContext(Dispatchers.IO) {
        val media = content.toRequestBody(JSON_MEDIA)
        val fileId = existingFileId ?: findFileId(accessToken, folderId, fileName)
        if (fileId != null) {
            try {
                val json = JSONObject(
                    execute(
                        Request.Builder()
                            .url("$UPLOAD/files/$fileId?uploadType=media&fields=id")
                            .bearer(accessToken)
                            .patch(media)
                            .build()
                    )
                )
                return@withContext json.getString("id")
            } catch (e: DriveApiException) {
                if (e.code != 404) throw e
                // The file was deleted from Drive; fall through and create a fresh one.
            }
        }
        createJson(accessToken, folderId, fileName, content)
    }

    /** Creates a new file. Nothing that is already there is changed. Returns the file id. */
    open suspend fun createJson(
        accessToken: String,
        folderId: String,
        fileName: String,
        content: String
    ): String = withContext(Dispatchers.IO) {
        val metadata = JSONObject()
            .put("name", fileName)
            .put("mimeType", "application/json")
            .put("parents", org.json.JSONArray().put(folderId))
            .toString()
            .toRequestBody(JSON_MEDIA)
        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata)
            .addPart(content.toRequestBody(JSON_MEDIA))
            .build()
        val json = JSONObject(
            execute(
                Request.Builder()
                    .url("$UPLOAD/files?uploadType=multipart&fields=id")
                    .bearer(accessToken)
                    .post(multipart)
                    .build()
            )
        )
        json.getString("id")
    }

    private fun execute(request: Request): String {
        http.newCall(request).execute().use { response: Response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    JSONObject(body).getJSONObject("error").getString("message")
                }.getOrNull() ?: "HTTP ${response.code}"
                if (response.code == 401) throw DriveConsentRequiredException(null)
                throw DriveApiException(response.code, "Google Drive: $message")
            }
            return body
        }
    }

    private fun Request.Builder.bearer(token: String) = header("Authorization", "Bearer $token")

    private fun escape(value: String) = value.replace("\\", "\\\\").replace("'", "\\'")

    companion object {
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val ROOT_FOLDER_ID = "root"
        const val BACKUP_FILE_NAME = "kudari_backup.json"

        /**
         * drive.file only lets Kudari see files and folders it created itself. It is a
         * non-sensitive scope, so the app can be published (no test-user list, no 7-day expiry)
         * without Google verification. The driver names a backup folder in the app and can move
         * it anywhere in Drive afterwards; Kudari keeps access to it by id.
         */
        const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"

        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private val JSON_MEDIA = "application/json; charset=UTF-8".toMediaType()

        fun authorizationRequest(): AuthorizationRequest = AuthorizationRequest.builder()
            .setRequestedScopes(
listOf(Scope(DRIVE_SCOPE))
            )
            .build()

        fun tokenFrom(result: AuthorizationResult): String? = result.accessToken
    }
}
