package media.sovereign.sovemu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.Controller
import media.sovereign.sovemu.core.Button
import media.sovereign.sovemu.core.TouchFingers
import media.sovereign.sovemu.core.TouchGeometry
import media.sovereign.sovemu.core.TouchLayout
import media.sovereign.sovemu.core.TouchRect

// The touch controller: on-screen buttons for a phone or tablet with nothing else to play with.
// Where each control sits and which buttons each finger holds is :common:core's (TouchGeometry,
// TouchFingers); this draws them and passes every change on to the Controller.

/**
 * An on-screen pad with the system's own buttons ([layout]), drawn over the whole screen in
 * landscape: the D-pad in the bottom-left corner, the face buttons in the bottom-right as the
 * console's pad has them, the shoulder buttons in the top corners, Select, Start and the rest
 * bottom centre, and the menu button top centre. One touch area covers it all, so a press follows
 * the finger (sliding off a button lets go of it, onto another presses it) and the D-pad takes
 * diagonals. Every control has a white edge inside a black one, to show on any picture.
 */
@Composable
internal fun TouchController(controller: Controller, layout: TouchLayout, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val width = maxWidth.value
        val height = maxHeight.value
        val geometry = remember(layout, width, height) {
            TouchGeometry.of(layout, width, height)
        }
        val held = remember(controller) { Held(controller) }
        // Whatever is held when the pad goes (the menu opens, the game ends) is let go of.
        DisposableEffect(held) { onDispose { held.set(emptySet()) } }
        Box(
            Modifier.fillMaxSize().pointerInput(geometry, held) {
                val fingers = TouchFingers(geometry)
                // The fingers this pad follows: not one that came down on the menu button.
                val ours = mutableSetOf<Long>()
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            for (c in event.changes) {
                                val id = c.id.value
                                val x = c.position.x.toDp().value
                                val y = c.position.y.toDp().value
                                when {
                                    c.pressed && !c.previousPressed -> if (!c.isConsumed) {
                                        ours += id
                                        held.set(fingers.down(id, x, y))
                                    }

                                    c.pressed && id in ours -> held.set(fingers.move(id, x, y))

                                    !c.pressed && ours.remove(id) -> held.set(fingers.up(id))
                                }
                            }
                        }
                    }
                } finally {
                    // The gesture ended without its fingers lifting (the pad went, or its
                    // layout changed): never leave a button held in the game.
                    held.set(fingers.clear())
                }
            },
        ) {
            DPad(geometry.dpad, held.buttons)
            for (spot in geometry.buttons) {
                Control(
                    spot.key.label,
                    spot.rect,
                    if (spot.round) CircleShape else RoundedCornerShape(12.dp),
                    pressed = spot.key.button in held.buttons,
                    fontSize = when {
                        spot.round -> 20
                        spot.rect.h >= TouchGeometry.SHOULDER_H -> 15
                        else -> 13
                    },
                )
            }
            // The way out on a phone: opens the in-game menu (as Back does).
            val menu = geometry.menu
            Box(
                Modifier.offset(menu.x.dp, menu.y.dp).size(menu.w.dp, menu.h.dp)
                    .edged(CircleShape, pressed = false).clip(CircleShape)
                    .clickable { controller.requestMenu() },
                contentAlignment = Alignment.Center,
            ) { LucideIcon(Lucide.Menu, tint = Color.White, size = 18.dp) }
        }
    }
}

/** What the pad holds: drawn from, and every change passed on to the [controller]. */
private class Held(private val controller: Controller) {
    var buttons by mutableStateOf(emptySet<Button>())
        private set

    fun set(now: Set<Button>) {
        val was = buttons
        if (now == was) return
        for (b in was - now) controller.setTouch(b, false)
        for (b in now - was) controller.setTouch(b, true)
        buttons = now
    }
}

