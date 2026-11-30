@file:OptIn(ExperimentalFoundationApi::class)

package media.sovereign.sovemu.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec

/**
 * Scrolls only as far as it takes to show what took the focus, and not at all when it is in
 * view. Android TV's own rule moves a focused item 30% down its list, which in a short list (a
 * side panel) scrolls its top, the game's title, out of sight.
 */
val MinimalScroll: BringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        return when {
            // In view, or bigger than the list: stay put.
            offset >= 0f && trailing <= containerSize -> 0f

            offset < 0f && trailing > containerSize -> 0f

            // Above: bring its top to the list's top. Below: its bottom to the list's bottom.
            offset < 0f -> offset

            else -> trailing - containerSize
        }
    }
}
