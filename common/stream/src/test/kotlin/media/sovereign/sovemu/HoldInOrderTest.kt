package media.sovereign.sovemu

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HoldInOrderTest {
    @Test
    fun theGameIsToldToPauseBeforeThePictureIsCopied() {
        val steps = mutableListOf<String>()
        val frame = runBlocking {
            StreamView.holdInOrder(
                grab = {
                    steps += "grab"
                    "picture"
                },
                captured = { steps += "pause" },
                copy = { p: String ->
                    steps += "copy"
                    "$p copied"
                },
                discard = { steps += "discard" },
                convert = Dispatchers.Unconfined,
            )
        }
        // The pause waited on the copy, while the menu was already up (#187).
        assertEquals(listOf("grab", "pause", "copy", "discard"), steps)
        assertEquals("picture copied", frame)
    }

    @Test
    fun noPictureMeansNothingToCopyOrLetGoOf() {
        val steps = mutableListOf<String>()
        val frame = runBlocking {
            StreamView.holdInOrder(
                grab = { null },
                captured = { steps += "pause" },
                copy = { p: String ->
                    steps += "copy"
                    p
                },
                discard = { steps += "discard" },
                convert = Dispatchers.Unconfined,
            )
        }
        // The player pauses the game itself when no picture came.
        assertEquals(emptyList<String>(), steps)
        assertNull(frame)
    }

    @Test
    fun aCancelledCopyStillLetsThePictureGo() {
        val steps = mutableListOf<String>()
        try {
            runBlocking {
                StreamView.holdInOrder(
                    grab = { "picture" },
                    captured = { steps += "pause" },
                    copy = { _: String -> throw CancellationException("menu closed") },
                    discard = { steps += "discard" },
                    convert = Dispatchers.Unconfined,
                )
            }
        } catch (_: CancellationException) {
        }
        assertEquals(listOf("pause", "discard"), steps)
    }
}
