package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
 * (never the nearest), Left off the pane's edge to the dock (the identity buttons on Profile, the
 * settings, which stand alone, on Settings), and back on the row that opened *Controllers*.
 */
@Config(qualifiers = "w1280dp-h720dp")
@RunWith(RobolectricTestRunner::class)
class AccountScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** The Account screen is on the stack's top (false: *Controllers* is over it). */
    private var showing by mutableStateOf(true)
    private var controllers = 0
    private var music by mutableStateOf(true)
    private var volume by mutableStateOf(0.75f)

    private val nav = Nav(
        home = {},
        search = {},
        system = {},
        music = { music },
        toggleMusic = { music = !music },
        musicVolume = { volume },
        setMusicVolume = { volume = it },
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

    /** Shows the screen, with a stand-in for the dock on its left unless [withDock] is false. */
    private fun show(withDock: Boolean = true) = rule.setContent {
        TestApp {
            val dock = remember { FocusRequester() }
            // As Navigation 3 keeps an entry's saved state while another is over it.
            val saved = rememberSaveableStateHolder()
            Row {
                if (withDock) Text("Dock", Modifier.focusRequester(dock).focusable())
                CompositionLocalProvider(LocalDockFocus provides dock.takeIf { withDock }) {
                    if (showing) {
                        saved.SaveableStateProvider("account") {
                            AccountScreen(profile, "…", nav)
                        }
                    } else {
                        Text("Controllers screen")
                    }
                }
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
    fun profileRightFromTheIdentityButtonsStaysAndLeftIsTheDock() {
        show()
        rule.waitForIdle()
        press("Down")
        assertFocused("Change user or server")
        // The facts only read: Right finds nothing and stays.
        press("Right")
        assertFocused("Change user or server")
        press("Down", "Right")
        assertFocused("Sign out")
        press("Left")
        assertFocused("Dock")
    }

    @Test
    fun settingsStandAloneAndLeftIsTheDock() {
        show()
        rule.waitForIdle()
        openSettings()
        // No identity column on Settings.
        rule.onAllNodesWithText("Change user or server").assertCountEquals(0)
        rule.onAllNodesWithText("Sign out").assertCountEquals(0)
        press("Down")
        assertFocused("Music")
        press("Right")
        assertFocused("Music")
        press("Down")
        assertFocused("Music volume")
        press("Down")
        assertFocused("Controllers")
        press("Left")
        assertFocused("Dock")
    }

    /** Left and right move the volume in 5% steps and keep the row; up and down leave it. */
    @Test
    fun leftAndRightMoveTheVolumeAndKeepTheRow() {
        show()
        rule.waitForIdle()
        openSettings()
        press("Down", "Down")
        assertFocused("Music volume")
        assertFocused("75%")
        press("Left")
        assertEquals(0.7f, volume, 0.001f)
        assertFocused("70%")
        press("Right", "Right")
        assertEquals(0.8f, volume, 0.001f)
        assertFocused("80%")
        press("Up")
        assertFocused("Music")
        press("Down", "Down")
        assertFocused("Controllers")
        press("Up")
        assertFocused("Music volume")
    }

    /** With music off there is no volume: Down from Music is Controllers. */
    @Test
    fun noVolumeWhileMusicIsOff() {
        music = false
        show()
        rule.waitForIdle()
        openSettings()
        rule.onAllNodesWithText("Music volume").assertCountEquals(0)
        press("Down", "Down")
        assertFocused("Controllers")
    }

    /** A on Music switches it; the row keeps the focus. */
    @Test
    fun aSwitchesMusicAndKeepsTheRow() {
        show()
        rule.waitForIdle()
        openSettings()
        press("Down", "Enter")
        assertEquals(false, music)
        assertFocused("Music")
    }

    @Test
    fun withNoDockLeftFromASettingStays() {
        show(withDock = false)
        rule.waitForIdle()
        openSettings()
        press("Down", "Down", "Down")
        assertFocused("Controllers")
        press("Left")
        assertFocused("Controllers")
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
