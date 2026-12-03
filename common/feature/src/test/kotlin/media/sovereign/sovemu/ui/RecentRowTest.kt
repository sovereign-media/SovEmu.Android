package media.sovereign.sovemu.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Continue playing goes back to its start when a game is played: the game moves to the front of
 * the row, and the row once stayed where it was, the game out of sight to its left.
 */
@RunWith(RobolectricTestRunner::class)
class RecentRowTest {
    @get:Rule
    val rule = createComposeRule()

    private var games by mutableStateOf((1..20).toList())
    private lateinit var row: LazyListState

    private fun show() = rule.setContent {
        row = rememberRecentRowState(games.firstOrNull())
        LazyRow(state = row) {
            items(games, key = { it }) { Text("$it", Modifier.size(100.dp)) }
        }
    }

    @Test
    fun aGamePlayedFromFurtherAlongPutsTheRowBackAtItsStart() {
        show()
        rule.runOnIdle { runBlocking { row.scrollToItem(12) } }
        rule.runOnIdle { assertEquals(12, row.firstVisibleItemIndex) }

        // Game 15 was played: it is now first.
        games = listOf(15) + games.filter { it != 15 }
        rule.waitForIdle()

        assertEquals(0, row.firstVisibleItemIndex)
    }

    @Test
    fun theRowKeepsItsPlaceWhileTheNewestGameIsTheSame() {
        // Favouriting a game, or Home loading again, changes the list without a game played:
        // the row must not jump under someone browsing it.
        show()
        rule.runOnIdle { runBlocking { row.scrollToItem(12) } }
        games = games.filter { it != 5 }
        rule.waitForIdle()

        assertEquals(11, row.firstVisibleItemIndex)
    }
}
