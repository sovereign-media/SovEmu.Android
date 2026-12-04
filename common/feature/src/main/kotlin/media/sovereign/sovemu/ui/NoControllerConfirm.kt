package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.ControllerText

/**
 * Asked before a game starts with nothing to play it with (no controller or keyboard, and no touch
 * screen): the remote cannot play it. Drawn in the activity's window, as [QuitConfirm] is. It starts
 * on Cancel, so the press that chose the game cannot start it a second time by accident, and Back
 * cancels. Connecting a controller while it is up starts the game; the screen behind decides that.
 */
@Composable
fun NoControllerConfirm(onCancel: () -> Unit, onStart: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onCancel)
    val cancel = remember { FocusRequester() }
    // The buttons are composed in this frame; focus them once they are attached.
    LaunchedEffect(cancel) {
        repeat(10) {
            withFrameNanos { }
            if (cancel.requestFocus()) return@LaunchedEffect
        }
    }
    Box(
        modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(600.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Sov.Panel)
                .border(1.dp, Sov.Edge, RoundedCornerShape(16.dp))
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LucideIcon(Lucide.Gamepad2, size = 24.dp)
                Text(
                    ControllerText.CONFIRM_TITLE,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(ControllerText.CONFIRM_BODY, color = Sov.Slate300, fontSize = 16.sp)
            Row(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SovButton(ControllerText.CONFIRM_CANCEL, onCancel, Modifier.focusRequester(cancel))
                SovButton(ControllerText.CONFIRM_START, onStart, variant = Variant.Outline)
            }
        }
    }
}
