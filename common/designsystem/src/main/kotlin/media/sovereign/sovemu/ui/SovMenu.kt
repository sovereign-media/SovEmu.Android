package media.sovereign.sovemu.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * The app's dropdown menu (the web's: panel colour, edge, rounded), at the app's scale.
 *
 * A `DropdownMenu` opens in a popup window, whose root provides the display's own density in
 * place of the one `SovEmuTheme` scales every screen to (1280 dp across): left alone, a menu on a
 * 1080p TV drew a third bigger than the screen it opened over. Its content gets the app's density
 * back, and what the popup itself measures (the offset, the size limits) is converted to it.
 */
@Composable
fun SovMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    minWidth: Dp = Dp.Unspecified,
    maxHeight: Dp = Dp.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scaled = LocalDensity.current
    // How much bigger a dp is in the app than in the popup.
    val k = scaled.density / LocalContext.current.resources.displayMetrics.density
    fun Dp.inPopup() = if (this == Dp.Unspecified) this else this * k
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = DpOffset(offset.x * k, offset.y * k),
        shape = RoundedCornerShape(12.dp * k),
        containerColor = Sov.Panel,
        border = BorderStroke(1.dp, Sov.Edge),
        modifier = Modifier.widthIn(min = minWidth.inPopup()).heightIn(max = maxHeight.inPopup()),
    ) {
        CompositionLocalProvider(LocalDensity provides scaled) { content() }
    }
}
