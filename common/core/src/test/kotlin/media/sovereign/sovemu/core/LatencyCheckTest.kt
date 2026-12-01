package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** *Check latency* times the gaps between a moving stick's reports, and says what they mean. */
class LatencyCheckTest {
    private fun check(vararg gaps: Long, start: Long = 1_000): LatencyCheck {
        val check = LatencyCheck()
        var t = start
        check.add(t, 2)
        for (gap in gaps) {
            t += gap
            check.add(t, 2)
        }
        return check
    }

    @Test
    fun `a report every 8 ms is good`() {
        val result = check(*LongArray(100) { 8 }).result()!!
        assertEquals(8.0, result.typicalMs, 0.01)
        assertEquals(8, result.worstMs)
        assertEquals(LatencyCheck.Verdict.Good, result.verdict)
        assertEquals("Good: a report about every 8 ms.", result.summary(ClientKind.TV))
        assertEquals("Longest gap 8 ms · reaching the app 2 ms · 101 reports.", result.detail)
    }

    @Test
    fun `a report every 15 ms is ok, every 30 ms slow and says what may help`() {
        assertEquals(LatencyCheck.Verdict.Ok, check(*LongArray(60) { 15 }).result()!!.verdict)
        val slow = check(*LongArray(60) { 30 }).result()!!
        assertEquals(LatencyCheck.Verdict.Slow, slow.verdict)
        val summary = slow.summary(ClientKind.TV)
        assertTrue(summary.startsWith("Slow: a report only about every 30 ms. "))
        assertTrue(summary.contains("USB receiver"))
        assertTrue(summary.contains("a clear line of sight to this TV"))
    }

    @Test
    fun `a fast controller's reports that share a millisecond still time right`() {
        // 4 ms reports stamped in whole milliseconds, some landing on the same one.
        val result = check(*LongArray(200) { if (it % 2 == 0) 0 else 8 }).result()!!
        assertEquals(4.0, result.typicalMs, 0.01)
    }

    @Test
    fun `the stick resting between movements is not counted as the link`() {
        val gaps = LongArray(40) { 10 } + longArrayOf(800) + LongArray(40) { 10 }
        val result = check(*gaps).result()!!
        assertEquals(10.0, result.typicalMs, 0.01)
        assertEquals(10, result.worstMs)
    }

    @Test
    fun `the worst gap is the 95th percentile, so one hiccup doesn't make it`() {
        val gaps = LongArray(99) { 8 } + longArrayOf(60)
        assertEquals(8, check(*gaps).result()!!.worstMs)
    }

    @Test
    fun `too little movement gives no result`() {
        assertNull(check(*LongArray(10) { 8 }).result())
        assertNull(LatencyCheck().result())
    }

    @Test
    fun `the check runs its course from the first report`() {
        val check = LatencyCheck()
        assertFalse(check.done(5_000))
        check.add(1_000)
        assertFalse(check.done(3_999))
        assertTrue(check.done(1_000 + LatencyCheckDefaults.DURATION_MS))
    }

    @Test
    fun `the help says the numbers are rough and that it needs an analog stick`() {
        val help = LatencyCheck.help(ClientKind.Phone)
        assertTrue(help.startsWith("Rough numbers."))
        assertTrue(help.contains("sends its state to this phone,"))
        assertTrue(help.contains("needs an analog stick or trigger"))
        assertTrue(help.contains("Buttons and the D-pad only send when pressed"))
    }
}
