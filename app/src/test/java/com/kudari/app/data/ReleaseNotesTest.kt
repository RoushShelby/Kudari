package com.kudari.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReleaseNotesTest {

    private val body = """
        ## New features
        - Hold the posted speed limit and learn it street by street (#83)
        - Boost road contrast on light and dark maps for sunlight (#82)

        ## Bug fixes
        - Fix the trip timer resetting after a call (#84)

        **Full Changelog**: https://github.com/RoushShelby/Kudari/compare/v1.0.216...v1.0.219
    """.trimIndent()

    @Test
    fun `sections split into features and fixes, PR numbers dropped`() {
        val notes = ReleaseNotes.parse(body)
        assertEquals(
            listOf(
                "Hold the posted speed limit and learn it street by street",
                "Boost road contrast on light and dark maps for sunlight"
            ),
            notes.features
        )
        assertEquals(listOf("Fix the trip timer resetting after a call"), notes.fixes)
        assertTrue(notes.other.isEmpty())
    }

    @Test
    fun `plain notes without sections are kept as other`() {
        val notes = ReleaseNotes.parse("Faster map\nFixes")
        assertEquals(listOf("Faster map", "Fixes"), notes.other)
        assertTrue(ReleaseNotes.parse(null).isEmpty)
        assertTrue(ReleaseNotes.parse("   ").isEmpty)
    }

    @Test
    fun `bold and colon headings work too`() {
        val notes = ReleaseNotes.parse("**Bug fixes**\n* Map no longer flickers\nNew features:\n• Dark mode")
        assertEquals(listOf("Map no longer flickers"), notes.fixes)
        assertEquals(listOf("Dark mode"), notes.features)
    }

    private fun releaseJson(tag: String, body: String?, draft: Boolean = false) =
        """{"tag_name":"$tag","draft":$draft,"prerelease":false,"published_at":"2026-12-08T10:00:00Z",
            "body":${if (body == null) "null" else "\"" + body.replace("\n", "\\n") + "\""}}"""

    private val history = ReleaseHistory.parse(
        "[" + listOf(
            releaseJson("v1.0.219", "## Bug fixes\n- Fix B"),
            releaseJson("v1.0.230", "## New features\n- Feature C\n## Bug fixes\n- Fix C"),
            releaseJson("v1.0.216", "## New features\n- Feature A"),
            releaseJson("v1.0.231", "## New features\n- Not out yet", draft = true),
            releaseJson("nightly", "- ignored"),
            releaseJson("v1.0.203", null)
        ).joinToString(",") + "]"
    )

    @Test
    fun `history is newest first and skips drafts and odd tags`() {
        assertEquals(listOf(230, 219, 216, 203), history.map { it.versionCode })
        assertEquals("1.0.230", history.first().versionName)
        assertEquals("2026-12-08", history.first().publishedDate)
        assertTrue(history.last().notes.isEmpty)
    }

    @Test
    fun `combined notes cover every release since the installed build`() {
        val since = ReleaseHistory.combined(ReleaseHistory.between(history, 216, 230))
        assertEquals(listOf("Feature C"), since.features)
        assertEquals(listOf("Fix C", "Fix B"), since.fixes)
    }

    @Test
    fun `whats new shows once after an update, never on a fresh install`() {
        // Fresh install, feature never ran.
        assertFalse(ReleaseHistory.shouldShowWhatsNew(current = 230, lastSeen = 0, wasUpdated = false))
        // First update that includes this feature.
        assertTrue(ReleaseHistory.shouldShowWhatsNew(current = 230, lastSeen = 0, wasUpdated = true))
        // Later update.
        assertTrue(ReleaseHistory.shouldShowWhatsNew(current = 230, lastSeen = 219, wasUpdated = true))
        // Already seen.
        assertFalse(ReleaseHistory.shouldShowWhatsNew(current = 230, lastSeen = 230, wasUpdated = true))
    }

    @Test
    fun `whats new range is everything since last seen, or just this build`() {
        assertEquals(216, ReleaseHistory.whatsNewFrom(current = 230, lastSeen = 216))
        assertEquals(229, ReleaseHistory.whatsNewFrom(current = 230, lastSeen = 0))
        val firstTime = ReleaseHistory.between(history, ReleaseHistory.whatsNewFrom(230, 0), 230)
        assertEquals(listOf(230), firstTime.map { it.versionCode })
    }
}
