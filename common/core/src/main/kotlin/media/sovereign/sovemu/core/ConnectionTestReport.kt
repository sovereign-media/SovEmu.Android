package media.sovereign.sovemu.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// The connection test (SovEmu#395, SovEmu's docs/GAMEPLAY.md section 9) without the WebRTC:
// the pings' round trips, the result's rows and the screen's words, as SovEmu.Web's
// lib/connectionTest.ts and components/ConnectionTest.tsx, with the same names and cases. The
// peer itself is `:common:stream`'s `ConnectionTestPeer`.

/** What a finished test found: the worker's last `link`, its verdict, and the pings. */
data class TestReport(
    /** The check as the worker last reported it; null from a worker that sends none. */
    val link: Protocol.Link?,
    /** The server's verdict; null from a worker that gives none. */
    val verdict: Protocol.TestResult?,
    /** The median round trip of the pings that came back, and the jitter, ms. */
    val rttMs: Double,
    val jitterMs: Double,
    val sent: Int,
    val lost: Int,
)

/** A test's outcome: its report, or why it did not finish, in words to show. */
sealed interface ConnectionResult {
    data class Ok(val report: TestReport) : ConnectionResult

    data class Failed(val reason: String) : ConnectionResult
}

/** How a run is getting on: connecting, then measuring, with the check's reports as they come. */
data class TestProgress(val measuring: Boolean, val link: Protocol.Link?) {
    /**
     * How far the run has got, 0 to 1, for its progress bar: connecting takes the first tenth,
     * the server's check most of the rest (its time against its budget, from `link`), and the
     * last pings, once the check is done, the end. A check that stops early (at the ceiling)
     * jumps ahead.
     */
    val fraction: Float
        get() {
            if (!measuring) return CONNECTING
            val link = link ?: return MEASURING
            if (link.state == Protocol.Link.DONE) return CHECKED
            if (link.budgetMs <= 0) return MEASURING
            val checked = (link.elapsedMs.toFloat() / link.budgetMs).coerceIn(0f, 1f)
            return MEASURING + (CHECKED - MEASURING) * checked
        }

    private companion object {
        const val CONNECTING = 0.05f
        const val MEASURING = 0.1f
        const val CHECKED = 0.95f
    }
}

/** The pings' round trips: sent and received by sequence number, on one clock (ms). */
class PingMeter {
    private val sentAt = mutableListOf<Double>()
    private val rtts = mutableListOf<Double>()

    /** The sequence number of the next ping, sent [at]. */
    fun send(at: Double): Int {
        sentAt += at
        return sentAt.lastIndex
    }

    /** A ping came back [at]. One that is not ours, already back, or past its wait is ignored. */
    fun received(text: String, at: Double) {
        val seq = text.trim().toIntOrNull() ?: return
        val sent = sentAt.getOrNull(seq) ?: return
        if (sent.isNaN() || at - sent > ECHO_WAIT_MS) return
        sentAt[seq] = Double.NaN
        rtts += at - sent
    }

    val sent: Int get() = sentAt.size
    val back: Int get() = rtts.size

    /** Whether every ping has come back or had its [ECHO_WAIT_MS], by [now]. */
    fun settled(now: Double): Boolean = sentAt.none { !it.isNaN() && now - it < ECHO_WAIT_MS }

    fun report(link: Protocol.Link?, verdict: Protocol.TestResult?) = TestReport(
        link,
        verdict,
        rttMs = median(rtts),
        jitterMs = jitter(rtts),
        sent = sent,
        lost = sent - back,
    )

    companion object {
        /** How long a ping gets to come back before it counts as lost. */
        const val ECHO_WAIT_MS = 2000.0

        /** Pings go this often, until the verdict is in. */
        const val PING_EVERY_MS = 100L

        /** The fewest pings the round trip is timed on. */
        const val MIN_PINGS = 10

        /** After connecting, how long the verdict may take (the check runs for at most 10 s). */
        const val VERDICT_WAIT_MS = 15_000L
    }
}

/** The middle value (the upper of the two middle ones), or NaN for none: the web's `median`. */
private fun median(values: List<Double>): Double =
    if (values.isEmpty()) Double.NaN else values.sorted()[values.size / 2]

/** The mean difference between consecutive round trips, in the order taken (RFC 3550's). */
fun jitter(rtts: List<Double>): Double {
    if (rtts.size < 2) return Double.NaN
    return rtts.zipWithNext { a, b -> abs(b - a) }.average()
}

/** A round trip or jitter: one decimal under 10 ms, whole from 10. */
private fun ms(x: Double): String = when {
    !x.isFinite() -> "–"
    x < 10 -> String.format(Locale.ROOT, "%.1f ms", x)
    else -> "${x.roundToLong()} ms"
}

/**
 * The rows a result shows, in order: the speed, the round trip and jitter, the pings, then where
 * the link goes, worded as the stats overlay's Network rows.
 */
fun reportRows(report: TestReport): List<Pair<String, String>> = buildList {
    val link = report.link
    val measured = link?.takeIf { it.state == Protocol.Link.DONE && it.estimateKbps > 0 }
    add("Speed" to (measured?.let { rateLabel(it.estimateKbps) } ?: "Not measured"))
    add("Round trip" to ms(report.rttMs))
    add("Jitter" to ms(report.jitterMs))
    add("Pings lost" to "${report.lost} of ${report.sent}")
    val path = link?.path ?: ""
    networkLabel(path)?.let { add("Network" to it) }
    if (path.isNotEmpty()) add("TURN server" to if (path.startsWith("relay")) "Yes" else "No")
    transportLabel(path)?.let { add("Transport" to it) }
    pathLabel(link)?.let { add("Path" to it) }
}

/** The connection test screen's words, the web client's. */
object ConnectionTestText {
    const val TITLE = "Connection test"
    const val HINT = "Measures how a game's stream reaches this device from the server."
    const val CONNECTING = "Connecting to a game port…"
    const val TEST = "Test connection"
    const val AGAIN = "Test again"
    const val TESTING = "Testing…"
    const val NO_ECHO = "Connected, but none of the pings came back."
    const val NOT_REACHED = "This device could not reach the game port, nor through the relay."

    /** While the server measures, with its estimate so far. */
    fun measuring(estimateKbps: Int): String =
        "Measuring the connection…" + if (estimateKbps > 0) " ${rateLabel(estimateKbps)}" else ""
}

/**
 * The STUN servers and the relay from `clientConfig.iceServers` (a JSON scalar of
 * `RTCIceServer`s): `urls` a string or a list. Anything else in it is left out.
 */
fun iceServersFromJson(value: Any?): List<IceServer> = (value as? List<*>).orEmpty().mapNotNull {
    val server = it as? Map<*, *> ?: return@mapNotNull null
    val urls = when (val u = server["urls"]) {
        is String -> listOf(u)
        is List<*> -> u.filterIsInstance<String>()
        else -> emptyList()
    }
    if (urls.isEmpty()) return@mapNotNull null
    IceServer(urls, server["username"] as? String, server["credential"] as? String)
}
