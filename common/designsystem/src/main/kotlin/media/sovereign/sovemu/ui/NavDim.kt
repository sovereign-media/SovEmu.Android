// The navigation dims with the screen. A side panel or a drawer draws its scrim inside the
// screen's content, which the navigation (the dock and wordmark, or the tab bar) is drawn over, so
// the scrim alone stops at the navigation; as on the web, where the scrim covers the side nav,
// the navigation is dimmed with it and a tap on it closes what is open.

package media.sovereign.sovemu.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

private val OFFSCREEN = CompositingStrategy.Offscreen

/** How dark a screen's scrim is: black at this alpha. */
const val SCRIM_ALPHA = 0.6f

/** Whether something over a screen dims its navigation, and how to close it. */
@Stable
class NavDimmer {
    private val closers = mutableStateListOf<() -> Unit>()

    /** Something is open over the screen. */
    val dimmed: Boolean get() = closers.isNotEmpty()

    /** Closes the last thing opened. */
    fun close() {
        closers.lastOrNull()?.invoke()
    }

    internal fun add(close: () -> Unit) {
        closers.add(close)
    }

    internal fun remove(close: () -> Unit) {
        closers.remove(close)
    }
}

/** The navigation around this screen, when it has one. */
val LocalNavDimmer = staticCompositionLocalOf<NavDimmer?> { null }

/** Dims the screen's navigation while [active]; a tap on it calls [onClose]. */
@Composable
fun DimNavEffect(active: Boolean, onClose: () -> Unit) {
    val dimmer = LocalNavDimmer.current ?: return
    val close by rememberUpdatedState(onClose)
    DisposableEffect(dimmer, active) {
        if (!active) return@DisposableEffect onDispose { }
        val entry: () -> Unit = { close() }
        dimmer.add(entry)
        onDispose { dimmer.remove(entry) }
    }
}

/**
 * A piece of the navigation, dimmed while [dimmer] says so: its own pixels darken as the scrim
 * darkens the screen (over a translucent dock the result is the same as one scrim over both),
 * fading as the scrim does, and a tap on it closes what is open rather than reaching it.
 */
@Composable
fun NavScrim(dimmer: NavDimmer, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dimmed = dimmer.dimmed
    val alpha = scrimAlpha(dimmed)
    Box(
        modifier
            .graphicsLayer {
                // Offscreen only while dimming, so the blend below sees just this piece.
                val offscreen = alpha.value > 0f
                compositingStrategy = if (offscreen) OFFSCREEN else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val a = alpha.value
                if (a > 0f) drawRect(Color.Black.copy(alpha = a), blendMode = BlendMode.SrcAtop)
            },
    ) {
        content()
        if (dimmed) {
            val taps = remember { MutableInteractionSource() }
            Box(
                Modifier.matchParentSize()
                    .focusProperties { canFocus = false }
                    .clickable(taps, null, onClick = dimmer::close),
            )
        }
    }
}

/**
 * The scrim over the strip the navigation keeps the screen's content out of (the dock's column,
 * the tab bar's row): the screen's own scrim stops at its content.
 */
@Composable
fun NavGutterScrim(dimmer: NavDimmer, modifier: Modifier = Modifier) {
    val dimmed = dimmer.dimmed
    val alpha = scrimAlpha(dimmed)
    val taps = remember { MutableInteractionSource() }
    Box(
        modifier
            .drawBehind {
                val a = alpha.value
                if (a > 0f) drawRect(Color.Black.copy(alpha = a))
            }
            .then(
                if (dimmed) {
                    Modifier.focusProperties { canFocus = false }
                        .clickable(taps, null, onClick = dimmer::close)
                } else {
                    Modifier
                },
            ),
    )
}

/** The scrim's alpha, fading in and out as a screen's scrim does. */
@Composable
private fun scrimAlpha(dimmed: Boolean): State<Float> = animateFloatAsState(
    if (dimmed) SCRIM_ALPHA else 0f,
    tween(if (dimmed) 200 else 160),
    label = "nav scrim",
)