/** A face, shoulder or centre button: its label, filled white while held. */
@Composable
private fun Control(
    label: String,
    rect: TouchRect,
    shape: Shape,
    pressed: Boolean,
    fontSize: Int,
) {
    Box(
        Modifier.offset(rect.x.dp, rect.y.dp).size(rect.w.dp, rect.h.dp).edged(shape, pressed),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (pressed) Sov.Surface else Color.White,
            style = TextStyle(
                fontWeight = FontWeight.ExtraBold,
                fontSize = fontSize.sp,
                shadow = if (pressed) null else Shadow(Color.Black, Offset.Zero, 4f),
            ),
        )
    }
}

/**
 * A control's look: a dark, mostly clear fill (white while held) inside a white edge inside a
 * black one, so it shows on a dark picture and a light one.
 */
private fun Modifier.edged(shape: Shape, pressed: Boolean): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    drawOutline(outline, if (pressed) HELD else FILL)
    drawOutline(outline, Color.Black, style = Stroke(EDGE_OUTER.toPx()))
    drawOutline(outline, Color.White, style = Stroke(EDGE_INNER.toPx()))
}

/** The D-pad's cross, its held arms filled, an arrow on each arm. */
@Composable
private fun DPad(rect: TouchRect, held: Set<Button>) {
    Canvas(Modifier.offset(rect.x.dp, rect.y.dp).size(rect.w.dp, rect.h.dp)) {
        val s = size.width
        val arm = s / 3
        val inset = EDGE_OUTER.toPx() / 2
        val cross = Path().apply {
            moveTo(arm, inset)
            lineTo(arm * 2, inset)
            lineTo(arm * 2, arm)
            lineTo(s - inset, arm)
            lineTo(s - inset, arm * 2)
            lineTo(arm * 2, arm * 2)
            lineTo(arm * 2, s - inset)
            lineTo(arm, s - inset)
            lineTo(arm, arm * 2)
            lineTo(inset, arm * 2)
            lineTo(inset, arm)
            lineTo(arm, arm)
            close()
        }
        drawPath(cross, FILL)
        if (Button.UP in held) drawRect(HELD, Offset(arm, inset), size(arm, arm - inset))
        if (Button.DOWN in held) drawRect(HELD, Offset(arm, arm * 2), size(arm, arm - inset))
        if (Button.LEFT in held) drawRect(HELD, Offset(inset, arm), size(arm - inset, arm))
        if (Button.RIGHT in held) drawRect(HELD, Offset(arm * 2, arm), size(arm - inset, arm))
        drawPath(cross, Color.Black, style = Stroke(EDGE_OUTER.toPx(), join = StrokeJoin.Round))
        drawPath(cross, Color.White, style = Stroke(EDGE_INNER.toPx(), join = StrokeJoin.Round))
        arrows(arm, held)
    }
}

private fun size(w: Float, h: Float) = androidx.compose.ui.geometry.Size(w, h)

/** A small triangle on each arm, pointing out, dark on a held arm. */
private fun DrawScope.arrows(arm: Float, held: Set<Button>) {
    val c = size.width / 2
    val tip = arm * 0.25f
    val base = arm * 0.55f
    val half = arm * 0.2f
    for ((button, turn) in listOf(
        Button.UP to 0,
        Button.RIGHT to 1,
        Button.DOWN to 2,
        Button.LEFT to 3,
    )) {
        val path = Path().apply {
            moveTo(c, tip)
            lineTo(c + half, base)
            lineTo(c - half, base)
            close()
        }
        val colour = if (button in held) Sov.Surface else Color.White
        rotateQuarter(turn) {
            if (button !in held) drawPath(path, Color.Black, style = Stroke(3.dp.toPx()))
            drawPath(path, colour)
        }
    }
}

private inline fun DrawScope.rotateQuarter(turns: Int, block: DrawScope.() -> Unit) {
    drawContext.transform.rotate(90f * turns, center)
    block()
    drawContext.transform.rotate(-90f * turns, center)
}

/** A control's fill at rest and while held. */
private val FILL = Color(0x570C0F16)
private val HELD = Color.White.copy(alpha = 0.88f)

/** The black edge's stroke (half of it outside the shape) and the white edge's, inside it. */
private val EDGE_OUTER: Dp = 5.dp
private val EDGE_INNER: Dp = 2.4.dp
