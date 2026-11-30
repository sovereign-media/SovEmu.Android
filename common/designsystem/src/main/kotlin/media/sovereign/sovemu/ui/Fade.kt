package media.sovereign.sovemu.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Fades what this draws out towards its foot: whole down to [from] of its height, gone at the
 * bottom, so whatever is behind it shows through rather than an edge. The mask needs an
 * offscreen layer, which is drawn again only when the content changes.
 */
fun Modifier.fadeOut(from: Float = 0.55f): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val mask = Brush.verticalGradient(from to Color.Black, 1f to Color.Transparent)
    onDrawWithContent {
        drawContent()
        drawRect(mask, blendMode = BlendMode.DstIn)
    }
}

/**
 * Fades this out as its page scrolls: whole at the top, gone once the page has scrolled [over].
 * [scrolled] is the page's scroll in pixels, read only while drawing, so scrolling recomposes
 * nothing. Home's hero copy uses it, so it goes before it slides under the wordmark.
 */
fun Modifier.fadesWithScroll(scrolled: () -> Int, over: Dp = 160.dp): Modifier = graphicsLayer {
    alpha = (1f - scrolled() / over.toPx()).coerceIn(0f, 1f)
}
