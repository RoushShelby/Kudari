package com.kudari.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdaterTest {

    private fun release(tag: String, assets: String, extra: String = "") = """
        {"tag_name":"$tag","name":"Kudari $tag","body":"Faster map\nFixes","draft":false,"prerelease":false$extra,
         "assets":[$assets]}
    """.trimIndent()

    private val aab = """{"name":"Kudari-1.0.180-play-upload.aab","size":10,"browser_download_url":"https://github.com/x/aab"}"""
    private val apk = """{"name":"Kudari-Ver.1.0.180.apk","size":70026127,"browser_download_url":"https://github.com/RoushShelby/Kudari/releases/download/v1.0.180/Kudari-Ver.1.0.180.apk"}"""

    @Test
    fun `tag maps to the CI run number`() {
        assertEquals(180, AppUpdater.versionCodeFromTag("v1.0.180"))
        assertEquals(7, AppUpdater.versionCodeFromTag("1.0.7"))
        // 1.5 goes on counting up from 1.0, so installed 1.0.x builds see it as an update.
        assertEquals(400, AppUpdater.versionCodeFromTag("v1.5.400"))
        assertTrue(AppUpdater.isNewer(AppUpdater.versionCodeFromTag("v1.5.400")!!, AppUpdater.versionCodeFromTag("v1.0.399")!!))
        assertNull(AppUpdater.versionCodeFromTag("nightly"))
        assertNull(AppUpdater.versionCodeFromTag("v1.0"))
    }

    @Test
    fun `only a higher build counts as newer`() {
        assertTrue(AppUpdater.isNewer(180, 179))
        assertFalse(AppUpdater.isNewer(179, 179))
        assertFalse(AppUpdater.isNewer(178, 179))
    }

    @Test
    fun `release picks the APK, not the Play bundle`() {
        val update = AppUpdater.parseLatestRelease(release("v1.0.180", "$aab,$apk"))!!
        assertEquals(180, update.versionCode)
        assertEquals("1.0.180", update.versionName)
        assertTrue(update.apkUrl.endsWith("Kudari-Ver.1.0.180.apk"))
        assertEquals(70026127L, update.apkSizeBytes)
        assertEquals("Faster map\nFixes", update.notes)
    }

    @Test
    fun `1_5_0 is an update for a 1_0 build and for its own test build`() {
        val json = """{"tag_name":"v1.5.420","name":"Kudari v1.5.0, The Garage Update","body":"","assets":[$apk]}"""
        val update = AppUpdater.parseLatestRelease(json)!!
        assertEquals("1.5.0", update.versionName)
        assertEquals("1.5.0", ReleaseHistory.parse("[$json]").single().versionName)
        assertTrue(AppUpdater.isNewer(update.versionCode, installed = 389)) // 1.0.389
        assertTrue(AppUpdater.isNewer(update.versionCode, installed = 415)) // 1.5.0-test.415
        // Why the tag keeps the build number: a plain v1.5.0 reads as build 0.
        assertFalse(AppUpdater.isNewer(AppUpdater.versionCodeFromTag("v1.5.0")!!, installed = 389))
    }

    @Test
    fun `release without an APK or with a bad tag is ignored`() {
        assertNull(AppUpdater.parseLatestRelease(release("v1.0.180", aab)))
        assertNull(AppUpdater.parseLatestRelease(release("latest", apk)))
    }

    @Test
    fun `missing notes become empty, not the word null`() {
        val json = """{"tag_name":"v1.0.181","body":null,"assets":[$apk]}"""
        assertEquals("", AppUpdater.parseLatestRelease(json)!!.notes)
    }
}
