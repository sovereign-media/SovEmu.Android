package media.sovereign.sovemu.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Lets the D-pad read a scrolling list past its last button, and back. A list scrolls only as
 * far as the focus needs, so text under the last button (a game's description, its play history)
 * was out of reach. Down moves the focus as usual, and with nowhere left to go scrolls by [step];
 * Up first scrolls back what Down read that way, then moves the focus as usual; Up with nowhere left to go scrolls to the top, so
 * the title above the first button shows again. Touch scrolls the list as it always did.
 *
 * Goes on the scrolling element, ahead of its [androidx.compose.foundation.verticalScroll].
 */
@Composable
fun Modifier.readingScroll(scroll: ScrollState, step: Dp = 160.dp): Modifier {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val px = with(LocalDensity.current) { step.toPx() }
    // How far Down has scrolled past the focus, which Up gives back before it moves the focus.
    val read = remember { FloatArray(1) }
    return onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (e.key) {
            Key.DirectionDown -> {
                if (focus.moveFocus(FocusDirection.Down)) {
                    read[0] = 0f
                } else if (scroll.canScrollForward) {
                    scope.launch { read[0] += scroll.animateScrollBy(px) }
                }
                true
            }

            Key.DirectionUp -> {
                if (read[0] > 0f) {
                    val back = minOf(px, read[0])
                    scope.launch {
                        read[0] =
                            (read[0] + scroll.animateScrollBy(-back)).coerceAtLeast(0f)
                    }
                } else if (!focus.moveFocus(FocusDirection.Up)) {
                    scope.launch { scroll.animateScrollTo(0) }
                }
                true
            }

            else -> false
        }
    }
}
