package media.sovereign.sovemu

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs
import media.sovereign.sovemu.core.UsbPadState

/**
 * A USB pad's state ([UsbControllers]) as the key and motion events Android would have sent for
 * it, given to the activity as its own ([keys], [motion]): the game, the remap screen, the
 * screensaver and the menus then take a USB pad exactly as any other. Android's own fallbacks
 * are done here too, which it gives only to a real device's keys: A that nothing took is the
 * D-pad's centre (a click), B is Back.
 */
class UsbPadEvents(
    private val keys: (KeyEvent) -> Boolean,
    private val motion: (MotionEvent) -> Boolean,
) {
    private class Pad(var state: UsbPadState, val downTime: Long) {
        /** Keys whose press went to a fallback: their release goes there too. */
        val fallen = HashMap<Int, Int>()
    }

    private val pads = HashMap<Int, Pad>()

    /** Pad [id]'s new [state]: a key event for each input pressed or let go, a motion for the sticks. */
    fun changed(id: Int, state: UsbPadState) {
        val now = SystemClock.uptimeMillis()
        val pad = pads.getOrPut(id) { Pad(UsbPadState(), now) }
        val before = pad.state
        pad.state = state
        for (input in before.held - state.held) key(id, pad, input, down = false, now)
        for (input in state.held - before.held) key(id, pad, input, down = true, now)
        if (axesMoved(before, state)) {
            val event = axes(id, pad, state, now)
            try {
                motion(event)
            } finally {
                event.recycle()
            }
        }
    }

    /** Pad [id] is gone: lets go of whatever it held. */
    fun gone(id: Int) {
        val pad = pads[id] ?: return
        changed(id, UsbPadState())
        pads.remove(id)
        pad.fallen.clear()
    }

    private fun key(id: Int, pad: Pad, input: String, down: Boolean, now: Long) {
        val code = KEYS[input] ?: return
        val action = if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        if (!down) {
            pad.fallen.remove(code)?.let { fallback ->
                keys(event(id, now, action, fallback))
                return
            }
        }
        if (keys(event(id, now, action, code)) || !down) return
        val fallback = FALLBACKS[code] ?: return
        pad.fallen[code] = fallback
        keys(event(id, now, action, fallback))
    }

    private fun event(id: Int, now: Long, action: Int, code: Int) = KeyEvent(
        now, now, action, code, 0, 0, id, 0, 0, InputDevice.SOURCE_GAMEPAD,
    )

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
