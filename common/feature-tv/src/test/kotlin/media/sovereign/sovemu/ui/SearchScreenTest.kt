package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import media.sovereign.sovemu.core.SearchGroup
import media.sovereign.sovemu.core.SearchResults
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The TV's search: a row per system in the server's order, and the D-pad between them. */
// Tall enough that every row is laid out, not left to the lazy list.
@Config(qualifiers = "w960dp-h1080dp")
@RunWith(RobolectricTestRunner::class)
class SearchScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val label = "Search every system: titles, makers, genres"

    private fun search(results: SearchResults?) = rule.setContent {
        TestApp {
            // Only the NES is in the systems list: the SNES row falls back to its id.
            SearchScreen(results, onQuery = {}, systems = listOf(system()), onOpen = {})
        }
    }

    private val rows = SearchResults.Found(
        listOf(
            SearchGroup(
                "snes",
                listOf(
                    game(id = 3, title = "Super Metroid").copy(system = "snes"),
                    game(id = 4, title = "Metroid Fusion").copy(system = "snes"),
                ),
            ),
            SearchGroup("nes", listOf(game(id = 1, title = "Metroid"))),
        ),
    )

    @Test
    fun aRowPerSystemInTheServersOrder() {
        search(rows)
        // The SNES's best match is in the first row, above the NES's.
        val snes = rule.onNodeWithText("Super Metroid", useUnmergedTree = true)
        val nes = rule.onNodeWithText("Metroid", useUnmergedTree = true)
        assertTrue(
            snes.fetchSemanticsNode().boundsInRoot.top < nes.fetchSemanticsNode().boundsInRoot.top,
        )
        // A system missing from the list is titled by its id; the NES by its name.
        rule.onAllNodesWithText("SNES", useUnmergedTree = true).onFirst().assertExists()
        rule.onAllNodesWithText("Nintendo Entertainment System", useUnmergedTree = true).onFirst()
            .assertExists()
        rule.onNodeWithText("Super Metroid").assertExists()
    }

    @Test
    fun downFromTheFieldIsTheFirstGameAndUpComesBack() {
        search(rows)
        rule.waitForIdle()
        rule.onNode(isFocused()).assert(hasText(label, substring = true))
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        // The focused card is the one over "Super Metroid"'s caption: the first row's first game.
        val card = rule.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        val title = rule.onNodeWithText("Super Metroid", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(card.left <= title.left && title.left < card.right && card.bottom <= title.top)
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNode(isFocused()).assert(hasText(label, substring = true))
    }

    @Test
    fun noMatchesSaysSo() {
        search(SearchResults.Found(emptyList()))
        rule.onNodeWithText("No games match. Try fewer words.").assertExists()
    }
}
