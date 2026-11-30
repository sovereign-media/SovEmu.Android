// Where a screen inside the navigation may put things: how far the dock reaches into a screen
// that draws under it, and the wordmark's line, which a screen's header shares.

package media.sovereign.sovemu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/** The dock's column on the left edge, which a screen's content starts after. */
val DOCK = 64.dp

/**
 * How far the navigation reaches over a screen that draws under it (the dock's column; 0 with
 * none, or for a screen the navigation keeps clear of). Such a screen pads its own content by it.
 */
val LocalNavInset = staticCompositionLocalOf { 0.dp }

/**
 * The wordmark's line, in the screen's own coordinates: it ends at [end] from the screen's left
 * edge, and its middle is [middle] from its top.
 */
@Immutable
data class BrandLine(val end: Dp, val middle: Dp)

/**
 * The dock, for a screen to name as where a press goes (Left off the first of something whose
 * nearest neighbour on the left is not the dock); null where there is none.
 */
val LocalDockFocus = staticCompositionLocalOf<FocusRequester?> { null }

/** The wordmark's line, once it is laid out; null where there is no wordmark (a phone). */
val LocalBrandLine = compositionLocalOf<BrandLine?> { null }

/**
 * Measures the wordmark's line for a navigation frame: [frame] where the frame is placed,
 * [brand] where the wordmark is, and [line] the result for a screen whose content starts
 * [contentStart] from the frame's left edge.
 */
@Stable
class BrandLineState internal constructor(
    private val density: Density,
    private val contentStart: Dp,
) {
    private var frameCoordinates: LayoutCoordinates? = null

    /** The wordmark's line; null until it is first laid out. */
    var line: BrandLine? by mutableStateOf(null)
        private set

    fun frame(coordinates: LayoutCoordinates) {
        frameCoordinates = coordinates
    }

    fun brand(coordinates: LayoutCoordinates) {
        val frame = frameCoordinates?.takeIf { it.isAttached } ?: return
        val box = frame.localBoundingBoxOf(coordinates, clipBounds = false)
        // Equal lines compare equal, so a relayout that moves nothing recomposes nothing.
        line = with(density) {
            BrandLine(end = box.right.toDp() - contentStart, middle = box.center.y.toDp())
        }
    }
}

/** A [BrandLineState] for a frame whose screen starts [contentStart] from its left edge. */
@Composable
fun rememberBrandLine(contentStart: Dp): BrandLineState {
    val density = LocalDensity.current
    return remember(density, contentStart) { BrandLineState(density, contentStart) }
}

/**
 * Puts a header on the wordmark's line: after it by [gap], centred on it. [leading] is how far
 * the header already sits from the screen's left edge (a list's content padding). The header
 * keeps its full height below the line's top, so nothing under it moves into the wordmark.
 */
fun Modifier.onBrandLine(line: BrandLine, leading: Dp, gap: Dp = 24.dp): Modifier =
    layout { measurable, constraints ->
        val start = (line.end + gap - leading).roundToPx().coerceAtLeast(0)
        val placeable = measurable.measure(constraints.offset(horizontal = -start))
        val top = (line.middle.roundToPx() - placeable.height / 2).coerceAtLeast(0)
        layout(placeable.width + start, placeable.height + top) { placeable.place(start, top) }
    }
