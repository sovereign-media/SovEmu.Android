package media.sovereign.sovemu.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap

/** One dark row in every [PERIOD] physical pixels, as on a CRT. */
private const val PERIOD = 3
private val DARK = Color.Black.copy(alpha = 0x73 / 255f)

/**
 * CRT scan lines over everything drawn inside: the dark rows alone, one physical pixel tall, every
 * [PERIOD] pixels, in one batched draw. A repeating tile over the whole area blended every pixel
 * of the screen on every frame, the transparent two rows in three included; the rows alone touch a
 * third of them.
 */
fun Modifier.scanlines(enabled: Boolean): Modifier = if (!enabled) {
    this
} else {
    drawWithCache {
        val rows = scanlineRows(size.width, size.height)
        onDrawWithContent {
            drawContent()
            drawPoints(rows, PointMode.Lines, DARK, strokeWidth = 1f, cap = StrokeCap.Butt)
        }
    }
}

/**
 * The dark rows as line segments, a start and an end each, across [width]: one every [PERIOD]
 * pixels from the top, centred on its pixel row (y + 0.5) so a 1px line covers exactly that row
 * rather than half of two.
 */
internal fun scanlineRows(width: Float, height: Float): List<Offset> =
    (0 until height.toInt() step PERIOD).flatMap { y ->
        listOf(Offset(0f, y + 0.5f), Offset(width, y + 0.5f))
    }
