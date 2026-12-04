package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import media.sovereign.sovemu.Controller
import media.sovereign.sovemu.core.Button
import media.sovereign.sovemu.core.SystemButton
import media.sovereign.sovemu.core.TouchLayouts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The on-screen pad: the system's own buttons, each held only while a finger is on it. */
@Config(qualifiers = "w800dp-h400dp")
@RunWith(RobolectricTestRunner::class)
class TouchControllerTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val controller = Controller()

    private fun held() = controller.mixer.read().ports[0] and Button.A.bit

    private val snes = TouchLayouts.of("snes", null)

    @Test
    fun aSystemShowsItsOwnButtonsUnderItsOwnLabels() {
        val megaDrive = TouchLayouts.of(
            "megadrive",
            listOf(
                SystemButton(Button.Y, "A"),
                SystemButton(Button.B, "B"),
                SystemButton(Button.A, "C"),
                SystemButton(Button.START, "Start"),
            ),
        )
        rule.setContent {
            TestApp { TouchController(controller, megaDrive, Modifier.fillMaxSize()) }
        }
        // The console's C is the RetroPad's A.
        rule.onNodeWithText("C").performTouchInput { down(center) }
        rule.waitForIdle()
        assertEquals(Button.A.bit, held())
        rule.onNodeWithText("X").assertDoesNotExist()
        rule.onNodeWithText("Select").assertDoesNotExist()
    }

    @Test
    fun aButtonHeldAsTheOverlayGoesIsLetGo() {
        // The menu opening mid-press removes the overlay: the game must not be left holding
        // the button.
        var shown by mutableStateOf(true)
        rule.setContent {
            TestApp { if (shown) TouchController(controller, snes, Modifier.fillMaxSize()) }
        }
        rule.onNodeWithText("A").performTouchInput { down(center) }
        rule.waitForIdle()
        assertEquals(Button.A.bit, held())

        shown = false
        rule.waitForIdle()
        assertEquals(0, held())
    }

    @Test
    fun liftingTheFingerLetsGo() {
        rule.setContent { TestApp { TouchController(controller, snes, Modifier.fillMaxSize()) } }
        rule.onNodeWithText("A").performTouchInput {
            down(center)
            up()
        }
        rule.waitForIdle()
        assertEquals(0, held())
    }
}
