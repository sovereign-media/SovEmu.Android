package media.sovereign.sovemu

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import media.sovereign.sovemu.core.UsbPadState
import media.sovereign.sovemu.core.stickDirection

/**
 * A USB pad's state ([UsbControllers]) as the key and motion events Android would have sent for
 * it: the game, the remap screen and the menus then take a USB pad exactly as
 * any other.
 *
 * Where they go depends on what is on screen. A game being played, or the remap screen waiting
 * for an input ([direct]), gets them straight from here ([keys], [motion]): no detour, and every
 * button as itself. Anything else is the app's own navigation, and a menu or dropdown open there
 * is a window of its own, which a key given to the activity never reaches (it went to the screen
 * behind, and the menu could be neither used nor closed). So its keys go through Android's input
 * system ([inject]), which hands them to whichever of the app's windows has the focus, as a real
 * pad's are, translated as Android translates a real pad's (Generic.kcm's fallbacks): A is the
 * D-pad's centre (a click), B is Back. The left stick is the D-pad there too, repeating while
 * held, as Android makes a real pad's stick (its input system does that, and a motion given to
 * the activity never passes through it).
 */
class UsbPadEvents(
    private val keys: (KeyEvent) -> Boolean,
    private val motion: (MotionEvent) -> Boolean,
    private val direct: () -> Boolean,
    private val inject: (KeyEvent) -> Unit,
    /** Runs the block after the delay, on the thread [changed] is called on; returns a cancel. */
    private val after: (delayMs: Long, block: () -> Unit) -> () -> Unit,
    private val clock: () -> Long = SystemClock::uptimeMillis,
    private val repeatTimeoutMs: Long = ViewConfiguration.getKeyRepeatTimeout().toLong(),
    private val repeatDelayMs: Long = ViewConfiguration.getKeyRepeatDelay().toLong(),
) {
    /** How a press went, so its release goes the same way, as the same key. */
    private class Sent(val code: Int, val injected: Boolean)

    private class Pad(var state: UsbPadState, val downTime: Long) {
        val sent = HashMap<Int, Sent>()

        /** The direction the left stick holds down in the menus, and since when. */
        var stick: String? = null
        var stickDown = 0L
        var stickRepeats = 0
        var cancelRepeat: (() -> Unit)? = null
    }

    private val pads = HashMap<Int, Pad>()

    /**
     * Pad [id]'s new [state], read at [atMs]: a key event for each input pressed or let go, a
     * motion for the sticks, each stamped with when its report was read (the controllers
     * screen's latency check times a pad by them).
     */
    fun changed(id: Int, state: UsbPadState, atMs: Long = SystemClock.uptimeMillis()) {
        val now = atMs
        val pad = pads.getOrPut(id) { Pad(UsbPadState(), now) }
        val before = pad.state
        pad.state = state
        // A pad reports 125 to 250 times a second while a stick moves, nearly always with the
        // same inputs held: the two set differences (two new sets) only when they changed.
        if (state.held != before.held) {
            for (input in before.held - state.held) key(id, pad, input, down = false, now)
            for (input in state.held - before.held) key(id, pad, input, down = true, now)
        }
        if (axesMoved(before, state)) {
            val event = axes(id, pad, state, now)
            try {
                motion(event)
            } finally {
                event.recycle()
            }
        }
        stick(id, pad, state, now)
    }

    /** Pad [id] is gone: lets go of whatever it held. */
    fun gone(id: Int) {
        val pad = pads[id] ?: return
        changed(id, UsbPadState())
        pads.remove(id)
        pad.sent.clear()
    }

    private fun key(id: Int, pad: Pad, input: String, down: Boolean, now: Long) {
        val code = KEYS[input] ?: return
        if (!down) {
            val sent = pad.sent.remove(code) ?: return
            val up = event(id, now, KeyEvent.ACTION_UP, sent.code)
            if (sent.injected) inject(up) else keys(up)
            return
        }
        if (!direct()) {
            val translated = FALLBACKS[code] ?: code
            pad.sent[code] = Sent(translated, injected = true)
            inject(event(id, now, KeyEvent.ACTION_DOWN, translated))
            return
        }
        if (keys(event(id, now, KeyEvent.ACTION_DOWN, code))) {
            pad.sent[code] = Sent(code, injected = false)
            return
        }
        // Not taken (a key the game does not use, say): Android's fallback, if it has one.
        val fallback = FALLBACKS[code]
        pad.sent[code] = Sent(fallback ?: code, injected = false)
        if (fallback != null) keys(event(id, now, KeyEvent.ACTION_DOWN, fallback))
    }

    /** The left stick as the D-pad, in the menus only: a game reads the stick itself. */
    private fun stick(id: Int, pad: Pad, state: UsbPadState, now: Long) {
        val wanted = if (direct()) null else stickDirection(state.lx, state.ly, pad.stick)
        if (wanted == pad.stick) return
        releaseStick(id, pad, now)
        val code = wanted?.let { KEYS[it] } ?: return
        pad.stick = wanted
        pad.stickDown = now
        pad.stickRepeats = 0
        inject(event(id, now, KeyEvent.ACTION_DOWN, code))
        pad.cancelRepeat = after(repeatTimeoutMs) { repeatStick(id, pad, code) }
    }

    private fun repeatStick(id: Int, pad: Pad, code: Int) {
        if (pad.stick == null) return
        val now = clock()
        // A game started under the held stick: it is the game's now.
        if (direct()) return releaseStick(id, pad, now)
        pad.stickRepeats++
        inject(event(id, now, KeyEvent.ACTION_DOWN, code, pad.stickDown, pad.stickRepeats))
        pad.cancelRepeat = after(repeatDelayMs) { repeatStick(id, pad, code) }
    }

    private fun releaseStick(id: Int, pad: Pad, now: Long) {
        val held = pad.stick ?: return
        pad.cancelRepeat?.invoke()
        pad.cancelRepeat = null
        pad.stick = null
        val code = KEYS[held] ?: return
        inject(event(id, now, KeyEvent.ACTION_UP, code, pad.stickDown))
    }

    private fun event(
        id: Int,
        now: Long,
        action: Int,
        code: Int,
        downTime: Long = now,
        repeat: Int = 0,
    ) = KeyEvent(downTime, now, action, code, repeat, 0, id, 0, 0, InputDevice.SOURCE_GAMEPAD)

    private fun axesMoved(a: UsbPadState, b: UsbPadState): Boolean =
        moved(a.lx, b.lx) || moved(a.ly, b.ly) || moved(a.rx, b.rx) || moved(a.ry, b.ry) ||
            moved(a.lt, b.lt) || moved(a.rt, b.rt)

    private fun moved(a: Float, b: Float) = abs(a - b) > 0.002f

    private val properties = arrayOf(
        MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_UNKNOWN
        },
    )
    private val coords = arrayOf(MotionEvent.PointerCoords())

    private fun axes(id: Int, pad: Pad, s: UsbPadState, now: Long): MotionEvent {
        val c = coords[0]
        c.clear()
        c.setAxisValue(MotionEvent.AXIS_X, s.lx)
        c.setAxisValue(MotionEvent.AXIS_Y, s.ly)
        c.setAxisValue(MotionEvent.AXIS_Z, s.rx)
        c.setAxisValue(MotionEvent.AXIS_RZ, s.ry)
        c.setAxisValue(MotionEvent.AXIS_LTRIGGER, s.lt)
        c.setAxisValue(MotionEvent.AXIS_RTRIGGER, s.rt)
        c.setAxisValue(MotionEvent.AXIS_BRAKE, s.lt)
        c.setAxisValue(MotionEvent.AXIS_GAS, s.rt)
        return MotionEvent.obtain(
            pad.downTime, now, MotionEvent.ACTION_MOVE, 1, properties, coords,
            0, 0, 1f, 1f, id, 0, InputDevice.SOURCE_JOYSTICK, 0,
        )
    }

    private companion object {
        /** docs/CONTROLLERS.md's inputs as Android's keys (`Keys.padInput`, the other way). */
        val KEYS = mapOf(
            "south" to KeyEvent.KEYCODE_BUTTON_A,
            "east" to KeyEvent.KEYCODE_BUTTON_B,
            "west" to KeyEvent.KEYCODE_BUTTON_X,
            "north" to KeyEvent.KEYCODE_BUTTON_Y,
            "l1" to KeyEvent.KEYCODE_BUTTON_L1,
            "r1" to KeyEvent.KEYCODE_BUTTON_R1,
            "l2" to KeyEvent.KEYCODE_BUTTON_L2,
            "r2" to KeyEvent.KEYCODE_BUTTON_R2,
            "select" to KeyEvent.KEYCODE_BUTTON_SELECT,
            "start" to KeyEvent.KEYCODE_BUTTON_START,
            "l3" to KeyEvent.KEYCODE_BUTTON_THUMBL,
            "r3" to KeyEvent.KEYCODE_BUTTON_THUMBR,
            "up" to KeyEvent.KEYCODE_DPAD_UP,
            "down" to KeyEvent.KEYCODE_DPAD_DOWN,
            "left" to KeyEvent.KEYCODE_DPAD_LEFT,
            "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
            "guide" to KeyEvent.KEYCODE_BUTTON_MODE,
        )

        /** Android's own (Generic.kcm's) for a key nothing took. */
        val FALLBACKS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BUTTON_B to KeyEvent.KEYCODE_BACK,
        )
    }
}
