package media.sovereign.sovemu.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

/** The focus halo's measures, against what the layouts around it allow. */
class FocusHaloTest {
    /**
     * A lazy row or grid clips what an item draws more than 15dp outside it across the list: a
     * wider halo would be cut off flat along the top and bottom of a focused card in Home's rows.
     */
    @Test
    fun theHaloFitsInsideWhatALazyListLetsAnItemDraw() {
        assertTrue(FocusHalo.Reach <= 15.dp)
        // The gap keeps the ring apart from the control: without it, the ring meets light art.
        assertTrue(FocusHalo.Gap > 0.dp)
    }
}
