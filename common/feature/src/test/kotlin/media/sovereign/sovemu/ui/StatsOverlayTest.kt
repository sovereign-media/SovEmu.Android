package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import media.sovereign.sovemu.core.LatencyHistory
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The stats overlay shows every row, a column of labels and one of values, and its warning. */
@RunWith(RobolectricTestRunner::class)
class StatsOverlayTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun everyRowIsShownAndARefreshChangesOnlyTheValues() {
        val rows = mutableStateOf<List<Pair<String, String>>?>(
            listOf(
                "Measured button→frame" to "39 ms",
                "Network RTT" to "12.0 ms",
                "Decode" to "3 ms",
            ),
        )
        rule.setContent {
            TestApp { StatsOverlay({ rows.value }, LatencyHistory(), { 0 }) }
        }
        rule.onNodeWithText("Measured button→frame\nNetwork RTT").assertIsDisplayed()
        rule.onNodeWithText("39 ms\n12.0 ms").assertIsDisplayed()
        rule.onNodeWithText(STATS_WARNING).assertIsDisplayed()
        rows.value = rows.value!!.map { (label, _) -> label to "1 ms" }
        rule.onNodeWithText("Measured button→frame\nNetwork RTT").assertIsDisplayed()
        rule.onNodeWithText("1 ms\n1 ms").assertIsDisplayed()
        rows.value = null
        rule.onNodeWithText(STATS_WARNING).assertDoesNotExist()
    }
}
