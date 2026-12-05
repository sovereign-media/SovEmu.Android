package media.sovereign.sovemu.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

// The touch controller's geometry and its fingers, without Compose: where each control sits on
// the screen (in dp, from the system's TouchLayout), and which buttons each finger holds as it
// moves. The screen draws what this says and tells the Controller what changed.

/** A control's box on the screen, dp from the top left. */
data class TouchRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    val cx: Float get() = x + w / 2
    val cy: Float get() = y + h / 2
}

/** A button on the screen: round (face buttons) or a rounded box (shoulders, Select, Start). */
data class TouchSpot(val key: TouchKey, val rect: TouchRect, val round: Boolean)

/** Where everything goes on a screen [width] by [height] dp, for [layout]. */
data class TouchGeometry(val dpad: TouchRect, val buttons: List<TouchSpot>, val menu: TouchRect) {
    companion object {
        /** From the side and the bottom of the screen to the corner clusters. */
        const val EDGE = 28f
        const val FOOT = 22f

        /** The D-pad's cross, and a face button and the step between two. */
        const val DPAD = 156f
        const val FACE = 60f
        const val STEP = 68f

        /** A shoulder button, from the top; Select, Start and the rest, from the bottom. */
        const val SHOULDER_W = 96f
        const val SHOULDER_H = 40f
        const val TOP = 16f
        const val META_W = 76f
        const val META_H = 30f
        const val META_FOOT = 16f
        const val META_GAP = 16f
        const val MENU = 40f
        const val MENU_TOP = 12f

        fun of(layout: TouchLayout, width: Float, height: Float): TouchGeometry {
            val buttons = mutableListOf<TouchSpot>()
            val faceW = STEP * (layout.faceCols - 1) + FACE
            val faceH = STEP * (layout.faceRows - 1) + FACE
            val faceX = width - EDGE - faceW
            val faceY = height - FOOT - faceH
            for (f in layout.face) {
                val rect = TouchRect(faceX + STEP * f.col, faceY + STEP * f.row, FACE, FACE)
                buttons += TouchSpot(f.key, rect, round = true)
            }
            layout.left.forEachIndexed { i, k ->
                val y = TOP + i * (SHOULDER_H + 8f)
                buttons += TouchSpot(k, TouchRect(EDGE, y, SHOULDER_W, SHOULDER_H), round = false)
            }
            layout.right.forEachIndexed { i, k ->
                val y = TOP + i * (SHOULDER_H + 8f)
                val rect = TouchRect(width - EDGE - SHOULDER_W, y, SHOULDER_W, SHOULDER_H)
                buttons += TouchSpot(k, rect, round = false)
            }
            val metaW = META_W * layout.meta.size + META_GAP * (layout.meta.size - 1)
            layout.meta.forEachIndexed { i, k ->
                val x = (width - metaW) / 2 + i * (META_W + META_GAP)
                val rect = TouchRect(x, height - META_FOOT - META_H, META_W, META_H)
                buttons += TouchSpot(k, rect, round = false)
            }
            return TouchGeometry(
                dpad = TouchRect(EDGE, height - FOOT - DPAD, DPAD, DPAD),
                buttons = buttons,
                menu = TouchRect((width - MENU) / 2, MENU_TOP, MENU, MENU),
            )
        }
    }
}

/**
 * The fingers on the touch controller and what each holds. A finger holds whatever is under it
 * now, never what it first touched: sliding off a button lets go of it, sliding onto one presses
 * it. A finger that comes down on the D-pad stays the D-pad's until it lifts, its direction the
 * angle from the centre (one of eight, so diagonals press two), so the thumb can roll round past
 * the cross. Every control reaches [SLOP] dp past its edge, so a touch in the gap between two
 * face buttons in a row presses both.
 */
class TouchFingers(private val geometry: TouchGeometry) {
    private val held = mutableMapOf<Long, Set<Button>>()
    private val onDpad = mutableSetOf<Long>()

    /** Every button any finger holds now. */
    var pressed: Set<Button> = emptySet()
        private set

    /** A finger [id] came down at [x], [y] (dp). Returns [pressed]. */
    fun down(id: Long, x: Float, y: Float): Set<Button> {
        if (inDpad(x, y)) onDpad += id
        return move(id, x, y)
    }

    /** Finger [id] is now at [x], [y] (dp). Returns [pressed]. */
    fun move(id: Long, x: Float, y: Float): Set<Button> {
        held[id] = if (id in onDpad) direction(x, y) else under(x, y)
        return update()
    }

    /** Finger [id] lifted, or the gesture was cancelled. Returns [pressed]. */
    fun up(id: Long): Set<Button> {
        held -= id
        onDpad -= id
        return update()
    }

    /** Every finger is gone (the controller is closing). Returns [pressed], now empty. */
    fun clear(): Set<Button> {
        held.clear()
        onDpad.clear()
        return update()
    }

    private fun update(): Set<Button> {
        pressed = held.values.flatten().toSet()
        return pressed
    }

    private fun inDpad(x: Float, y: Float): Boolean {
        val d = geometry.dpad
        return x >= d.x - SLOP && x <= d.x + d.w + SLOP && y >= d.y - SLOP && y <= d.y + d.h + SLOP
    }

    /** The D-pad's directions for a thumb at [x], [y]: none in the dead centre. */
    private fun direction(x: Float, y: Float): Set<Button> {
        val d = geometry.dpad
        val dx = x - d.cx
        val dy = y - d.cy
        if (hypot(dx, dy) < DEAD_CENTRE) return emptySet()
        // Screen y grows downwards: 0 is right, 2 down, 4 left, 6 up.
        val sector = ((atan2(dy, dx) / (PI / 4)).roundToInt() + 8) % 8
        return SECTORS[sector]
    }

    /** The buttons under [x], [y], each reaching [SLOP] past its edge. */
    private fun under(x: Float, y: Float): Set<Button> = geometry.buttons.filter { spot ->
        val r = spot.rect
        if (spot.round) {
            hypot(x - r.cx, y - r.cy) <= r.w / 2 + SLOP
        } else {
            abs(x - r.cx) <= r.w / 2 + SLOP && abs(y - r.cy) <= r.h / 2 + SLOP
        }
    }.map { it.key.button }.toSet()

    companion object {
        /** How far past its drawn edge a control takes a touch, dp. */
        const val SLOP = 8f

        /** The D-pad's centre that presses nothing, dp from the middle. */
        const val DEAD_CENTRE = 14f

        private val SECTORS = listOf(
            setOf(Button.RIGHT),
            setOf(Button.DOWN, Button.RIGHT),
            setOf(Button.DOWN),
            setOf(Button.DOWN, Button.LEFT),
            setOf(Button.LEFT),
            setOf(Button.UP, Button.LEFT),
            setOf(Button.UP),
            setOf(Button.UP, Button.RIGHT),
        )
    }
}
