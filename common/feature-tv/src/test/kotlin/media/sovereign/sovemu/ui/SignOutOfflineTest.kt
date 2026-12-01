package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.time.ZoneOffset
import media.sovereign.sovemu.core.ProfileFacts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * With the server gone, the app must still let you sign out (and so reach another server).
 * The bug this guards: the account menu, then the only way to sign out, waited for the server to
 * name the user, so an app whose server had moved was stuck on an error. Now the avatar's entry
 * opens the Account screen, whose Sign out never waits for the server either.
 */
@Config(qualifiers = "w960dp-h540dp")
@RunWith(RobolectricTestRunner::class)
class SignOutOfflineTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var signedOut = 0
    private var retried = 0

    private val nav = Nav(
        home = {},
        search = {},
        system = {},

        music = { false },
        toggleMusic = {},
        screensaver = { 0 },
        nextScreensaver = {},

        signOut = { signedOut++ },
        account = { accountOpen = true },
    )

    private var accountOpen by mutableStateOf(false)

    /** The Account screen with the server gone: nobody named, every account fact unavailable. */
    private val offline = ProfileFacts.of(
        null,
        failed = true,
        user = null,
        admin = null,
        device = "Device",
        appVersion = "0.1.0",
        server = "https://sovemu.example",
        zone = ZoneOffset.UTC,
    )

    @Test
    fun theDockOffersSignOutBeforeTheUserIsKnown() {
        rule.setContent {
            TestApp {
                NavFrame(
                    if (accountOpen) Section.Account else Section.Home,
                    nav,
                    user = null,
                    systems = emptyList(),
                ) { if (accountOpen) AccountScreen(offline, "Unavailable", nav) }
            }
        }
        rule.onNodeWithContentDescription("Account").performClick()
        rule.onAllNodesWithText("Unavailable").onFirst().assertExists()
        rule.onNodeWithText("Sign out").performClick()
        assertEquals(1, signedOut)
    }

    @Test
    fun unreachableStartsOnTryAgainAndOffersSignOut() {
        rule.setContent {
            TestApp {
                Unreachable("https://sovemu.example", "Unable to resolve host", {
                    retried++
                }, { signedOut++ })
            }
        }
        rule.onNodeWithText("https://sovemu.example").assertExists()
        rule.onNodeWithText("Try again").assertIsFocused()
        rule.onNodeWithText("Try again").performClick()
        rule.onNodeWithText("Sign out").performClick()
        assertEquals(1, retried)
        assertEquals(1, signedOut)
    }
}
