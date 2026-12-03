package media.sovereign.sovemu.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.designsystem.R

/**
 * SovEmu's name with its mark: the pixel S in Sovereign's shield (`R.drawable.sovemu_mark`,
 * written by SovEmu's brand/generate.mjs), in the accent, a little taller than the text.
 */
@Composable
fun Brand(modifier: Modifier = Modifier, size: Int = 18) = Row(
    modifier,
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(
        painterResource(R.drawable.sovemu_mark),
        contentDescription = null,
        modifier = Modifier.height((size * 1.5f).dp),
        tint = Sov.Accent,
    )
    // One word: "Sov" in white, "Emu" in the accent, with no gap between them.
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Color.White)) { append("Sov") }
            withStyle(SpanStyle(color = Sov.Accent)) { append("Emu") }
        },
        fontSize = size.sp,
        fontWeight = FontWeight.Black,
    )
}
