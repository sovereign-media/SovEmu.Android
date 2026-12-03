package media.sovereign.sovemu.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The focus halo every focusable control shows: a gap in the page's colour, an accent ring, and
// a soft accent glow, all outside the control. The white ring it replaces was drawn on the
// control's own edge and vanished on light artwork; the gap keeps the ring apart from whatever
// the control shows, and the ring is the app's accent.

/** The halo's measures, shared so a layout can leave room for it ([Reach]). */
object FocusHalo {
    /** A lighter tint of [Sov.Accent]: the accent itself is too dark to find from the sofa. */
    val Ring = Color(0xFF5B7FF0)
    val RingWidth = 3.dp
    val Gap = 4.dp
    val Glow = 8.dp

    /**
     * How far the halo reaches outside the control. A lazy list lets an item draw at most 15dp
     * outside itself across the list (the platform's clip), so this stays within it.
     */
    val Reach: Dp = Gap + RingWidth + Glow

    /** The glow's bands, inner to outer: drawn as outlines, never a blur (a TV's GPU is weak). */
    internal val GlowAlphas = floatArrayOf(0.32f, 0.18f, 0.08f, 0.03f)
}

/**
 * Draws the focus halo around this control while [focused] says so, outside its bounds: put it
 * before any `clip` in the chain. [focused] is read while drawing, so a change of focus redraws
 * the halo and recomposes nothing. [corner] is the control's corner radius; a pill passes half its
 * height or more (it is capped at half the shorter side).
 */
fun Modifier.focusHalo(focused: () -> Boolean, corner: Dp): Modifier = drawWithCache {
    val gap = FocusHalo.Gap.toPx()
    val ring = FocusHalo.RingWidth.toPx()
    val glowBand = FocusHalo.Glow.toPx() / FocusHalo.GlowAlphas.size
    val radius = corner.toPx().coerceAtMost(size.minDimension / 2)
    val gapStroke = Stroke(gap)
    val ringStroke = Stroke(ring)
    // Each band overlaps the next by half a pixel, or anti-aliasing leaves a hairline between.
    val glowStroke = Stroke(glowBand + 0.5f)
    onDrawWithContent {
        drawContent()
        if (!focused()) return@onDrawWithContent
        FocusHalo.GlowAlphas.forEachIndexed { i, alpha ->
            band(FocusHalo.Ring, alpha, gap + ring + i * glowBand, glowBand, radius, glowStroke)
        }
        band(FocusHalo.Ring, 1f, gap, ring, radius, ringStroke)
        if (gap > 0f) band(Sov.Surface, 1f, 0f, gap, radius, gapStroke)
    }
}

/** A rounded band [from] the control's edge outwards, [width] wide, concentric with its corners. */
private fun DrawScope.band(
    color: Color,
    alpha: Float,
    from: Float,
    width: Float,
    radius: Float,
    stroke: Stroke,
) {
    val d = from + width / 2
    drawRoundRect(
        color = color,
        topLeft = Offset(-d, -d),
        size = Size(size.width + 2 * d, size.height + 2 * d),
        cornerRadius = CornerRadius(radius + d),
        alpha = alpha,
        style = stroke,
    )
}
