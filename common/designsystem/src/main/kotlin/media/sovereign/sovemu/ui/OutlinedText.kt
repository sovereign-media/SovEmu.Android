package media.sovereign.sovemu.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Text with a border round every letter ([outline], [width] across), so it reads over any
 * picture: the stroke is drawn first and the letters over it, so half the stroke shows.
 */
@Composable
fun OutlinedText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    outline: Color = Color.Black,
    width: Dp = 3.dp,
) {
    val px = with(LocalDensity.current) { width.toPx() }
    // On the theme's style, so a caller's TextStyle(fontSize = …) keeps the app's typeface.
    val base = LocalTextStyle.current
    val merged = remember(base, style) { base.merge(style) }
    val stroke = remember(merged, px) {
        merged.copy(drawStyle = Stroke(width = px, join = StrokeJoin.Round))
    }
    Box(modifier) {
        Text(text, color = outline, style = stroke, maxLines = maxLines, overflow = overflow)
        Text(text, color = color, style = merged, maxLines = maxLines, overflow = overflow)
    }
}
