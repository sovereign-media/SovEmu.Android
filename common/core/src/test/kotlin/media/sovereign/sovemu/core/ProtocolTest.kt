package media.sovereign.sovemu.core

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gameplay contract's messages against `vectors.json`, a byte-for-byte copy of SovEmu's
 * `SovEmu.Backend/SovEmu.Protocol/vectors.json`, which the server's and the other clients'
 * tests read too: refresh the copy when it changes, and add a case there rather than here.
 */
class ProtocolTest {
    private val vectors = Protocol.parseJson(
        javaClass.getResource("/vectors.json")!!.readText(),
    ) as Map<*, *>

    private fun cases(group: String) = (vectors[group] as List<*>).map { it as Map<*, *> }

    private fun hex(s: Any?) = (s as String).replace(" ", "").chunked(2)
        .map { it.toInt(16).toByte() }.toByteArray()

    private fun Any?.long() = (this as Double).toLong()

    @Test
    fun `controller state encodes as the vectors`() {
        val cases = cases("controller_state")
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val m = case["message"] as Map<*, *>
            val analog = (m["analog"] as List<*>?)?.map { port ->
                val v = (port as List<*>).map { it.long().toInt() }
                Protocol.Analog(v[0], v[1], v[2], v[3], v[4], v[5])
            }
            val encoded = Protocol.encodeState(
                seq = m["seq"].long().toInt(),
                clientTimeMs = m["client_time_ms"].long().toInt(),
                fastForward = m["fast_forward"] == true,
                rewind = m["rewind"] == true,
                buttons = (m["buttons"] as List<*>).map { it.long().toInt() }.toIntArray(),
                analog = analog,
            )
            assertArrayEquals("${case["name"]}", hex(case["hex"]), encoded)
        }
    }

    @Test
    fun `acks decode as the vectors, read in place too`() {
        val cases = cases("state_ack")
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val m = case["message"] as Map<*, *>
            val bytes = hex(case["hex"])
            assertEquals(
                "${case["name"]}",
                Protocol.Ack(m["seq"].long(), m["client_time_ms"].long(), m["frame"].long()),
                Protocol.decodeAck(bytes),
            )
            // Two bytes into a buffer, as a DataChannel may hand it over.
            val data = ByteBuffer.wrap(byteArrayOf(9, 9) + bytes)
            data.position(2)
            assertEquals(m["client_time_ms"].long(), Protocol.ackClientTimeMs(data))
            assertEquals("the position is left alone", 2, data.position())
        }
    }

    @Test
    fun `anything but an ack is not read as one`() {
        val ack = hex(cases("state_ack").first()["hex"])
        assertNull(Protocol.decodeAck(ack.copyOf(12)))
        assertNull(Protocol.decodeAck(byteArrayOf(0x81.toByte()) + ack.copyOfRange(1, 13)))
        assertEquals(-1L, Protocol.ackClientTimeMs(ByteBuffer.wrap(hex("10 01000000"))))
        // Unsigned: past 2^31 stays positive.
        val big = Protocol.decodeAck(hex("90 ffffffff ffffffff ffffffff"))
        assertEquals(Protocol.Ack(0xffff_ffffL, 0xffff_ffffL, 0xffff_ffffL), big)
    }

    @Test
    fun `ports are capped at four and buttons numbered as libretro's`() {
        assertEquals(11 + 2 * 4, Protocol.encodeState(1, 0, false, false, IntArray(5)).size)
        assertEquals(1, Button.B.bit)
        assertEquals(1 shl 3, Button.START.bit)
        assertEquals(1 shl 8, Button.A.bit)
        // Out-of-range stick values clamp rather than wrap.
        val clamped = Protocol.encodeState(
            1,
            0,
            false,
            false,
            IntArray(1),
            listOf(Protocol.Analog(lx = 40000)),
        )
        assertArrayEquals(hex("ff7f"), clamped.copyOfRange(13, 15))
    }

    private fun controlIn(name: String) =
        cases("control_in").first { it["name"] == name }["json"] as String

    @Test
    fun `pause, facts and stats encode as the vectors`() {
        assertEquals(controlIn("pause"), Protocol.encodePause(true))
        assertEquals(
            controlIn("facts"),
            Protocol.Facts(
                decoder = "c2.android.vp9.decoder",
                lowLatencyDecode = true,
                gameMode = true,
                wifiLock = false,
            ).encode(),
        )
        // The stats vector's values, in StreamStats.encode's order.
        val stats = Protocol.parseJson(controlIn("stats")) as Map<*, *>
        val keys = listOf(
            "fps", "frames_dropped", "decode_ms", "net_rtt_ms", "packets_lost",
            "jitter_ms", "kbps", "width", "height", "input_rtt_p50_ms", "input_rtt_p95_ms",
            "input_to_frame_ms", "estimate_ms",
        )
        assertEquals(keys.toSet() + "type", stats.keys)
        assertEquals(controlIn("stats"), Protocol.encodeStats(keys.map { it to stats[it] }))
    }

    @Test
    fun `control messages leave out what is not known and quote text`() {
        assertEquals("""{"type":"facts"}""", Protocol.Facts().encode())
        assertEquals(
            """{"type":"stats","path":"a \"b\"","fps":59.9,"kbps":40}""",
            Protocol.encodeStats(
                listOf(
                    "path" to "a \"b\"",
                    "fps" to 59.94,
                    "decode_ms" to Double.NaN,
                    "jitter_ms" to null,
                    "kbps" to 40.0,
                ),
            ),
        )
    }

    @Test
    fun `numbers round as JavaScript's Math round does`() {
        // Halves go up, towards +infinity, on the product as a double; -0 is 0.
        val cases = mapOf(
            1.05 to "1.1",
            -0.25 to "-0.2",
            -0.04 to "0",
            0.15 to "0.2",
            2.675 to "2.7",
            59.94 to "59.9",
            -12.36 to "-12.4",
            1234567.0 to "1234567",
        )
        for ((x, want) in cases) assertEquals("$x", want, Protocol.number(x))
    }

    private fun controlOut(name: String) =
        Protocol.decodeControl(cases("control_out").first { it["name"] == name }["json"] as String)

    @Test
    fun `control messages decode as the vectors, an unknown type is ignored`() {
        assertEquals(7, cases("control_out").size)
        assertEquals(
            Protocol.Link(
                state = Protocol.Link.PROBING,
                elapsedMs = 400,
                budgetMs = 2000,
                path = "direct",
                clientEnd = "nat",
                serverEnd = "public",
                estimateKbps = 3000,
            ),
            controlOut("link, probing"),
        )
        assertEquals(
            Protocol.Link(
                state = Protocol.Link.DONE,
                elapsedMs = 1250,
                budgetMs = 2000,
                path = "relay-udp",
                clientEnd = "relay",
                serverEnd = "relay",
                estimateKbps = 9000,
                startKbps = 6500,
                rttMs = 18.5,
                stoppedBy = "steady",
            ),
            controlOut("link, done"),
        )
        assertEquals(
            Protocol.Pipeline(
                rendererSoftware = false,
                video = Protocol.PipelineVideo(
                    codec = "vp9",
                    encoder = "libvpx",
                    hardware = false,
                    width = 256,
                    height = 224,
                    fps = 60.0988,
                    kbps = 5000,
                    estimateKbps = 9000,
                ),
                audio = Protocol.PipelineAudio(codec = "opus", sourceHz = 32040.5, kbps = 128),
                runAhead = 0,
            ),
            controlOut("pipeline"),
        )
        assertEquals(
            Protocol.Loading("booting", 0.98, "Starting the game", "4 s"),
            controlOut("loading, booting"),
        )
        assertEquals(
            Protocol.Notice("slow_connection", "Slow connection. Playing at a lower quality."),
            controlOut("notice"),
        )
        assertEquals(
            Protocol.TestResult(
                "limited",
                "Games will play here, at a lower picture quality: they would start at " +
                    "6.5 Mbit/s, of the 12.5 Mbit/s this server sends at most.",
            ),
            controlOut("test_result"),
        )
        // Nothing to show: no verdict.
        assertNull(Protocol.decodeControl("""{"type":"test_result","level":"good"}"""))
        assertNull(controlOut("unknown type"))
    }

    @Test
    fun `a pipeline tolerates missing and unknown keys and fallbacks`() {
        assertEquals(Protocol.Pipeline(), Protocol.decodeControl("""{"type":"pipeline"}"""))
        assertEquals(
            Protocol.Pipeline(
                renderer = "llvmpipe",
                video = Protocol.PipelineVideo(
                    codec = "vp9",
                    fallbacks = listOf(Protocol.Fallback("vaapi", "no device")),
                    limitedBy = "client",
                ),
            ),
            Protocol.decodeControl(
                """{"type":"pipeline","future":{"a":[1,2,null]},"renderer":"llvmpipe",""" +
                    """"video":{"codec":"vp9","extra":true,"limited_by":"client",""" +
                    """"fallbacks":[{"encoder":"vaapi","reason":"no device"}]},""" +
                    """"run_ahead":"two"}""",
            ),
        )
        assertEquals(
            "",
            (Protocol.decodeControl("""{"type":"link","state":"later"}""") as Protocol.Link).state,
        )
    }

    @Test
    fun `what is not a control message is refused`() {
        assertNull(Protocol.decodeControl("[]"))
        assertNull(Protocol.decodeControl("\"link\""))
        assertNull(Protocol.decodeControl("""{"state":"done"}"""))
        assertNull(Protocol.decodeControl("""{"type":"link","state":"""))
        assertNull(
            Protocol.decodeControl(
                """{"type":"link","a":"""" + "x".repeat(Protocol.MAX_CONTROL_BYTES) + "\"}",
            ),
        )
    }
}
