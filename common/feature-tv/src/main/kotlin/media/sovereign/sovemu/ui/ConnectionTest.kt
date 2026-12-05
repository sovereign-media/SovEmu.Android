package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import media.sovereign.sovemu.core.ConnectionTestText

/**
 * The connection test on a TV (SovEmu#395), from the Account screen's settings: one panel, the
 * title, the content both surfaces show, and the one button, which has the focus throughout.
 * Back leaves, and stops a run under way.
 */
@Composable
fun ConnectionTestScreen(
    state: ConnectionTestState,
    onRun: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val button = remember { FocusRequester() }
    // The one control: focused as the screen opens.
    LaunchedEffect(Unit) { button.requestFocus() }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(PANEL_WIDTH)
                .clip(RoundedCornerShape(16.dp))
                .background(Sov.Panel.copy(alpha = 0.8f))
                .border(1.dp, Sov.Edge, RoundedCornerShape(16.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(ConnectionTestText.TITLE, color = Color.White, style = SovType.ScreenTitle)
            ConnectionTestContent(state)
            // Kept enabled while a run is under way, or it would lose the focus: a press then
            // does nothing (the ViewModel runs one at a time).
            SovButton(
                when {
                    state.running -> ConnectionTestText.TESTING
                    state.result != null -> ConnectionTestText.AGAIN
                    else -> ConnectionTestText.TEST
                },
                onRun,
                Modifier.focusRequester(button),
                icon = Lucide.Gauge,
            )
        }
    }
}

/** Wide enough for the verdict's sentence in two or three lines at a TV's distance. */
private val PANEL_WIDTH = 640.dp
