package com.kudari.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is actually asked of Google Drive. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveBackupClientTest {
    private val asked = mutableListOf<Pair<Request, String>>()
    private var answers = mutableListOf<String>()
    private val client = DriveBackupClient(
        ApplicationProvider.getApplicationContext<Context>(),
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            asked += request to (request.body?.let { body -> Buffer().also(body::writeTo).readUtf8() }.orEmpty())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answers.removeAt(0).toResponseBody("application/json".toMediaType())).build()
        }.build()
    )

    @Test fun listsEveryPageOfFiles() = runTest {
        answers += """{"nextPageToken":"p 2","files":[{"id":"1","name":"kudari_index.json"}]}"""
        answers += """{"files":[{"id":"2","name":"kudari_drive_a_1.json"}]}"""
        assertEquals(
            listOf(DriveFile("1", "kudari_index.json"), DriveFile("2", "kudari_drive_a_1.json")),
            client.listFiles("token", "folder")
        )
        val url = asked[0].first.url
        assertEquals("modifiedTime desc", url.queryParameter("orderBy"))
        assertEquals(
            "'folder' in parents and mimeType != 'application/vnd.google-apps.folder' and trashed = false",
            url.queryParameter("q")
        )
        assertEquals("p 2", asked[1].first.url.queryParameter("pageToken"))
        assertEquals("Bearer token", asked[1].first.header("Authorization"))
    }

    @Test fun aNewDriveIsCreatedWithoutTouchingAnotherFile() = runTest {
        answers += """{"id":"new"}"""
        assertEquals("new", client.createJson("token", "folder", "kudari_drive_a_1.json", """{"id":"a"}"""))
        val (request, body) = asked.single()
        assertEquals("POST", request.method)
        assertEquals("multipart", request.url.queryParameter("uploadType"))
        assertTrue(body, """"name":"kudari_drive_a_1.json"""" in body && """{"id":"a"}""" in body)
    }

    @Test fun oldFilesGoToTheTrashAndAreNotErased() = runTest {
        answers += """{"id":"old"}"""
        client.trashFile("token", "old")
        val (request, body) = asked.single()
        assertEquals("PATCH", request.method)
        assertEquals("/drive/v3/files/old", request.url.encodedPath)
        assertTrue(JSONObject(body).getBoolean("trashed"))
    }
}
