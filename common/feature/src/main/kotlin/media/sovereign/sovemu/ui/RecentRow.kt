package media.sovereign.sovemu.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * The Continue playing row's scroll, back at its start whenever the newest game in it changes
 * ([newest], the first game's id). A game just played moves to the front of the row, and a lazy
 * row keeps showing what it showed: the row stayed where it was, the game just played out of sight
 * to its left, and the focus going back to it scrolled the row a card at a time. Jumping to the
 * start, without animating, puts the game where the focus lands.
 */
@Composable
fun rememberRecentRowState(newest: Int?): LazyListState {
    val state = rememberLazyListState()
    // Saved with the screen, so coming back to Home after a game still sees the change.
    var seen by rememberSaveable { mutableStateOf(newest) }
    LaunchedEffect(newest) {
        if (newest != seen) {
            seen = newest
            state.scrollToItem(0)
        }
    }
    return state
}
