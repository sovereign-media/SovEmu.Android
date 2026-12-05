package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchPadTest {
    // A Pixel held sideways: 916 by 412 dp.
    private val nes = TouchGeometry.of(TouchLayouts.of("nes", null), 916f, 412f)
    private val snes = TouchGeometry.of(TouchLayouts.of("snes", null), 916f, 412f)

    private fun TouchGeometry.at(b: Button) = buttons.first { it.key.button == b }.rect

    @Test
    fun `the clusters sit in the bottom corners and the shoulders in the top ones`() {
        assertEquals(TouchRect(28f, 412f - 22f - 156f, 156f, 156f), snes.dpad)
        // The diamond's right button touches the right margin, its bottom one the foot.
        assertEquals(916f - 28f, snes.at(Button.A).let { it.x + it.w })
        assertEquals(412f - 22f, snes.at(Button.B).let { it.y + it.h })
        assertEquals(TouchRect(28f, 16f, 96f, 40f), snes.at(Button.L))
        assertEquals(916f - 28f - 96f, snes.at(Button.R).x)
        // Select and Start, centred along the bottom.
        val select = snes.at(Button.SELECT)
        val start = snes.at(Button.START)
        assertEquals(916f / 2, (select.x + start.x + start.w) / 2, 0.01f)
    }

    @Test
    fun `sliding off a button lets go of it, and sliding onto another presses it`() {
        val fingers = TouchFingers(nes)
        val b = nes.at(Button.B)
        val a = nes.at(Button.A)
        assertEquals(setOf(Button.B), fingers.down(1, b.cx, b.cy))
        // Off every button, up into the picture: nothing is held.
        assertEquals(emptySet<Button>(), fingers.move(1, b.cx, b.y - 60f))
        // Onto A without lifting: A is held.
        assertEquals(setOf(Button.A), fingers.move(1, a.cx, a.cy))
        assertEquals(emptySet<Button>(), fingers.up(1))
    }

    @Test
    fun `a touch in the gap between two buttons in a row presses both`() {
        val fingers = TouchFingers(nes)
        val b = nes.at(Button.B)
        val gap = b.x + b.w + (TouchGeometry.STEP - TouchGeometry.FACE) / 2
        assertEquals(setOf(Button.B, Button.A), fingers.down(1, gap, b.cy))
    }

    @Test
    fun `the D-pad reads eight directions from the thumb's angle, and none in its centre`() {
        val fingers = TouchFingers(snes)
        val c = snes.dpad
        assertEquals(emptySet<Button>(), fingers.down(1, c.cx + 5f, c.cy))
        assertEquals(setOf(Button.UP), fingers.move(1, c.cx, c.cy - 50f))
        assertEquals(setOf(Button.UP, Button.RIGHT), fingers.move(1, c.cx + 40f, c.cy - 40f))
        assertEquals(setOf(Button.RIGHT), fingers.move(1, c.cx + 50f, c.cy))
        assertEquals(setOf(Button.DOWN, Button.LEFT), fingers.move(1, c.cx - 40f, c.cy + 40f))
    }

    @Test
    fun `a thumb that rolls off the D-pad keeps steering it until it lifts`() {
        val fingers = TouchFingers(snes)
        val c = snes.dpad
        fingers.down(1, c.cx + 50f, c.cy)
        // Well past the cross, over the picture: still right, never a button there.
        assertEquals(setOf(Button.RIGHT), fingers.move(1, c.cx + 200f, c.cy + 10f))
        assertEquals(emptySet<Button>(), fingers.up(1))
    }

    @Test
    fun `two thumbs hold their own buttons, and one lifting leaves the other's`() {
        val fingers = TouchFingers(snes)
        val c = snes.dpad
        val y = snes.at(Button.Y)
        fingers.down(1, c.cx - 50f, c.cy)
        assertEquals(setOf(Button.LEFT, Button.Y), fingers.down(2, y.cx, y.cy))
        assertEquals(setOf(Button.Y), fingers.up(1))
        assertTrue(fingers.clear().isEmpty())
    }
}
