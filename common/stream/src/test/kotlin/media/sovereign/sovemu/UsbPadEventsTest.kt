package media.sovereign.sovemu

import android.view.KeyEvent
import media.sovereign.sovemu.core.UsbPadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A USB pad moves through the menus as a real pad does, through Android's input: its left stick
 * as the D-pad.
 */
@RunWith(RobolectricTestRunner::class)
class UsbPadEventsTest {
    private var now = 1_000L
    private var direct = false
    private val injected = mutableListOf<KeyEvent>()
    private val given = mutableListOf<KeyEvent>()

    /** Timers waiting: when each runs, and what. */
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()

    private val events = UsbPadEvents(
        keys = {
            given += it
            true
        },
        motion = { false },
        direct = { direct },
        inject = { injected += it },
        after = { delay, block ->
            val timer = (now + delay) to block
            timers += timer
            ({ timers.remove(timer) })
        },
        clock = { now },
        repeatTimeoutMs = 400,
        repeatDelayMs = 50,
    )

    private fun stick(x: Float, y: Float) = events.changed(1, UsbPadState(lx = x, ly = y), now)

    /** Moves time on [ms], running each timer as its moment comes. */
    private fun advance(ms: Long) {
        val until = now + ms
        while (true) {
            val next = timers.filter { it.first <= until }.minByOrNull { it.first } ?: break
            timers.remove(next)
            now = next.first
            next.second()
        }
        now = until
    }

    private fun List<KeyEvent>.described() = map {
        "${if (it.action == KeyEvent.ACTION_DOWN) "down" else "up"} ${it.keyCode} ${it.repeatCount}"
    }

    @Test
    fun inTheMenusTheStickPressesTheDpadAndRepeatsWhileHeld() {
        stick(0f, 0.9f)
        advance(400 + 50 * 2)
        stick(0f, 0.1f)
        val down = KeyEvent.KEYCODE_DPAD_DOWN
        assertEquals(
            listOf("down $down 0", "down $down 1", "down $down 2", "down $down 3", "up $down 0"),
            injected.described(),
        )
        assertTrue("let go: no repeat left waiting", timers.isEmpty())
        assertTrue(given.isEmpty())
    }

    @Test
    fun swingingTheStickRoundLetsGoOfOneDirectionAndPressesTheNext() {
        stick(0f, -0.9f)
        stick(0.9f, 0f)
        val up = KeyEvent.KEYCODE_DPAD_UP
        val right = KeyEvent.KEYCODE_DPAD_RIGHT
        assertEquals(listOf("down $up 0", "up $up 0", "down $right 0"), injected.described())
    }

    @Test
    fun aGameReadsTheStickItself() {
        direct = true
        stick(0f, 0.9f)
        advance(1_000)
        assertTrue(injected.isEmpty() && given.isEmpty() && timers.isEmpty())
    }

    @Test
    fun aGameStartingUnderAHeldStickLetsGoOfItsKey() {
        stick(-0.9f, 0f)
        direct = true
        advance(400)
        val left = KeyEvent.KEYCODE_DPAD_LEFT
        assertEquals(listOf("down $left 0", "up $left 0"), injected.described())
        assertTrue(timers.isEmpty())
    }

    /**
     * In the menus every button goes through Android's input, never straight to the activity:
     * only input Android sees resets the device's screensaver and sleep timers, and the menus no
     * longer hold the screen on, so a press given straight to the activity would let the TV sleep
     * under someone browsing with a wired pad.
     */
    @Test
    fun inTheMenusEveryButtonGoesThroughAndroid() {
        val buttons = listOf("south", "east", "start", "up", "down", "left", "right", "guide")
        for (button in buttons) {
            events.changed(1, UsbPadState(held = setOf(button)), now)
            events.changed(1, UsbPadState(), now)
        }
        assertTrue("nothing given straight to the activity", given.isEmpty())
        assertEquals(buttons.size * 2, injected.size)
        // As Android translates a real pad's: A clicks, B is Back.
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, injected[0].keyCode)
        assertEquals(KeyEvent.KEYCODE_BACK, injected[2].keyCode)
    }

    @Test
    fun aPadUnpluggedWithTheStickHeldLetsGo() {
        stick(0.9f, 0f)
        events.gone(1)
        val right = KeyEvent.KEYCODE_DPAD_RIGHT
        assertEquals(listOf("down $right 0", "up $right 0"), injected.described())
        assertTrue(timers.isEmpty())
    }
}
