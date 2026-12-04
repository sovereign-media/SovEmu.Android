package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import media.sovereign.sovemu.core.ControllerText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A game chosen with nothing to play it with asks first: the question starts on Cancel (the press
 * that chose the game must not start it too), Back cancels, and only Start anyway starts it.
 */
@Config(qualifiers = "w960dp-h540dp")
@RunWith(RobolectricTestRunner::class)
class NoControllerConfirmTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var cancelled = 0
    private var started = 0

    private fun show() = rule.setContent {
        TestApp {
            NoControllerConfirm(onCancel = { cancelled++ }, onStart = { started++ })
        }
    }

    @Test
    fun startsOnCancel() {
        show()
        rule.onNodeWithText(ControllerText.CONFIRM_CANCEL).assertIsFocused()
    }

    @Test
    fun backCancels() {
        show()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(1, cancelled)
        assertEquals(0, started)
    }

    @Test
    fun onlyStartAnywayStarts() {
        show()
        rule.onNodeWithText(ControllerText.CONFIRM_START).performClick()
        assertEquals(1, started)
        assertEquals(0, cancelled)
    }

    /**
     * The bug this guards: a game's panel keeps the focus in itself, so the question over it never
     * had the focus, and OK chose the game again behind it.
     */
    @Test
    fun takesTheFocusFromAGamesPanel() {
        rule.setContent {
            TestApp {
                CompositionLocalProvider(LocalScreenQuestion provides true) {
                    val play = androidx.compose.runtime.remember { FocusRequester() }
                    SidePanel("game", onClose = {}, focus = play) {
                        SovButton("Play", {}, Modifier.focusRequester(play))
                    }
                }
                Box { NoControllerConfirm(onCancel = {}, onStart = {}) }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithText(ControllerText.CONFIRM_CANCEL).assertIsFocused()
    }
}
