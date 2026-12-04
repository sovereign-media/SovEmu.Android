package media.sovereign.sovemu.core

import java.util.Locale
import kotlin.math.roundToLong

// Where this client's link goes and how it was measured (#243), as the web client's
// (SovEmu.Web/src/lib/link.ts) and worded the same: the stats overlay's Network rows and the
// loading screen's "Home network" / "Remote", all from the worker's `link` (SovEmu#393).

/**
 * One end of the selected ICE candidate pair, as WebRTC's stats report it (`local-candidate`,
 * `remote-candidate`): [type] `host`, `srflx`, `prflx` or `relay`; [protocol] the transport to
 * the peer; [relayProtocol] the transport to the TURN server, for a local relay candidate.
 */
data class Candidate(
    val type: String,
    val protocol: String? = null,
    val relayProtocol: String? = null,
) {
    val relayed: Boolean get() = type == "relay"
}

private val CLIENT_ENDS = mapOf("host" to "host", "nat" to "STUN", "relay" to "relay")
private val SERVER_ENDS = mapOf("host" to "host", "public" to "public address", "relay" to "relay")

/**
 * `STUN → public address`, `host → host`, `relay`: the selected pair's ends, as the worker sees
 * them (`link`'s `client_end` and `server_end`). Not WebRTC's candidate types: its view of the
 * server's end named a public address `host` (SovEmu.Android#194).
 */
fun pathLabel(link: Protocol.Link?): String? {
    val client = CLIENT_ENDS[link?.clientEnd] ?: return null
    val server = SERVER_ENDS[link?.serverEnd] ?: return null
    return if (client == "relay" && server == "relay") "relay" else "$client → $server"
}

/** `UDP`, or `UDP to the relay` / `TCP to the relay`, from the worker's `link.path`. */
fun transportLabel(path: String): String? = when (path) {
    "" -> null
    "relay-udp" -> "UDP to the relay"
    "relay-tcp" -> "TCP to the relay"
    else -> "UDP"
}

/** The loading screen's word for where the player is: `Home network` on `lan`, else `Remote`. */
fun networkLabel(path: String): String? = when (path) {
    "" -> null
    "lan" -> "Home network"
    else -> "Remote"
}

/** `18.2 Mbit/s`, or `850 kbit/s` under a megabit. */
fun rateLabel(kbps: Int): String = if (kbps >= 1000) {
    String.format(Locale.ROOT, "%.1f Mbit/s", kbps / 1000.0)
} else {
    "${kbps.toDouble().roundToLong()} kbit/s"
}

private val STOPPED = mapOf(
    "ceiling" to "reached the ceiling",
    "steady" to "settled",
    "trouble" to "the link filled",
    "budget" to "out of time",
    "unavailable" to "could not measure",
    "off" to "turned off",
)

/** `18.2 Mbit/s in 0.6 s (reached the ceiling)`, `not measured`. */
fun measuredLabel(link: Protocol.Link?): String {
    if (link == null || !link.done || link.stoppedBy == "off" ||
        link.stoppedBy == "unavailable" || link.estimateKbps == 0
    ) {
        return if (link?.stoppedBy == "off") "not measured (turned off)" else "not measured"
    }
    val why = STOPPED[link.stoppedBy] ?: link.stoppedBy
    val seconds = String.format(Locale.ROOT, "%.1f", link.elapsedMs / 1000.0)
    return "${rateLabel(link.estimateKbps)} in $seconds s ($why)"
}

/**
 * The stats overlay's Network rows: where the link goes and through what, as the worker sees
 * it, then what it measured before the stream started and estimates now.
 */
fun networkRows(link: Protocol.Link?, estimateKbps: Int): List<Pair<String, String>> = buildList {
    val path = link?.path ?: ""
    networkLabel(path)?.let { add("Network" to it) }
    if (path.isNotEmpty()) add("TURN server" to if (path.startsWith("relay")) "Yes" else "No")
    transportLabel(path)?.let { add("Transport" to it) }
    pathLabel(link)?.let { add("Path" to it) }
    add("Measured at start" to measuredLabel(link))
    if (link != null && link.done && link.startKbps != 0) {
        add("Started at" to rateLabel(link.startKbps))
    }
    if (estimateKbps != 0) add("Estimate now" to rateLabel(estimateKbps))
}
