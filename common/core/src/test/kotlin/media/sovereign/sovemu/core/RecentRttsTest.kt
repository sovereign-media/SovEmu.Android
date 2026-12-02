package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentRttsTest {
    @Test
    fun `keeps the most recent, oldest first`() {
        val rtts = RecentRtts(capacity = 3)
        assertEquals(emptyList<Long>(), rtts.toList())
        (1L..5L).forEach(rtts::add)
        assertEquals(listOf(3L, 4L, 5L), rtts.toList())
    }

    @Test
    fun `keeps sixty by default`() {
        val rtts = RecentRtts()
        repeat(100) { rtts.add(it.toLong()) }
        assertEquals(60, rtts.toList().size)
    }

    @Test
    fun `an ack's round trip wraps with the clock, and ten seconds or more is ignored`() {
        val rtts = RecentRtts()
        rtts.ack(sentMs = 1_000, nowMs = 1_021)
        // Sent just before the 32-bit clock wrapped.
        rtts.ack(sentMs = 0xffff_fff0L, nowMs = 4)
        rtts.ack(sentMs = 0, nowMs = RecentRtts.MAX_MS)
        rtts.ack(sentMs = 50, nowMs = 40)
        assertEquals(listOf(21L, 20L), rtts.toList())
    }
}
