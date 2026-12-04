package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchLayoutTest {
    private val dpad = listOf(Button.UP, Button.DOWN, Button.LEFT, Button.RIGHT)
        .map { SystemButton(it, it.name) }

    /** The server's buttons for a system (SovEmu.Controllers' `labels`), D-pad first. */
    private fun buttons(vararg pairs: Pair<Button, String>) =
        dpad + pairs.map { SystemButton(it.first, it.second) }

    private val TouchLayout.faceLabels get() = face.map { it.key.label }
    private val TouchLayout.metaLabels get() = meta.map { it.label }

    @Test
    fun theNesHasTwoButtonsInARowAndNoShoulders() {
        val nes = TouchLayouts.of(
            "nes",
            buttons(
                Button.A to "A",
                Button.B to "B",
                Button.START to "Start",
                Button.SELECT to "Select",
            ),
        )
        assertEquals(listOf("B", "A"), nes.faceLabels)
        assertEquals(listOf(0f, 0f), nes.face.map { it.row })
        assertTrue(nes.left.isEmpty() && nes.right.isEmpty())
        assertEquals(listOf("Select", "Start"), nes.metaLabels)
    }

    @Test
    fun theSnesHasItsDiamondAndShoulders() {
        val snes = TouchLayouts.of(
            "snes",
            buttons(
                Button.A to "A",
                Button.B to "B",
                Button.X to "X",
                Button.Y to "Y",
                Button.L to "L",
                Button.R to "R",
                Button.START to "Start",
                Button.SELECT to "Select",
            ),
        )
        assertEquals(setOf("X", "Y", "A", "B"), snes.faceLabels.toSet())
        assertEquals(listOf("L"), snes.left.map { it.label })
        assertEquals(listOf("R"), snes.right.map { it.label })
        assertEquals(3f, snes.faceCols)
        assertEquals(3f, snes.faceRows)
    }

    @Test
    fun theMegaDrivesSixAreFaceButtonsWithTheirOwnLabels() {
        val md = TouchLayouts.of(
            "megadrive",
            buttons(
                Button.Y to "A",
                Button.B to "B",
                Button.A to "C",
                Button.L to "X",
                Button.X to "Y",
                Button.R to "Z",
                Button.START to "Start",
                Button.SELECT to "Mode",
            ),
        )
        // X Y Z over A B C, and L and R are never shoulders here.
        assertEquals(listOf("X", "Y", "Z", "A", "B", "C"), md.faceLabels)
        assertTrue(md.left.isEmpty() && md.right.isEmpty())
        assertEquals(listOf("Mode", "Start"), md.metaLabels)
    }

    @Test
    fun aButtonTheTemplateDoesNotPlaceGoesInTheCentreRow() {
        val psx = TouchLayouts.of(
            "psx",
            buttons(
                Button.B to "✕",
                Button.A to "○",
                Button.Y to "□",
                Button.X to "△",
                Button.L to "L1",
                Button.R to "R1",
                Button.L2 to "L2",
                Button.R2 to "R2",
                Button.L3 to "L3",
                Button.R3 to "R3",
                Button.START to "Start",
                Button.SELECT to "Select",
            ),
        )
        assertEquals(listOf("L2", "L1"), psx.left.map { it.label })
        assertEquals(listOf("R2", "R1"), psx.right.map { it.label })
        assertEquals(listOf("Select", "Start", "L3", "R3"), psx.metaLabels)
    }

    @Test
    fun aButtonTheSystemLacksIsNotShown() {
        // The Master System has no Select: its template's row has only Pause.
        val sms = TouchLayouts.of(
            "mastersystem",
            buttons(Button.B to "1", Button.A to "2", Button.START to "Pause"),
        )
        assertEquals(listOf("1", "2"), sms.faceLabels)
        assertEquals(listOf("Pause"), sms.metaLabels)
    }

    @Test
    fun beforeTheLabelsLoadTheTemplateShowsRetroPadNames() {
        val nes = TouchLayouts.of("nes", null)
        assertEquals(listOf("B", "A"), nes.faceLabels)
        assertEquals(listOf("Select", "Start"), nes.metaLabels)
    }

    @Test
    fun anUnknownSystemGetsAModernPad() {
        val pad = TouchLayouts.of("unknown", null)
        assertEquals(4, pad.face.size)
        assertEquals(listOf("L2", "L"), pad.left.map { it.label })
    }
}
