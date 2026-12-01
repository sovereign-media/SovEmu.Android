package media.sovereign.sovemu.core

import kotlin.math.roundToInt

/**
 * *Check latency* (the controllers screen): how often a controller sends its state to this
 * device, timed from the input events Android stamps as each report arrives.
 *
 * Most of what a wireless controller adds is waiting for its next report: a press waits on
 * average half the gap between two. Only a moving stick or trigger reports on every one (a
 * button or the D-pad reports only when it changes), so the check times a stick being moved.
 * What it cannot see is the controller's own processing and the radio's fixed delay before
 * Android has the report (roughly 40 ms on a Fire TV Stick over Bluetooth, by elimination in
 * SovEmu#315), so its
 * numbers are rough: they catch a slow link, not every difference between two controllers.
 *
 * Feed it each report's time ([add], on the uptime clock, as `MotionEvent.eventTime` and its
 * history) for [LatencyCheckDefaults.DURATION_MS] from the first, then read [result].
 */
class LatencyCheck {
    private val times = ArrayList<Long>()
    private val ages = ArrayList<Long>()

    /** When the first report arrived, or null before any. */
    val startedAtMs: Long? get() = times.firstOrNull()

    /**
     * One report, stamped [eventTimeMs]; [ageMs] is how long Android took to hand it to the app
     * (now − its time), given for a report's newest sample only.
     */
    fun add(eventTimeMs: Long, ageMs: Long? = null) {
        times += eventTimeMs
        if (ageMs != null) ages += ageMs
    }

    /** True once the check has run its course from the first report at [nowMs]. */
    fun done(nowMs: Long): Boolean =
        startedAtMs?.let { nowMs - it >= LatencyCheckDefaults.DURATION_MS } ?: false

    /**
     * The timing, or null with too few reports to tell (the stick barely moved). A pause in the
     * movement (a gap over [LatencyCheckDefaults.PAUSE_MS]) is not counted: a still stick sends
     * nothing.
     */
    fun result(): Result? {
        val sorted = times.sorted()
        // Timestamps are whole milliseconds: a fast controller's reports can share one, so the
        // typical gap is the moving time over the reports in it, not a median of rounded gaps.
        var span = 0L
        var count = 0
        val gaps = ArrayList<Long>()
        for (i in 1 until sorted.size) {
            val gap = sorted[i] - sorted[i - 1]
            if (gap > LatencyCheckDefaults.PAUSE_MS) continue
            span += gap
            count++
            gaps += gap
        }
        if (count < LatencyCheckDefaults.MIN_REPORTS || span == 0L) return null
        gaps.sort()
        val typical = span.toDouble() / count
        val worst = gaps[((gaps.size - 1) * 95) / 100]
        val dispatch = ages.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        return Result(typical, worst, dispatch, count + 1)
    }

    /** A finished check: the typical and worst (95th percentile) gaps between reports. */
    data class Result(
        val typicalMs: Double,
        val worstMs: Long,
        /** Android's hand-off to the app, the median: normally a few milliseconds. */
        val dispatchMs: Long?,
        val reports: Int,
    ) {
        val verdict: Verdict
            get() = when {
                typicalMs <= LatencyCheckDefaults.GOOD_MS -> Verdict.Good
                typicalMs <= LatencyCheckDefaults.OK_MS -> Verdict.Ok
                else -> Verdict.Slow
            }

        /** The headline: the verdict and the typical gap, its advice naming the [client]. */
        fun summary(client: ClientKind): String {
            val ms = typicalMs.roundToInt().coerceAtLeast(1)
            return when (verdict) {
                Verdict.Good -> "Good: a report about every $ms ms."
                Verdict.Ok -> "OK: a report about every $ms ms. Fine for most games."
                Verdict.Slow -> "Slow: a report only about every $ms ms. " + slowAdvice(client)
            }
        }

        /** The detail under the headline. */
        val detail: String
            get() = buildString {
                append("Longest gap $worstMs ms")
                dispatchMs?.let { append(" · reaching the app $it ms") }
                append(" · $reports reports.")
            }
    }

    enum class Verdict { Good, Ok, Slow }

    companion object {
        private fun slowAdvice(client: ClientKind): String =
            "A controller on a cable or with a USB receiver, or a clear line of sight to this " +
                "${client.noun}, may help."

        /** Shown while the check runs. */
        const val INSTRUCTION = "Move the left stick in circles (or squeeze a trigger)…"

        /**
         * Shown with every result, and before a check: what the numbers are, and aren't, on
         * this [client].
         */
        fun help(client: ClientKind): String =
            "Rough numbers. This times how often the controller sends its state to this " +
                "${client.noun}, which is most of the delay a wireless controller adds. It " +
                "can't see the controller's processing or the radio's fixed delay, so two " +
                "controllers with the same result can still differ. It needs an analog stick " +
                "or trigger. Buttons and the D-pad only send when pressed or released, so " +
                "they can't be timed."

        /** A controller with no analog stick or trigger. */
        const val NO_ANALOG =
            "This controller has no analog stick or trigger, so it can't be checked: buttons " +
                "and the D-pad only send when pressed or released."

        /** The check ran out with too little movement. */
        const val TOO_FEW =
            "Not enough movement to time. Keep moving the stick for the whole check, then " +
                "try again."
    }
}

/** *Check latency*'s timings and thresholds. */
object LatencyCheckDefaults {
    /** How long the check times, from the first report. */
    const val DURATION_MS = 3_000L

    /** How long to wait for the first report before giving up. */
    const val START_TIMEOUT_MS = 10_000L

    /** A longer gap is the stick resting, not the link. */
    const val PAUSE_MS = 100L

    /** Fewer reports than this can't be told from noise. */
    const val MIN_REPORTS = 30

    /** A typical gap up to this is *Good*; up to [OK_MS] is *OK*; more is *Slow*. */
    const val GOOD_MS = 10.0
    const val OK_MS = 20.0
}
