package com.kudari.app.ui.tutorial

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.kudari.app.ui.components.StartupUpdateDialogs
import com.kudari.app.ui.theme.AppUiStyle
import com.kudari.app.ui.theme.LocalUiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class TutorialTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun startFresh() {
        context.getSharedPreferences("kudari_tour", Context.MODE_PRIVATE).edit().clear().commit()
        Tutorial.closeForDrive()
    }

    @Test fun everyPictureIsUsedOnceAndNoTextIsMissing() {
        assertEquals(TutorialPicture.entries, Tutorial.pages.map { it.second.picture })
        assertEquals(Tutorial.chapters.size, Tutorial.chapters.map { it.key }.toSet().size)
        Tutorial.pages.forEach { (chapter, page) ->
            assertTrue(chapter.key, page.title.isNotBlank() && page.body.isNotBlank() && page.points.isNotEmpty())
            // A picture either can be played with, and says how, or is read out by TalkBack.
            assertEquals(page.title, page.picture.spoken == null, page.tryIt != null)
        }
    }

    @Test fun startGoesOnWithTheFirstUnreadChapter() {
        val (first, second) = Tutorial.chapters
        assertEquals(first, Tutorial.nextChapter(emptySet()))
        assertEquals(second, Tutorial.nextChapter(setOf(first.key)))
        assertEquals(first, Tutorial.nextChapter(Tutorial.chapters.map { it.key }.toSet()))
    }

    @Test fun aTutorialCutShortByADriveComesBackUntilItIsClosed() {
        Tutorial.openIfWaiting(context)
        assertFalse(Tutorial.asked.value)
        Tutorial.openAfterSetup(context)
        assertTrue(Tutorial.asked.value)
        Tutorial.closeForDrive()
        assertFalse(Tutorial.asked.value)
        Tutorial.openIfWaiting(context)
        assertTrue(Tutorial.asked.value)
        Tutorial.close(context)
        Tutorial.openIfWaiting(context)
        assertFalse(Tutorial.asked.value)
        assertTrue(Tutorial.wasOpened(context))
    }

    @Test fun chaptersOpenAndNextRunsToTheEndOfThem() {
        var closed = 0
        compose.setContent { TutorialDialog { closed++ } }
        val swap = Tutorial.chapters.first { it.key == "friends" }
        compose.onNodeWithTag("tutorial_chapter_friends").performScrollTo().performClick()
        compose.onNodeWithText(swap.pages[0].title, ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithTag("tutorial_next").performClick()
        compose.onNodeWithText(swap.pages[1].title, ignoreCase = true).assertIsDisplayed()
        compose.waitForIdle()
        assertEquals(setOf("friends"), Tutorial.read(context))
        compose.onNodeWithTag("tutorial_back").performClick()
        compose.onNodeWithText(swap.pages[0].title, ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithTag("tutorial_all_chapters").performClick()
        compose.onNodeWithTag("tutorial_start").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsDisplayed()
        assertEquals(0, closed)
        compose.onNodeWithTag("tutorial_skip").performClick()
        assertEquals(1, closed)
    }

    @Test fun theLastPageEndsWithDone() {
        var closed = 0
        compose.setContent { TutorialDialog { closed++ } }
        val last = Tutorial.chapters.last()
        compose.onNodeWithTag("tutorial_chapter_${last.key}").performScrollTo().performClick()
        repeat(last.pages.lastIndex) {
            compose.onNodeWithText("Next").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, closed)
    }

    @Test fun everyPageCanBeSkippedInBothStyles() {
        var at by mutableIntStateOf(0)
        var style by mutableStateOf(AppUiStyle.RALLY)
        everyPage({ at }, { style })
        AppUiStyle.entries.forEach { s ->
            style = s
            Tutorial.pages.indices.forEach { i ->
                at = i
                compose.waitForIdle()
                compose.onNodeWithTag("tutorial_skip").assertIsDisplayed()
                compose.onNodeWithTag("tutorial_next").assertIsDisplayed()
                compose.onNodeWithText(Tutorial.pages[i].second.title, ignoreCase = true).assertExists()
            }
        }
    }

    @Config(qualifiers = "w891dp-h411dp-land")
    @Test fun everyPageFitsSideways() {
        var at by mutableIntStateOf(0)
        everyPage({ at }, { AppUiStyle.RALLY })
        Tutorial.pages.indices.forEach { i ->
            at = i
            compose.waitForIdle()
            compose.onNodeWithTag("tutorial_skip").assertIsDisplayed()
            compose.onNodeWithTag("tutorial_next").assertIsDisplayed()
            compose.onNodeWithText(Tutorial.pages[i].second.title, ignoreCase = true).assertIsDisplayed()
        }
    }

    private fun everyPage(at: () -> Int, style: () -> AppUiStyle) = compose.setContent {
        CompositionLocalProvider(LocalUiStyle provides style()) {
            val pager = androidx.compose.foundation.pager.rememberPagerState { Tutorial.pages.size }
            androidx.compose.runtime.LaunchedEffect(at()) { pager.scrollToPage(at()) }
            TutorialPages(pager, onGo = {}, onChapters = {}, onRead = {}, onClose = {})
        }
    }

    /** The picture and the title under it are both whole before anything is scrolled, even on a small phone. */
    @Config(qualifiers = "w360dp-h640dp")
    @Test fun picturesLeaveRoomForTheTextOnASmallPhone() = picturesLeaveRoomForTheText()

    @Config(qualifiers = "w640dp-h360dp-land")
    @Test fun picturesFitBesideTheTextOnASmallPhoneSideways() = picturesLeaveRoomForTheText()

    private fun picturesLeaveRoomForTheText() {
        var at by mutableIntStateOf(0)
        everyPage({ at }, { AppUiStyle.RALLY })
        val screen = compose.onNodeWithTag("tutorial_pages").getUnclippedBoundsInRoot()
        Tutorial.pages.indices.forEach { i ->
            at = i
            compose.waitForIdle()
            val title = Tutorial.pages[i].second.title
            val picture = compose.onNodeWithTag("tutorial_picture").getUnclippedBoundsInRoot()
            assertTrue("$title: picture ends at ${picture.bottom} of ${screen.bottom}", picture.bottom <= screen.bottom)
            compose.onNodeWithText(title, ignoreCase = true).assertIsDisplayed()
        }
    }

    @Test fun addingADriveMovesTheLevelBitByBit() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalUiStyle provides AppUiStyle.MINIMAL) { TutorialPictureView(TutorialPicture.LEVEL) }
        }
        fun xp() = compose.onNodeWithText(" / 500 XP", substring = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].first().text.substringBefore(" /").toInt()
        assertEquals(0, xp())
        compose.onNodeWithTag("tutorial_add_drive").performClick()
        // Reading the number also lets the tap through, so every step looks at it.
        val seen = List(25) {
            compose.mainClock.advanceTimeBy(100)
            xp()
        }
        assertEquals(seen.sorted(), seen)
        assertEquals(400, seen.last())
        assertTrue("$seen", seen.toSet().size > 5)
    }

    @Test fun picturesThatSaySoCanBePlayedWith() {
        var picture by mutableStateOf(TutorialPicture.VOICE)
        compose.setContent {
            CompositionLocalProvider(LocalUiStyle provides AppUiStyle.MINIMAL) { TutorialPictureView(picture) }
        }
        compose.onNodeWithTag("tutorial_voice_mode").assertTextEquals("Directions")
        compose.onNodeWithContentDescription("Voice: Directions. Tap for Alerts only").performClick()
        compose.onNodeWithTag("tutorial_voice_mode").assertTextEquals("Alerts only")
        picture = TutorialPicture.LEVEL
        // 20 miles, 10 of them new, and finishing: 200 + 150 + 50 XP.
        compose.onNodeWithTag("tutorial_add_drive").assertTextContains("+400 XP", substring = true).performClick().performClick()
        compose.onNodeWithText("Lvl 2").assertExists()
    }

    @Test fun itNeverShowsDuringADriveAndStaysAwayAtTheNextRedLight() {
        var driving by mutableStateOf(false)
        compose.setContent { StartupUpdateDialogs(driving) }
        compose.waitForIdle()
        compose.runOnIdle { Tutorial.open() }
        compose.onNodeWithTag("tutorial_chapters").assertExists()
        driving = true
        compose.waitForIdle()
        compose.onNodeWithTag("tutorial_chapters").assertDoesNotExist()
        driving = false
        compose.waitForIdle()
        compose.onNodeWithTag("tutorial_chapters").assertDoesNotExist()
        assertFalse(Tutorial.asked.value)
    }
}
