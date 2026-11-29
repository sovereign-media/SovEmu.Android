package media.sovereign.sovemu

import org.junit.Assert.assertEquals
import org.junit.Test

class HeldFrameTest {
    @Test
    fun blackAndWhiteKeepToTheLimitedRange() {
        assertEquals(16, HeldFrame.luma(0, 0, 0))
        assertEquals(235, HeldFrame.luma(255, 255, 255))
        // Grey has no colour.
        assertEquals(Pair(128, 128), HeldFrame.chroma(0f, 0f, 0f))
        assertEquals(Pair(128, 128), HeldFrame.chroma(255f, 255f, 255f))
    }

    @Test
    fun coloursGoWhereBt601PutsThem() {
        // Pure red: low U, the highest V; pure blue: the highest U.
        assertEquals(82, HeldFrame.luma(255, 0, 0))
        assertEquals(Pair(90, 240), HeldFrame.chroma(255f, 0f, 0f))
        assertEquals(Pair(240, 110), HeldFrame.chroma(0f, 0f, 255f))
    }
}
