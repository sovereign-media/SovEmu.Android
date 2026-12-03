package media.sovereign.sovemu.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.SearchResults
import media.sovereign.sovemu.core.SystemSummary

/**
 * Search across every system, as Sovereign's search page: a field, then a row per system with a
 * match, the system with the best match first, each its best games as covers; a tap on one opens
 * its system with its panel open. The query is kept with the screen, so Back from that system
 * shows the same rows with the focus on the game it came from.
 */
@Composable
fun SearchScreen(
    results: SearchResults?,
    onQuery: (String) -> Unit,
    systems: List<SystemSummary>,
    onOpen: (Game) -> Unit,
    modifier: Modifier = Modifier,
    /** The text the field starts with: a deep link's `q=`. */
    initialQuery: String = "",
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    // Asking (after a pause in typing, the latest query only) is the ViewModel's; this draws it.
    val byId = remember(systems) { systems.associateBy { it.id } }
    val memory = rememberFocusMemory()

    LaunchedEffect(query) { onQuery(query) }

    val groups = (results as? SearchResults.Found)?.groups.orEmpty()
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            item(key = "header", contentType = "header") {
                // The heading on the wordmark's line where there is one; the field under it.
                val brandLine = LocalBrandLine.current
                Column(
                    if (brandLine != null) {
                        Modifier.padding(horizontal = 32.dp)
                    } else {
                        Modifier.statusBarsPadding().padding(
                            start = 32.dp,
                            top = 40.dp,
                            end = 32.dp,
                        )
                    },
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        "Search",
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = brandLine?.let { Modifier.onBrandLine(it, leading = 32.dp) }
                            ?: Modifier,
                    )
                    Box(Modifier.widthIn(max = 640.dp)) {
                        PhoneTextField(
                            "Search every system: titles, makers, genres",
                            query,
                            { query = it.take(100) },
                            Modifier.fillMaxWidth(),
                        )
                    }
                    val line = when (val r = results) {
                        null -> ""

                        is SearchResults.Failed -> r.message

                        is SearchResults.Found ->
                            if (r.groups.isEmpty()) "No games match. Try fewer words." else ""
                    }
                    Text(
                        line,
                        color = if (results is SearchResults.Failed) Sov.Red300 else Sov.Slate400,
                        fontSize = 14.sp,
                    )
                }
            }
            items(groups, key = { it.system }, contentType = { "row" }) { g ->
                HomeRow(g.title(byId), Lucide.Gamepad2) {
                    items(g.games, key = { it.id }, contentType = { "game" }) { game ->
                        GameCard(
                            game,
                            byId[g.system],
                            wide = false,
                            memory = memory,
                            key = "search:${g.system}:${game.id}",
                        ) { onOpen(game) }
                    }
                }
            }
        }
    }
}
