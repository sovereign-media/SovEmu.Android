package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import media.sovereign.sovemu.core.ClientKind
import media.sovereign.sovemu.core.LatencyCheck
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** *Check latency* says what it found, and always that its numbers are rough. */
@RunWith(RobolectricTestRunner::class)
class LatencyPanelTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aResultIsShownWithTheHelp() {
        val result = LatencyCheck.Result(
            typicalMs = 30.0,
            worstMs = 45,
            dispatchMs = 2,
            reports = 90,
        )
        rule.setContent { TestApp { LatencyPanel(LatencyUi.Done(result)) } }
        rule.onNodeWithText(result.summary(ClientKind.TV)).assertIsDisplayed()
        rule.onNodeWithText("Longest gap 45 ms · reaching the app 2 ms · 90 reports.")
            .assertIsDisplayed()
        rule.onNodeWithText(LatencyCheck.help(ClientKind.TV)).assertIsDisplayed()
    }

    @Test
    fun whileMeasuringItSaysWhatToDoAndWhatItMeasures() {
        rule.setContent { TestApp { LatencyPanel(LatencyUi.Measuring) } }
        rule.onNodeWithText(LatencyCheck.INSTRUCTION).assertIsDisplayed()
        rule.onNodeWithText(LatencyCheck.help(ClientKind.TV)).assertIsDisplayed()
    }

    @Test
    fun tooLittleMovementSaysSo() {
        rule.setContent { TestApp { LatencyPanel(LatencyUi.Done(null)) } }
        rule.onNodeWithText(LatencyCheck.TOO_FEW).assertIsDisplayed()
    }

    @Test
    fun aControllerWithoutAnAnalogStickIsToldWhy() {
        rule.setContent { TestApp { LatencyPanel(LatencyUi.NoAnalog) } }
        rule.onNodeWithText(LatencyCheck.NO_ANALOG).assertIsDisplayed()
    }
}
