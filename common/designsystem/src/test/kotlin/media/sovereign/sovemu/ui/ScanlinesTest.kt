package media.sovereign.sovemu.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

/** The menus' scan lines: a dark row every 3 physical pixels, each exactly one pixel row. */
class ScanlinesTest {
    @Test
    fun aRowEveryThreePixelsCentredOnItsPixelRow() {
        val rows = scanlineRows(width = 100f, height = 10f)
        // Rows 0, 3, 6 and 9: a start and an end each, across the whole width.
        assertEquals(
            listOf(0.5f, 0.5f, 3.5f, 3.5f, 6.5f, 6.5f, 9.5f, 9.5f),
            rows.map { it.y },
        )
        assertEquals(Offset(0f, 0.5f), rows[0])
        assertEquals(Offset(100f, 0.5f), rows[1])
    }

    /** At 1080p the menus draw 360 rows: a third of the screen, where the tile blended it all. */
    @Test
    fun aFullHdScreenHas360Rows() {
        assertEquals(360, scanlineRows(1920f, 1080f).size / 2)
    }
}
