package media.sovereign.sovemu.core

/** The input pump's timings ([InputPump]). */
object InputPumpDefaults {
    /** Held input is sent again this often, so the worker knows it is still held. */
    const val HEARTBEAT_MS = 100L

    /**
     * A change is sent again this long after, and again after twice this (about a frame each):
     * the channel neither orders nor retransmits, and a lost change would otherwise wait for the
     * next heartbeat. The worker drops the copies, which carry the same number.
     */
    const val RESEND_MS = 16L

    /** Copies of each change of buttons, hotkeys or players after the first. */
    const val RESENDS = 2

    /**
     * Sticks and triggers that move are sent at most this often: a stick reports up to 250
     * times a second, and the game reads once a frame. A button change is never held back.
     */
    const val ANALOG_MS = 4L
}

/**
 * Decides what the input channel carries ([Protocol]'s controller state, `0x10`) from each
 * reading of the controllers, and when to look again: plain logic, driven by the stream's pump
 * thread ([tick]) and tested on the JVM.
 *
 * Every packet is the whole state: every port's buttons, fast-forward and rewind, and the sticks
 * while any is off-centre. It goes on any change and every [InputPumpDefaults.HEARTBEAT_MS]. A
 * change of buttons, hotkeys or players (and sticks coming to rest or leaving it, after which no
 * motion may follow) is sent again [InputPumpDefaults.RESENDS] times, a frame apart, with the
 * same number, so one lost packet costs a frame rather than a heartbeat. A stick moving is sent
 * once, at most every [InputPumpDefaults.ANALOG_MS]: its next movement, or the heartbeat, replaces
 * a lost one. A change is stamped with the time of the input event that made it, so the round
 * trip measured from its ack includes the hop from the event to the pump. Each connection has
 * its own pump, numbered from 1 (the worker starts again with each new client). Ports in use
 * only grow during a session, so a player who disconnects is sent released rather than left
 * holding what they last pressed.
 */
class InputPump(private val send: (ByteArray) -> Unit) {
    private var seq = 0
    private var count = 1
    private val sent = IntArray(Protocol.MAX_PORTS)
    private var sentCount = 0
    private val buttons = IntArray(Protocol.MAX_PORTS)
    private var sentHotkeys = 0
    private var sentAnalog: List<Protocol.Analog>? = null
    private var lastSend = Long.MIN_VALUE / 2

    /** The last change's packet and when to send it again. */
    private var resend: ByteArray? = null
    private var resendsLeft = 0
    private var resendAt = 0L

    /**
     * Sends what [reading] calls for at [nowMs] (a monotonic clock), and returns how long until
     * the pump should look again, unless an input changes first. [paused]: the in-game menu is
     * open, so the game gets nothing held (the pause itself goes on the control channel).
     * [stampMs] is now on the clock acks are measured on (the 32-bit `client_time_ms`), and
     * [eventMs] the time on that clock of the input event that last changed something, when
     * known.
     */
    fun tick(
        reading: InputMixer.Snapshot,
        paused: Boolean,
        nowMs: Long,
        stampMs: Long,
        eventMs: Long? = null,
    ): Long {
        count = maxOf(count, if (paused) 1 else reading.count)
        for (i in 0 until count) buttons[i] = if (paused) 0 else reading.ports[i]
        val fastForward = !paused && reading.fastForward
        val rewind = !paused && reading.rewind
        val hotkeys = (if (fastForward) 1 else 0) or (if (rewind) 2 else 0)
        // Sent only while a stick or trigger is off-centre: without them, all are centred.
        val analog = List(count) {
            if (paused) Protocol.Analog.CENTRED else reading.analog[it]
        }.takeIf { all -> all.any { !it.centred } }
        // Sticks coming to rest (or leaving it) are a change worth copies: no motion may follow.
        val buttonsChanged = hotkeys != sentHotkeys || count != sentCount ||
            !buttons.sameAs(sent, count) || (analog == null) != (sentAnalog == null)
        val analogChanged = analog != sentAnalog
        val changed = buttonsChanged || analogChanged
        val heartbeat = nowMs - lastSend >= InputPumpDefaults.HEARTBEAT_MS
        val analogDue = analogChanged && nowMs - lastSend >= InputPumpDefaults.ANALOG_MS
        if (buttonsChanged || analogDue || heartbeat) {
            // A change carries its event's time; a heartbeat, now. An event older than a
            // heartbeat is not this change's.
            val stamp = eventMs
                ?.takeIf {
                    changed && it <= stampMs && stampMs - it < InputPumpDefaults.HEARTBEAT_MS
                }
                ?: stampMs
            val packet = Protocol.encodeState(
                ++seq,
                stamp.toInt(),
                fastForward,
                rewind,
                buttons.copyOf(count),
                analog,
            )
            send(packet)
            buttons.copyInto(sent, 0, 0, count)
            sentCount = count
            sentHotkeys = hotkeys
            sentAnalog = analog
            lastSend = nowMs
            if (buttonsChanged) {
                resend = packet
                resendsLeft = InputPumpDefaults.RESENDS
                resendAt = nowMs + InputPumpDefaults.RESEND_MS
            } else if (resendsLeft > 0) {
                // The copies still due carry this newer state (the worker drops an older number).
                resend = packet
            }
        } else if (resendsLeft > 0 && nowMs >= resendAt) {
            resend?.let(send)
            resendsLeft--
            resendAt = nowMs + InputPumpDefaults.RESEND_MS
        }

        var next = lastSend + InputPumpDefaults.HEARTBEAT_MS
        if (resendsLeft > 0) next = minOf(next, resendAt)
        // A stick movement held back: sent once its interval is up.
        if (analog != sentAnalog) next = minOf(next, lastSend + InputPumpDefaults.ANALOG_MS)
        return (next - nowMs).coerceAtLeast(1)
    }

    private fun IntArray.sameAs(other: IntArray, n: Int): Boolean {
        for (i in 0 until n) if (this[i] != other[i]) return false
        return true
    }
}
