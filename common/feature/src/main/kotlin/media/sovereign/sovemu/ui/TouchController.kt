package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.Controller
import media.sovereign.sovemu.core.Button
import media.sovereign.sovemu.core.TouchKey
import media.sovereign.sovemu.core.TouchLayout

// The touch controller: on-screen buttons for a phone or tablet with nothing else to play with.

/** A face button's size, and the step between two in the cluster. */
private val FACE = 60.dp
private val STEP = 68.dp

/**
 * An on-screen pad with the system's own buttons ([layout]): the D-pad bottom left, the face
 * buttons bottom right as the console's pad has them, Select, Start and the rest bottom centre,
 * and the shoulder buttons in the top corners. Drawn in landscape (the player holds it there).
 */
@Composable
internal fun TouchController(controller: Controller, layout: TouchLayout, modifier: Modifier) {
    Box(modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        Column(
            Modifier.align(Alignment.BottomStart),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Pad("▲", Button.UP, controller)
            Row {
                Pad("◀", Button.LEFT, controller)
                Box(Modifier.size(56.dp))
                Pad("▶", Button.RIGHT, controller)
            }
            Pad("▼", Button.DOWN, controller)
        }
        if (layout.meta.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                for (k in layout.meta) {
                    Pad(k.label, k.button, controller, width = 72.dp, height = 32.dp)
                }
            }
        }
        // The way out on a phone: opens the in-game menu (as Back does).
        Box(
            Modifier.align(Alignment.TopCenter).size(44.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)).clickable { controller.requestMenu() },
            contentAlignment = Alignment.Center,
        ) { LucideIcon(Lucide.Menu, tint = Color.White.copy(alpha = 0.9f)) }
        Box(
            Modifier.align(Alignment.BottomEnd).size(
                STEP * (layout.faceCols - 1) + FACE,
                STEP * (layout.faceRows - 1) + FACE,
            ),
        ) {
            for (f in layout.face) {
                Pad(
                    f.key.label,
                    f.key.button,
                    controller,
                    Modifier.offset(STEP * f.col, STEP * f.row),
                    round = true,
                    width = FACE,
                    height = FACE,
                )
            }
        }
        Shoulders(layout.left, controller, Modifier.align(Alignment.TopStart))
        Shoulders(layout.right, controller, Modifier.align(Alignment.TopEnd))
    }
}

/** One side's shoulder buttons, top to bottom. */
@Composable
private fun Shoulders(keys: List<TouchKey>, controller: Controller, modifier: Modifier) {
    if (keys.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (k in keys) Pad(k.label, k.button, controller, width = 96.dp, height = 40.dp)
    }
}

@Composable
private fun Pad(
    label: String,
    button: Button,
    controller: Controller,
    modifier: Modifier = Modifier,
    round: Boolean = false,
    width: Dp = 56.dp,
    height: Dp = 56.dp,
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(width, height)
            .clip(if (round) CircleShape else RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = if (pressed) 0.45f else 0.18f))
            .pointerInput(button) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    controller.setTouch(button, true)
                    // When the overlay goes mid-press, Compose ends the gesture with a cancel
                    // event; if its coroutine is cancelled without one, the button must still
                    // be let go, never left held in the game.
                    try {
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                        controller.setTouch(button, false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = Color.White.copy(alpha = 0.9f),
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
        )
    }
}
