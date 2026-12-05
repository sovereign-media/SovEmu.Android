package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import media.sovereign.sovemu.core.ConnectionTestText

/**
 * The connection test on a phone or tablet (SovEmu#395), from the Account screen's settings:
 * one card, at most 560 dp wide and centred both ways, with the title, the content both surfaces show and
 * the button. Back (the system's) leaves, and stops a run under way.
 */
@Composable
fun ConnectionTestScreen(
    state: ConnectionTestState,
    onRun: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        // Centred in the screen; the card scrolls only when it is taller than the screen.
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(16.dp))
                .background(Sov.Panel.copy(alpha = 0.8f))
                .border(1.dp, Sov.Edge, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(ConnectionTestText.TITLE, color = Color.White, style = SovType.DialogTitle)
            ConnectionTestContent(state)
            SovButton(
                when {
                    state.running -> ConnectionTestText.TESTING
                    state.result != null -> ConnectionTestText.AGAIN
                    else -> ConnectionTestText.TEST
                },
                onRun,
                Modifier.fillMaxWidth(),
                icon = Lucide.Gauge,
                enabled = !state.running,
            )
        }
    }
}
