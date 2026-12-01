package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import java.time.ZoneOffset
import media.sovereign.sovemu.core.ProfileFacts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The TV's Account screen and the D-pad: into a pane from the tabs, back up to the selected tab
 * (never the nearest), across between the identity buttons and the settings, and back on the
 * row that opened *Controllers*.
 */
@Config(qualifiers = "w1280dp-h720dp")
@RunWith(RobolectricTestRunner::class)
class AccountScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** The Account screen is on the stack's top (false: *Controllers* is over it). */
    private var showing by mutableStateOf(true)
    private var controllers = 0
    private var music = true

    private val nav = Nav(
        home = {},
        search = {},
        system = {},
        music = { music },
        toggleMusic = { music = !music },
        screensaver = { 5 },
        nextScreensaver = {},
        signOut = {},
        controllers = {
            controllers++
            showing = false
        },
    )

    private val profile = ProfileFacts.of(
        null,
        failed = false,
        user = "bruce",
        admin = true,
        device = "Android TV",
        appVersion = "0.1.0 (abc1234)",
        server = "https://emu.example",
        zone = ZoneOffset.UTC,
    )

    private fun show() = rule.setContent {
        TestApp {
            // As Navigation 3 keeps an entry's saved state while another is over it.
            val saved = rememberSaveableStateHolder()
            if (showing) {
                saved.SaveableStateProvider("account") { AccountScreen(profile, "…", nav) }
            } else {
                Text("Controllers screen")
            }
        }
    }

    private fun press(vararg keys: String) {
        for (name in keys) {
            val key = KEYS.getValue(name)
            rule.onRoot().performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
    }

    private companion object {
        val KEYS = mapOf(
            "Up" to Key.DirectionUp,
            "Down" to Key.DirectionDown,
            "Left" to Key.DirectionLeft,
            "Right" to Key.DirectionRight,
            "Enter" to Key.Enter,
        )
    }

    private fun focused(): SemanticsNodeInteraction = rule.onNode(isFocused())

    private fun assertFocused(text: String) = focused().assert(hasText(text, substring = true))

    /** Opens the Settings tab from a fresh screen, its tab keeping the focus. */
    private fun openSettings() {
        press("Right", "Enter")
        assertFocused("Settings")
    }

    @Test
    fun opensOnTheSelectedTabAndDownEntersThePane() {
        show()
        rule.waitForIdle()
        assertFocused("Profile")
        press("Down")
        assertFocused("Change user or server")
        press("Down")
        assertFocused("Sign out")
        // Down from the last button stays.
        press("Down")
        assertFocused("Sign out")
    }

    @Test
    fun upFromThePaneIsTheSelectedTabNotTheNearest() {
        show()
        rule.waitForIdle()
        press("Down")
        press("Up")
        assertFocused("Profile")
        openSettings()
        // The cursor goes to Profile without choosing it; Down still enters Settings' pane, and
        // Up comes back to Settings, the tab on screen.
        press("Left")
        assertFocused("Profile")
        press("Down")
        assertFocused("Music")
        press("Up")
        assertFocused("Settings")
    }

    @Test
    fun leftAndRightBetweenTheIdentityButtonsAndTheSettings() {
        show()
        rule.waitForIdle()
        openSettings()
        press("Down")
        assertFocused("Music")
        press("Left")
        assertFocused("Change user or server")
        press("Down")
        assertFocused("Sign out")
        // Right returns to the setting it left, Left to the button it left.
        press("Right")
        assertFocused("Music")
        press("Down")
        assertFocused("Screensaver")
        press("Left")
        assertFocused("Sign out")
        press("Right")
        assertFocused("Screensaver")
        // A on Music switches it; the row keeps the focus.
        press("Up", "Enter")
        assertEquals(false, music)
        assertFocused("Music")
    }

    @Test
    fun backFromControllersLandsOnItsRow() {
        show()
        rule.waitForIdle()
        openSettings()
        press("Down", "Down", "Down")
        assertFocused("Controllers")
        press("Enter")
        assertEquals(1, controllers)
        rule.waitForIdle()
        // Back: the screen again, on the Settings tab, with the focus on Controllers.
        showing = true
        rule.waitForIdle()
        assertFocused("Controllers")
        assertFocused("Map buttons for each system.")
    }
}
