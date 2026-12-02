package media.sovereign.sovemu.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import media.sovereign.sovemu.Load
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameIndex
import media.sovereign.sovemu.core.HomeFeed
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.graphql.fragment.GameFields
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A "Continue playing" card opens the game's panel over Home, as every other card does, rather
 * than starting the game or leaving Home: Continue takes the focus and resumes the auto save,
 * and Back closes it, giving the focus back to the card. Back from a system page's panel lands
 * in its grid, on the game. The D-pad reads the panel on past its last button, and back.
 */
@Config(qualifiers = "w960dp-h540dp")
@RunWith(RobolectricTestRunner::class)
class ContinuePlayingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val played = mutableListOf<Pair<Int, Start>>()
    private val opened = mutableListOf<Pair<String, Int?>>()

    private fun home(recent: Game) = rule.setContent {
        TestApp {
            HomeScreen(
                Load.Ready(
                    HomeFeed(featured = emptyList(), recent = listOf(recent), added = emptyList()),
                ),
                listOf(system()),
                onPlay = { g, start -> played += g.id to start },
                onSystem = { s: SystemSummary, open -> opened += s.id to open },
                onSearch = {},
                server = "http://h:8080",
                onRetry = {},
                onSignOut = {},
                panel = NoPanelData,
                onFavourite = { _, _ -> null },
                onPatch = { _, _ -> null },
            )
        }
    }

    /** The card above the title (its tile shows the system, the game having no art here); the
     * Continue row is the first row. */
    private fun openCard() {
        rule.onAllNodes(hasClickAction() and hasText("NES")).onFirst().performClick()
        rule.waitForIdle()
    }

    private val saved =
        GameFields.AutoSave(slot = 0, savedAt = 0.0, screenshotUrl = null, screenshotAspect = null)

    @Test
    fun aContinueCardOpensTheGamesPanelWithContinueFocused() {
        home(game(id = 7, title = "Zelda", playCount = 3, autoSave = saved))
        openCard()
        rule.onNodeWithText("Continue").assertIsFocused()
        rule.onNodeWithText("Start over").assertExists()
        rule.onNodeWithText("Add to favourites").assertExists()
        rule.onNodeWithText("Played 3×", substring = true).assertExists()
        assertEquals(emptyList<Pair<String, Int?>>(), opened)
        assertEquals(emptyList<Pair<Int, Start>>(), played)

        rule.onNodeWithText("Continue").performClick()
        assertEquals(listOf(7 to Start.Continue), played)
    }

    // The panel's texts merge into it (it is clickable): each is found in the unmerged tree.
    private fun footer() =
        rule.onNodeWithText("Not played yet", substring = true, useUnmergedTree = true)

    // The panel's title, after the card's caption.
    private fun title() = rule.onAllNodesWithText("Zelda", useUnmergedTree = true).onLast()

    @Test
    fun theDpadReadsPastTheLastButtonAndBackToTheTitle() {
        // Line by line: a test's text has no real font to wrap it.
        val words = (1..40).joinToString("\n") { "line $it" }
        home(game(id = 7, title = "Zelda", autoSave = saved, description = words))
        openCard()
        rule.onNodeWithText("Continue").assertIsFocused()
        footer().assertIsNotDisplayed()
        // Past the last row of buttons, Down scrolls on to the end of the panel.
        repeat(12) {
            rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            rule.waitForIdle()
        }
        rule.onNodeWithText("Add to favourites").assertIsFocused()
        footer().assertIsDisplayed()
        title().assertIsNotDisplayed()
        // Up scrolls back first, then moves the focus, and the title shows again.
        repeat(12) {
            rule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
            rule.waitForIdle()
        }
        rule.onNodeWithText("Continue").assertIsFocused()
        title().assertIsDisplayed()
    }

    @Test
    fun okOnTheHerosTickerOpensTheGamesPanelHere() {
        rule.setContent {
            TestApp {
                HomeScreen(
                    Load.Ready(
                        HomeFeed(
                            featured = listOf(game(id = 9, title = "Metroid")),
                            recent = emptyList(),
                            added = emptyList(),
                        ),
                    ),
                    listOf(system()),
                    onPlay = { g, start -> played += g.id to start },
                    onSystem = { s: SystemSummary, open -> opened += s.id to open },
                    onSearch = {},
                    server = "http://h:8080",
                    onRetry = {},
                    onSignOut = {},
                    panel = NoPanelData,
                    onFavourite = { _, _ -> null },
                    onPatch = { _, _ -> null },
                )
            }
        }
        // The band has no buttons: OK on its ticker opens the game showing.
        rule.onNodeWithContentDescription("Go to slide 1").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<Pair<String, Int?>>(), opened)
        rule.onNodeWithText("Add to favourites").assertExists()
        rule.onNodeWithText("Play").performClick()
        assertEquals(listOf(9 to Start.New), played)
    }

    @Test
    fun withNoAutoSaveItOffersPlay() {
        home(game(id = 7, title = "Zelda"))
        openCard()
        rule.onNodeWithText("Play").assertIsFocused()
        rule.onNodeWithText("Continue").assertDoesNotExist()
        rule.onNodeWithText("Play").performClick()
        assertEquals(listOf(7 to Start.New), played)
    }

    @Test
    fun backClosesThePanelAndTheCardTakesTheFocusBack() {
        home(game(id = 7, title = "Zelda", autoSave = saved))
        openCard()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Add to favourites").assertDoesNotExist()
        rule.onAllNodes(hasClickAction() and hasText("NES")).onFirst().assertIsFocused()
    }

    /** A row's card opens the game's panel on its system's page; Back from that panel lands on
     *  its card in the grid, not back on Home. */
    @Test
    fun backFromThePanelItWasOpenedOnLandsInTheGrid() {
        rule.setContent {
            TestApp {
                SystemScreen(
                    NoPanelData, system(),
                    Load.Ready(
                        GameIndex(listOf(game(id = 7, title = "Zelda"))),
                    ),
                    openFirst = 7, sort = media.sovereign.sovemu.core.GameSort.TITLE, onSort = {},
                    onPlay = { _, _ -> }, onFavourite = { _, _ -> null },
                    onPatch = { _, _ -> null },
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Play").assertIsFocused()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onAllNodes(hasClickAction() and hasText("Zelda")).onFirst().assertIsFocused()
    }
}
