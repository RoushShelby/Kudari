package com.kudari.app.data

import android.content.Context
import java.io.IOException

/** A Google Drive folder in memory, on a connection that can drop. A file's id is its name. */
internal class FakeBackupDrive(
    private val context: Context,
    val files: MutableMap<String, String> = linkedMapOf()
) : DriveBackupClient(context) {
    /** Reading this file fails. */
    var failOn: String? = null

    /** The connection drops at this request (1 is the next one) and stays gone. */
    var dropAt = Int.MAX_VALUE

    /** With a dropped connection: whether Drive still got the last request, and only the answer was lost. */
    var lastOneArrives = false

    val read = mutableListOf<String>()
    val written = mutableListOf<String>()
    val trashed = mutableListOf<String>()
    private var requests = 0

    /** Whether the backup got as far as request [step]. */
    fun requestsReached(step: Int) = requests >= step

    fun reconnect() {
        dropAt = Int.MAX_VALUE
        requests = 0
    }

    fun forget() {
        read.clear()
        written.clear()
        trashed.clear()
    }

    fun copy() = FakeBackupDrive(context, LinkedHashMap(files))

    private fun <T> request(work: () -> T): T {
        requests++
        if (requests > dropAt || (requests == dropAt && !lastOneArrives)) throw IOException("no signal")
        val answer = work()
        if (requests == dropAt) throw IOException("the answer was lost")
        return answer
    }

    override suspend fun requireAccessToken(): String = "token"

    override suspend fun listFiles(accessToken: String, folderId: String): List<DriveFile> =
        request { files.keys.map { DriveFile(it, it) } }

    override suspend fun findFileId(accessToken: String, folderId: String, fileName: String): String? =
        request { fileName.takeIf { it in files } }

    override suspend fun downloadText(accessToken: String, fileId: String): String = request {
        if (fileId == failOn) throw IOException("connection lost")
        read += fileId
        files.getValue(fileId)
    }

    override suspend fun uploadJson(
        accessToken: String,
        folderId: String,
        fileName: String,
        content: String,
        existingFileId: String?
    ): String = write(fileName, content)

    override suspend fun createJson(accessToken: String, folderId: String, fileName: String, content: String): String {
        check(fileName !in files) { "$fileName is already there" }
        return write(fileName, content)
    }

    private fun write(name: String, content: String): String = request {
        files[name] = content
        written += name
        name
    }

    override suspend fun trashFile(accessToken: String, fileId: String): Unit = request {
        check(files.remove(fileId) != null)
        trashed += fileId
    }
}
