package media.sovereign.sovemu.core

import com.apollographql.apollo.api.json.JsonReader
import com.apollographql.apollo.api.json.jsonReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import okio.Buffer

/**
 * The gameplay contract's messages (SovEmu's `docs/GAMEPLAY.md`, revision 2), mirroring
 * SovEmu.Protocol byte for byte: the `input` channel's controller state (`0x10`) and its ack
 * (`0x90`), `controller.rs`; the `control` channel's JSON text messages, `control.rs`.
 * ProtocolTest checks both against SovEmu.Protocol's `vectors.json`, as the server's and the
 * other clients' tests do; change them all together.
 */
object Protocol {
    /** Unordered and unreliable: the controllers' state, and the acks that time it. */
    const val INPUT_CHANNEL = "input"

    /** Ordered and reliable: what must arrive (pause, facts, stats; the link and pipeline). */
    const val CONTROL_CHANNEL = "control"

    const val MAX_PORTS = 4

    private const val TYPE_STATE: Byte = 0x10
    private const val TYPE_ACK: Byte = 0x90.toByte()
    private const val STATE_HEADER = 11
    private const val ACK_BYTES = 13

    /** The longest control message either side sends (and the longest decoded). */
    const val MAX_CONTROL_BYTES = 16 * 1024

    /**
     * One decimal, no trailing zero, exactly as JavaScript's `JSON.stringify` writes
     * `Math.round(x * 10) / 10`: a half rounds up (towards +∞, so -0.25 is -0.2), on the
     * product as a double (so 1.05, which is 10.5 once multiplied, is 1.1), and -0 is 0.
     */
    internal fun number(x: Double): String {
        val n = floor(x * 10 + 0.5).toLong()
        val whole = abs(n) / 10
        val tenth = abs(n) % 10
        val sign = if (n < 0) "-" else ""
        return if (tenth == 0L) "$sign$whole" else "$sign$whole.$tenth"
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append(String.format(java.util.Locale.ROOT, "\\u%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    /**
     * One port's analog controls: sticks −32768..32767 (x right, y down, libretro's convention),
     * triggers 0..32767.
     */
    data class Analog(
        val lx: Int = 0,
        val ly: Int = 0,
        val rx: Int = 0,
        val ry: Int = 0,
        val l2: Int = 0,
        val r2: Int = 0,
    ) {
        val centred: Boolean get() = this == CENTRED

        companion object {
            val CENTRED = Analog()
        }
    }

    /**
     * The whole state of the controllers (`0x10`): [buttons] per port (1 to [MAX_PORTS]), the
     * hotkeys, and each port's sticks when [analog] is given (one per port; without it every
     * stick is centred). [seq] goes up for each new state or heartbeat; a resend keeps it.
     */
    fun encodeState(
        seq: Int,
        clientTimeMs: Int,
        fastForward: Boolean,
        rewind: Boolean,
        buttons: IntArray,
        analog: List<Analog>? = null,
    ): ByteArray {
        val n = minOf(buttons.size, MAX_PORTS)
        val size = STATE_HEADER + 2 * n + if (analog != null) 12 * n else 0
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        val flags = (if (fastForward) 1 else 0) or (if (rewind) 2 else 0) or
            (if (analog != null) 4 else 0)
        buf.put(TYPE_STATE).putInt(seq).putInt(clientTimeMs).put(flags.toByte()).put(n.toByte())
        for (i in 0 until n) buf.putShort(buttons[i].toShort())
        if (analog != null) {
            for (i in 0 until n) {
                val a = analog.getOrElse(i) { Analog.CENTRED }
                for (v in intArrayOf(a.lx, a.ly, a.rx, a.ry, a.l2, a.r2)) {
                    buf.putShort(v.coerceIn(-32768, 32767).toShort())
                }
            }
        }
        return buf.array()
    }

    /**
     * The worker took state [seq] into emulated frame [frame], whose video follows (`0x90`).
     * [frame] counts emulated frames, more than are shown while fast-forwarding or running
     * ahead; this app does not use it.
     */
    data class Ack(val seq: Long, val clientTimeMs: Long, val frame: Long)

    /**
     * An ack's `client_time_ms`, read where it lies in [data] (from its position, which is left
     * where it was), or -1 if it is not an ack: acks come with every frame that took input, and
     * this reads them without a copy or an object each.
     */
    fun ackClientTimeMs(data: ByteBuffer): Long {
        val at = data.position()
        if (data.remaining() < ACK_BYTES || data.get(at) != TYPE_ACK) return -1
        return data.order(ByteOrder.LITTLE_ENDIAN).getInt(at + 5).toLong() and 0xffff_ffffL
    }

    /** Decodes an ack, or returns null for anything else. */
    fun decodeAck(bytes: ByteArray): Ack? {
        if (bytes.size < ACK_BYTES || bytes[0] != TYPE_ACK) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u32(at: Int) = buf.getInt(at).toLong() and 0xffff_ffffL
        return Ack(u32(1), u32(5), u32(9))
    }

    /**
     * A control message (`control.rs`'s `ControlIn`): one JSON object, its kind in `type`, then
     * [fields] in order. Nulls and non-finite numbers are left out, numbers rounded to one
     * decimal.
     */
    private fun control(type: String, fields: List<Pair<String, Any?>>): String =
        (listOf("type" to type) + fields).mapNotNull { (key, value) ->
            val json = when (value) {
                null -> null
                is Boolean -> value.toString()
                is Int, is Long -> value.toString()
                is Double -> value.takeIf { it.isFinite() }?.let { number(it) }
                is Float -> value.toDouble().takeIf { it.isFinite() }?.let { number(it) }
                else -> quote(value.toString())
            }
            json?.let { "${quote(key)}:$it" }
        }.joinToString(",", "{", "}")

    /** `pause`: the in-game menu is open ([paused]), so the game holds still, or has closed. */
    fun encodePause(paused: Boolean): String = control("pause", listOf("paused" to paused))

    /**
     * `stats`, this client's view of the stream, once a second: [fields] are its keys (section 5
     * of the contract) in the order sent.
     */
    fun encodeStats(fields: List<Pair<String, Any?>>): String = control("stats", fields)

    /**
     * What this client knows of its own end (`facts`): sent once known and again when it
     * changes, rather than with every second's stats. Null: not known, left out.
     */
    data class Facts(
        /** The video decoder's name. */
        val decoder: String? = null,
        /** The decoder runs in its low-latency mode. */
        val lowLatencyDecode: Boolean? = null,
        /** The TV's low-latency (game) mode was asked for, and took. */
        val gameMode: Boolean? = null,
        /** The low-latency Wi-Fi lock is held. */
        val wifiLock: Boolean? = null,
    ) {
        fun encode(): String = control(
            "facts",
            listOf(
                "decoder" to decoder,
                "low_latency_decode" to lowLatencyDecode,
                "game_mode" to gameMode,
                "wifi_lock" to wifiLock,
            ),
        )
    }

    /** A message from the worker on the control channel ([decodeControl]). */
    sealed interface Control

    /** An encoder the worker tried before the one it streams with, and why it gave up on it. */
    data class Fallback(val encoder: String = "", val reason: String = "")

    data class PipelineVideo(
        /** `vp8` or `vp9`. */
        val codec: String = "",
        /** `libvpx`. */
        val encoder: String = "",
        val hardware: Boolean = false,
        val fallbacks: List<Fallback> = emptyList(),
        val width: Int = 0,
        val height: Int = 0,
        val fps: Double = 0.0,
        /**
         * The video bitrate as last told to the player, kbit/s: it moves in steps worth a
         * notice ([Notice]). 0: unknown (an older server).
         */
        val kbps: Int = 0,
        /** What held it down when it last fell: `connection`, `client`, or empty. */
        val limitedBy: String = "",
        /**
         * The send-bandwidth estimate now, kbit/s, video and audio (0: unknown, an older
         * server).
         */
        val estimateKbps: Int = 0,
    )

    data class PipelineAudio(val codec: String = "", val sourceHz: Double = 0.0, val kbps: Int = 0)

    /**
     * How the worker makes the stream (`pipeline`): what draws the picture, the video codec and
     * encoder (and any it fell back from), the audio and run-ahead. Sent when the stream starts
     * and when any of it changes; every key may be missing.
     */
    data class Pipeline(
        /** The OpenGL renderer a 3D core draws with; null for a core that draws on the CPU. */
        val renderer: String? = null,
        /** The renderer is the software one (llvmpipe). */
        val rendererSoftware: Boolean = false,
        val video: PipelineVideo = PipelineVideo(),
        val audio: PipelineAudio = PipelineAudio(),
        val runAhead: Int = 0,
    ) : Control

    /**
     * The check of the player's connection before a game starts (`link`; `Link` in
     * SovEmu.Protocol, #243): while [state] is `probing` no video is sent and the loading bar
     * shows "Checking your connection"; once `done` the stream starts at [startKbps]. Sent again
     * when the connection moves. Every key may be missing. How the player is connected is the
     * worker's to say ([path], [clientEnd], [serverEnd]), never this client's guess from its
     * candidate stats (SovEmu#393).
     */
    data class Link(
        /** `probing`, `done`, or empty for anything else. */
        val state: String = "",
        val elapsedMs: Int = 0,
        val budgetMs: Int = 0,
        /** `lan`, `direct`, `relay-udp` or `relay-tcp`; empty while unknown. */
        val path: String = "",
        /** Whose address this client's end is: `host`, `nat` (its router's) or `relay`. */
        val clientEnd: String = "",
        /** Whose address the server's end is: `host`, `public` (its router's) or `relay`. */
        val serverEnd: String = "",
        val estimateKbps: Int = 0,
        val startKbps: Int = 0,
        val rttMs: Double? = null,
        /** `ceiling`, `steady`, `trouble`, `budget`, `unavailable` or `off`; empty while probing. */
        val stoppedBy: String = "",
    ) : Control {
        val probing: Boolean get() = state == PROBING
        val done: Boolean get() = state == DONE

        companion object {
            const val PROBING = "probing"
            const val DONE = "done"
        }
    }

    /**
     * The loading bar once connected (`loading`, section 7 of the contract), from the worker's
     * check of the connection to the first picture: [stage] (`checking`, `booting`,
     * `continuing`, `playing`), and what to show, as the server works it out.
     */
    data class Loading(
        val stage: String = "",
        val fraction: Double = 0.0,
        val label: String = "",
        val detail: String = "",
    ) : Control {
        companion object {
            const val BOOTING = "booting"
            const val CONTINUING = "continuing"
        }
    }

    /**
     * A change in the stream's quality worth telling the player of (`notice`): its [kind]
     * (`slow_connection`, `device_behind`, `connection_improved`, `higher_quality`), which
     * picks the icon, and the [line] to show.
     */
    data class Notice(val kind: String = "", val line: String = "") : Control

    /**
     * The connection test's verdict (`test_result`, SovEmu's docs/GAMEPLAY.md section 9): what the
     * check found means for a game, as the server judges it. Shown as it is; [level] (`good`,
     * `limited`, `slow`) picks the icon and nothing else.
     */
    data class TestResult(val level: String = "", val line: String = "") : Control

    /**
     * Decodes a message from the worker on the control channel, or returns null for anything
     * else: a kind this app does not know (a newer worker's), or what is not a JSON object.
     */
    fun decodeControl(text: String): Control? {
        if (text.length > MAX_CONTROL_BYTES) return null
        val m = parseJson(text) as? Map<*, *> ?: return null
        return when (m["type"]) {
            "link" -> toLink(m)

            "pipeline" -> toPipeline(m)

            "loading" -> Loading(
                stage = m["stage"].str(),
                fraction = m["fraction"].num(),
                label = m["label"].str(),
                detail = m["detail"].str(),
            )

            "notice" -> Notice(m["kind"].str(), m["line"].str())

            // A verdict with nothing to say is not one.
            "test_result" -> m["line"].str().takeIf { it.isNotEmpty() }
                ?.let { TestResult(m["level"].str(), it) }

            else -> null
        }
    }

    private fun toLink(l: Map<*, *>): Link {
        val state = l["state"].str()
        return Link(
            state = if (state == Link.PROBING || state == Link.DONE) state else "",
            elapsedMs = l["elapsed_ms"].num().toInt(),
            budgetMs = l["budget_ms"].num().toInt(),
            path = l["path"].str(),
            clientEnd = l["client_end"].str(),
            serverEnd = l["server_end"].str(),
            estimateKbps = l["estimate_kbps"].num().toInt(),
            startKbps = l["start_kbps"].num().toInt(),
            rttMs = (l["rtt_ms"] as? Double)?.takeIf { it.isFinite() },
            stoppedBy = l["stopped_by"].str(),
        )
    }

    private fun toPipeline(p: Map<*, *>): Pipeline {
        val video = p["video"].obj()
        val audio = p["audio"].obj()
        return Pipeline(
            renderer = p["renderer"] as? String,
            rendererSoftware = p["renderer_software"] == true,
            video = PipelineVideo(
                codec = video["codec"].str(),
                encoder = video["encoder"].str(),
                hardware = video["hardware"] == true,
                fallbacks = (video["fallbacks"] as? List<*>).orEmpty().map {
                    Fallback(it.obj()["encoder"].str(), it.obj()["reason"].str())
                },
                width = video["width"].num().toInt(),
                height = video["height"].num().toInt(),
                fps = video["fps"].num(),
                kbps = video["kbps"].num().toInt(),
                limitedBy = video["limited_by"].str(),
                estimateKbps = video["estimate_kbps"].num().toInt(),
            ),
            audio = PipelineAudio(
                codec = audio["codec"].str(),
                sourceHz = audio["source_hz"].num(),
                kbps = audio["kbps"].num().toInt(),
            ),
            runAhead = p["run_ahead"].num().toInt(),
        )
    }

    /**
     * [text] as JSON, all of it (objects as maps, arrays as lists, every number a Double), or
     * null when it is not JSON.
     */
    internal fun parseJson(text: String): Any? = try {
        val reader = Buffer().writeUtf8(text).jsonReader()
        readJson(reader).takeIf { reader.peek() == JsonReader.Token.END_DOCUMENT }
    } catch (_: Exception) {
        null
    }

    private fun Any?.str() = this as? String ?: ""
    private fun Any?.num() = (this as? Double)?.takeIf { it.isFinite() } ?: 0.0
    private fun Any?.obj(): Map<*, *> = this as? Map<*, *> ?: emptyMap<String, Any?>()

    /** Any JSON value: objects as maps, arrays as lists, every number as a Double. */
    private fun readJson(reader: JsonReader): Any? = when (reader.peek()) {
        JsonReader.Token.BEGIN_OBJECT -> {
            val members = HashMap<String, Any?>()
            reader.beginObject()
            while (reader.hasNext()) members[reader.nextName()] = readJson(reader)
            reader.endObject()
            members
        }

        JsonReader.Token.BEGIN_ARRAY -> {
            val items = ArrayList<Any?>()
            reader.beginArray()
            while (reader.hasNext()) items.add(readJson(reader))
            reader.endArray()
            items
        }

        JsonReader.Token.STRING -> reader.nextString()

        JsonReader.Token.NUMBER, JsonReader.Token.LONG -> reader.nextDouble()

        JsonReader.Token.BOOLEAN -> reader.nextBoolean()

        JsonReader.Token.NULL -> reader.nextNull()

        else -> throw IllegalArgumentException("unexpected JSON token ${reader.peek()}")
    }
}

/**
 * RetroPad buttons (libretro `RETRO_DEVICE_ID_JOYPAD_*`): bit `id` of a port's state. The names
 * are GraphQL's `PadButton`.
 */
enum class Button(val id: Int) {
    B(0),
    Y(1),
    SELECT(2),
    START(3),
    UP(4),
    DOWN(5),
    LEFT(6),
    RIGHT(7),
    A(8),
    X(9),
    L(10),
    R(11),
    L2(12),
    R2(13),
    L3(14),
    R3(15),
    ;

    val bit: Int get() = 1 shl id
}
