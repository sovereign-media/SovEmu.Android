package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// SovEmu.Web's src/lib/connectionTest.test.ts, case for case.
class ConnectionTestReportTest {
    @Test
    fun `times the pings that come back, and counts the rest as lost`() {
        val meter = PingMeter()
        for (at in listOf(0.0, 100.0, 200.0, 300.0)) meter.send(at)
        meter.received("0", 20.0)
        meter.received("1", 130.0)
        meter.received("1", 140.0) // a duplicate is not a second round trip
        meter.received("3", 325.0)
        meter.received("2", 2300.0) // back after the 2 s it had: lost
        meter.received("nonsense", 50.0)
        val report = meter.report(null, null)
        assertEquals(25.0, report.rttMs, 0.0)
        assertEquals(7.5, report.jitterMs, 1e-9)
        assertEquals(4, report.sent)
        assertEquals(1, report.lost)
    }

    @Test
    fun `waits for each ping until it is back or its 2 s are up`() {
        val meter = PingMeter()
        meter.send(0.0)
        meter.send(100.0)
        meter.received("0", 10.0)
        assertFalse(meter.settled(500.0))
        assertTrue(meter.settled(2100.0))
    }

    @Test
    fun `measures jitter between consecutive round trips, as they were taken`() {
        assertEquals(10.0, jitter(listOf(10.0, 20.0, 10.0, 20.0)), 0.0)
        assertEquals(0.0, jitter(listOf(10.0, 10.0, 10.0)), 0.0)
        assertTrue(jitter(listOf(10.0)).isNaN())
    }

    @Test
    fun `shows the speed, the round trip and the path as the worker reports them`() {
        val link = Protocol.Link(
            state = Protocol.Link.DONE,
            elapsedMs = 1200,
            budgetMs = 5000,
            path = "direct",
            clientEnd = "nat",
            serverEnd = "public",
            estimateKbps = 18_200,
            startKbps = 12_500,
            rttMs = 21.0,
            stoppedBy = "ceiling",
        )
        assertEquals(
            listOf(
                "Speed" to "18.2 Mbit/s",
                "Round trip" to "23 ms",
                "Jitter" to "1.3 ms",
                "Pings lost" to "1 of 12",
                "Network" to "Remote",
                "TURN server" to "No",
                "Transport" to "UDP",
                "Path" to "STUN → public address",
            ),
            reportRows(TestReport(link, null, 23.4, 1.26, 12, 1)),
        )
        // An older worker sends no link: the round trip still shows, the speed is not measured.
        assertEquals(
            listOf(
                "Speed" to "Not measured",
                "Round trip" to "4.0 ms",
                "Jitter" to "–",
                "Pings lost" to "0 of 10",
            ),
            reportRows(TestReport(null, null, 4.0, Double.NaN, 10, 0)),
        )
    }

    @Test
    fun `reads the ice servers the server gives, leaving out what is not one`() {
        val servers = iceServersFromJson(
            listOf(
                mapOf("urls" to listOf("stun:stun.example.com:3478")),
                mapOf(
                    "urls" to "turn:games.example.com:3478?transport=udp",
                    "username" to "u",
                    "credential" to "c",
                ),
                mapOf("username" to "no urls"),
                "nonsense",
            ),
        )
        assertEquals(2, servers.size)
        assertEquals(listOf("turn:games.example.com:3478?transport=udp"), servers[1].urls)
        assertEquals("u" to "c", servers[1].username to servers[1].credential)
        assertTrue(iceServersFromJson(null).isEmpty())
    }

    @Test
    fun `the progress bar follows the phases and the server's check`() {
        val probing = Protocol.Link(
            state = Protocol.Link.PROBING,
            elapsedMs = 5000,
            budgetMs = 10_000,
        )
        assertEquals(0.05f, TestProgress(measuring = false, link = null).fraction, 1e-6f)
        assertEquals(0.1f, TestProgress(measuring = true, link = null).fraction, 1e-6f)
        assertEquals(0.525f, TestProgress(true, probing).fraction, 1e-6f)
        // Past its budget (a late report) it stops short of the end, which the pings fill.
        assertEquals(0.95f, TestProgress(true, probing.copy(elapsedMs = 12_000)).fraction, 1e-6f)
        assertEquals(
            0.95f,
            TestProgress(true, probing.copy(state = Protocol.Link.DONE)).fraction,
            1e-6f,
        )
        // An older worker gives no budget: the bar holds where measuring starts.
        assertEquals(0.1f, TestProgress(true, probing.copy(budgetMs = 0)).fraction, 1e-6f)
    }

    @Test
    fun `says what it measures while it measures`() {
        assertEquals("Measuring the connection…", ConnectionTestText.measuring(0))
        assertEquals("Measuring the connection… 7.4 Mbit/s", ConnectionTestText.measuring(7400))
    }
}
