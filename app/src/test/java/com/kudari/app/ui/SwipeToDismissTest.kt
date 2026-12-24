package com.kudari.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.kudari.app.ui.components.SwipeToDismiss
import com.kudari.app.ui.components.dismissSide
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The card after a drive goes away with a swipe to either side. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwipeToDismissTest {
    @get:Rule val compose = createComposeRule()
    private var dismissed = 0

    private fun showCard() = compose.setContent {
        SwipeToDismiss(resetKey = 1, onDismissed = { dismissed++ }, modifier = Modifier.fillMaxWidth().testTag("card")) {
            Text("Drive saved", Modifier.fillMaxWidth().height(80.dp))
        }
    }

    @Test fun swipingLeftDismisses() {
        showCard()
        compose.onNodeWithTag("card").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test fun swipingRightDismisses() {
        showCard()
        compose.onNodeWithTag("card").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test fun aSmallNudgeOrAFlickBackKeepsIt() {
        assertEquals(0, dismissSide(offset = -40f, velocity = -200f, threshold = 100f))
        assertEquals(0, dismissSide(offset = 150f, velocity = -2500f, threshold = 100f))
        assertEquals(-1, dismissSide(offset = -40f, velocity = -2500f, threshold = 100f))
        assertEquals(1, dismissSide(offset = 150f, velocity = 0f, threshold = 100f))
    }
}
