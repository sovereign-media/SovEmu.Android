package media.sovereign.sovemu.core

/**
 * The most recent input round trips (ms), as acks bring them: a fixed ring, written for every
 * ack (up to once a frame) without boxing a number, and read once a second for the stats.
 */
class RecentRtts(private val capacity: Int = 60) {
    /**
     * The round trip from an ack: [nowMs] less its echoed [sentMs], both on the 32-bit
     * `client_time_ms` clock (so modulo 2³²). A sample of [MAX_MS] or more is not a round trip
     * (a clock that wrapped, an echo of another connection's time), and is ignored.
     */
    fun ack(sentMs: Long, nowMs: Long) {
        val rtt = (nowMs - sentMs) and 0xffff_ffffL
        if (rtt < MAX_MS) add(rtt)
    }

    private val values = LongArray(capacity)
    private var next = 0
    private var size = 0

    @Synchronized
    fun add(ms: Long) {
        values[next] = ms
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    /** The round trips held, oldest first. */
    @Synchronized
    fun toList(): List<Long> = List(size) { values[(next - size + it + capacity) % capacity] }

    companion object {
        /** Round trips this long or longer are ignored. */
        const val MAX_MS = 10_000L
    }
}
