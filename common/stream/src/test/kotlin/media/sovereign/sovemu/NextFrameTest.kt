package media.sovereign.sovemu

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextFrameTest {
    private val next = NextFrame<String>()
    private val copied = mutableListOf<String>()
    private val released = mutableListOf<String>()

    private fun offer(frame: String) = next.offer({ "$frame copy".also { copied += it } }) {
        released += it
    }

    @Test
    fun framesAreNotCopiedWhileNobodyWaits() {
        offer("1")
        offer("2")
        assertEquals(emptyList<String>(), copied)
    }

    @Test
    fun theOneWaitingGetsACopyOfTheNextFrameOnly() = runTest {
        val taken = async { next.take(250) }
        runCurrent()
        offer("1")
        offer("2")
        assertEquals("1 copy", taken.await())
        assertEquals(listOf("1 copy"), copied)
        assertEquals(emptyList<String>(), released)
    }

    @Test
    fun noFrameInTimeIsNoneAndALaterFrameIsNotCopied() = runTest {
        val taken = async { next.take(250) }
        advanceTimeBy(251)
        assertNull(taken.await())
        offer("late")
        assertEquals(emptyList<String>(), copied)
    }

    @Test
    fun aCopyThatArrivesAfterTheWaitWasCancelledIsLetGo() = runTest {
        val taken = async { next.take(250) }
        runCurrent()
        // The copy is made, then the wait ends before the copy is handed over.
        next.offer({
            taken.cancel()
            "1 copy"
        }) { released += it }
        assertEquals(listOf("1 copy"), released)
    }

    @Test
    fun aFrameThatCannotBeCopiedEndsTheWaitWithNone() = runTest {
        val taken = async { next.take(250) }
        runCurrent()
        next.offer({ null }) { released += it }
        assertNull(taken.await())
    }
}
