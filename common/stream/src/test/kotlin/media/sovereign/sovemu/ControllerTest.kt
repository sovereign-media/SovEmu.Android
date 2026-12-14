package media.sovereign.sovemu

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import media.sovereign.sovemu.core.Button
import media.sovereign.sovemu.core.InputMixer
import media.sovereign.sovemu.core.UsbPadKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ControllerTest {
    /** An ID no device has: what a pad's last events carry once it has reconnected as another. */
    private val gone = 4242

    @Test
    fun aButtonFromADeviceAndroidNoLongerKnowsAddsNoController() {
        assertNull(InputDevice.getDevice(gone))
        val controller = Controller()
        val press = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0, 0, gone, 0)

        assertFalse(controller.onKey(press))
        assertTrue(controller.devices.value.isEmpty())
        assertFalse(controller.mixer.isPad(gone))
    }

    @Test
    fun aStickFromADeviceAndroidNoLongerKnowsAddsNoController() {
        val controller = Controller()
        val move = MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, 0.5f, 0.5f, 0).apply {
            source = InputDevice.SOURCE_JOYSTICK
        }
        // Robolectric's events come from device 0, which no device has either.
        assertNull(InputDevice.getDevice(move.deviceId))

        assertFalse(controller.onMotion(move))
        assertTrue(controller.devices.value.isEmpty())
    }

    /** A pad the app reads itself: connected without Android knowing it, as a test can. */
    private val pad = -5

    private fun padController() = Controller().apply {
        connectUsb(pad, "Pad", UsbPadKind.XBOX_360)
    }

    private fun key(action: Int, code: Int, device: Int, flags: Int = 0) =
        KeyEvent(0, 0, action, code, 0, 0, device, 0, flags, InputDevice.SOURCE_GAMEPAD)

    private fun Controller.pumpRead() = InputMixer.Snapshot().also(::read).ports[0]

    @Test
    fun aPadsBackIsItsSelectAndAnyoneElsesIsTheSystems() {
        val controller = padController()
        assertTrue(controller.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, pad)))
        assertEquals(Button.SELECT.bit, controller.mixer.read().ports[0])
        assertTrue(controller.onKey(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, pad)))
        assertEquals(0, controller.mixer.read().ports[0])

        assertFalse(
            "a remote's or keyboard's Back opens the menu",
            controller.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, gone)),
        )
        assertFalse(
            "Android's fallback Back for an unhandled B",
            controller.onKey(
                key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, pad, KeyEvent.FLAG_FALLBACK),
            ),
        )
    }

    @Test
    fun aPadsBackAndStartOpenTheMenu() {
        val controller = padController()
        controller.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, pad))
        controller.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_START, pad))
        assertTrue(controller.mixer.read().menu)
        assertEquals("kept from the game", 0, controller.mixer.read().ports[0])
    }

    @Test
    fun aHatTapInsideOneBatchedEventIsStillAPress() {
        val controller = padController()
        val coords = MotionEvent.PointerCoords()
        val props = MotionEvent.PointerProperties().apply { id = 0 }
        // Left on the hat, then let go, both before the event was dispatched.
        coords.setAxisValue(MotionEvent.AXIS_HAT_X, -1f)
        val event = MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_MOVE, 1, arrayOf(props), arrayOf(coords),
            0, 0, 1f, 1f, pad, 0, InputDevice.SOURCE_JOYSTICK, 0,
        )
        coords.setAxisValue(MotionEvent.AXIS_HAT_X, 0f)
        event.addBatch(8, arrayOf(coords), 0)
        assertEquals(1, event.historySize)

        assertTrue(controller.onMotion(event))
        assertEquals("let go by the current sample", 0, controller.mixer.read().ports[0])
        assertEquals("pressed in the history", Button.LEFT.bit, controller.pumpRead())
        assertEquals(0, controller.pumpRead())
    }
}
