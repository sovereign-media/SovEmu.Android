package media.sovereign.sovemu.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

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
