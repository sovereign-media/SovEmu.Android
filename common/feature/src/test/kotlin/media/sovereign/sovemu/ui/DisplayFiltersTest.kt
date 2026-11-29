package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import media.sovereign.sovemu.core.DisplayFilter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** *Display filters*: a system's six open on its current one, and a pick comes back to it. */
@Config(qualifiers = "w960dp-h540dp")
@RunWith(RobolectricTestRunner::class)
class DisplayFiltersTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val nes = system()
    private val snes = system().copy(id = "snes", name = "Super Nintendo", short = "SNES")
    private val empty = system().copy(id = "gb", name = "Game Boy", short = "GB", gameCount = 0)

    @Test
    fun listsSystemsWithGamesOrAChoice() {
        val all = listOf(nes, snes, empty)
        assertEquals(listOf(nes, snes), displayFilterSystems(all, emptyMap()))
        assertEquals(all, displayFilterSystems(all, mapOf("gb" to DisplayFilter.LCD)))
        // Sharp is no choice: it is what a system without one gets.
        assertEquals(
            listOf(nes, snes),
            displayFilterSystems(all, mapOf("gb" to DisplayFilter.SHARP)),
        )
    }

    @Test
    fun aPickSavesForThatSystemAndComesBackToIt() {
        val changes = mutableListOf<Pair<String, DisplayFilter>>()
        rule.setContent {
            var filters by remember { mutableStateOf(mapOf("snes" to DisplayFilter.CRT)) }
            TestApp {
                DisplayFiltersSettings(
                    listOf(nes, snes),
                    filters,
                    loaded = true,
                    message = null,
                    onChange = { system, filter ->
                        changes += system to filter
                        filters = filters + (system to filter)
                    },
                    onClose = {},
                )
            }
        }
        rule.onNodeWithText("Nintendo Entertainment System").assertIsFocused()
        rule.onNodeWithText("Super Nintendo").performClick()
        // The six, on the current one.
        rule.onNodeWithText("CRT").assertIsFocused()
        rule.onNodeWithText("Handheld LCD").performClick()
        assertEquals(listOf("snes" to DisplayFilter.LCD), changes)
        rule.onNodeWithText("Super Nintendo").assertIsFocused()
        rule.onNodeWithText("Handheld LCD").assertExists()
    }
}
