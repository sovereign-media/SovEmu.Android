package media.sovereign.sovemu.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The receivers' own stats reports, read into what the worker is sent and the overlay shows. */
class ReceiverStatsTest {
    /**
     * What the video receiver's report holds: its inbound-rtp and what that references (codec,
     * transport, the selected pair and its two candidates), nothing of the audio.
     */
    private fun video(frames: Double, bytes: Double, lost: Int = 2) = listOf(
        StatsEntry(
            "IT01V",
            "inbound-rtp",
            mapOf(
                "kind" to "video",
                "bytesReceived" to bytes,
                "jitterBufferDelay" to frames * 0.010,
                "jitterBufferEmittedCount" to frames,
                "totalDecodeTime" to frames * 0.003,
                "framesDecoded" to frames,
                "framesPerSecond" to 60.0,
                "frameWidth" to 256L,
                "frameHeight" to 224L,
                "packetsLost" to lost,
                "decoderImplementation" to "MediaCodecVideoDecoder",
                "powerEfficientDecoder" to true,
                "framesDropped" to 1L,
                "transportId" to "T01",
                "codecId" to "CIT01_98",
            ),
        ),
        StatsEntry("CIT01_98", "codec", mapOf("mimeType" to "video/VP9")),
        StatsEntry("T01", "transport", mapOf("selectedCandidatePairId" to "CP1")),
        StatsEntry(
            "CP1",
            "candidate-pair",
            mapOf(
                "currentRoundTripTime" to 0.012,
                "localCandidateId" to "IL1",
                "remoteCandidateId" to "IR1",
            ),
        ),
        StatsEntry(
            "IL1",
            "local-candidate",
            mapOf("candidateType" to "relay", "protocol" to "udp", "relayProtocol" to "tcp"),
        ),
        StatsEntry("IR1", "remote-candidate", mapOf("candidateType" to "host")),
    )

    /** What the audio receiver's report holds of interest: its inbound-rtp and its playout. */
    private fun audio(samples: Double, lost: Int = 1) = listOf(
        StatsEntry(
            "IT01A",
            "inbound-rtp",
            mapOf(
                "kind" to "audio",
                "packetsLost" to lost,
                "jitterBufferDelay" to samples * 0.040,
                "jitterBufferTargetDelay" to samples * 0.030,
                "jitterBufferEmittedCount" to samples,
            ),
        ),
        StatsEntry(
            "P1",
            "media-playout",
            mapOf("totalPlayoutDelay" to samples * 0.020, "totalSamplesCount" to samples),
        ),
    )

    @Test
    fun `a receiver's report gives every field the stats read`() {
        val reading = ReceiverStats().reading(1_000, video(600.0, 1e6), audio(48_000.0))
        assertEquals(1e6, reading.bytesReceived, 0.0)
        assertEquals(600.0, reading.framesDecoded, 0.0)
        assertEquals(6.0, reading.jitterBufferDelay, 1e-9)
        assertEquals(1.8, reading.totalDecodeTime, 1e-9)
        assertEquals(60.0, reading.framesPerSecond)
        assertEquals(256, reading.width)
        assertEquals(224, reading.height)
        assertEquals("video and audio", 3L, reading.packetsLost)
        assertEquals(12.0, reading.networkRttMs!!, 1e-9)
        assertEquals(VideoDecoder("MediaCodecVideoDecoder", true), reading.decoder)
        assertEquals(1L, reading.framesDropped)
        assertEquals(Candidate("relay", "udp", "tcp"), reading.local)
        assertEquals(Candidate("host"), reading.remote)
        assertEquals(48_000.0, reading.audioJitterBufferEmittedCount, 0.0)
        assertEquals(960.0, reading.audioPlayoutDelay, 1e-9)
        assertTrue(reading.audioFresh)
    }

    @Test
    fun `a pair the transport has not named is found by its nomination`() {
        val unnamed = video(1.0, 1.0).map {
            when (it.type) {
                "transport" -> it.copy(members = emptyMap())

                "candidate-pair" ->
                    it.copy(
                        members =
                            it.members + mapOf("nominated" to true, "state" to "succeeded"),
                    )

                else -> it
            }
        }
        assertEquals(12.0, ReceiverStats().reading(0, unnamed, null).networkRttMs!!, 1e-9)
        // Before ICE has chosen: no round trip, no path.
        val none = ReceiverStats().reading(
            0,
            video(1.0, 1.0).filter {
                it.type == "inbound-rtp"
            },
            null,
        )
        assertNull(none.networkRttMs)
        assertNull(none.local)
    }

    @Test
    fun `the audio receiver is read every fifth reading, its values kept between`() {
        val stats = ReceiverStats()
        val asked = (0 until 11).map {
            stats.wantsAudio().also { stats.reading(0, video(1.0, 1.0), null) }
        }
        assertEquals(
            listOf(true, false, false, false, false, true, false, false, false, false, true),
            asked,
        )
        val kept = ReceiverStats()
        kept.reading(0, video(1.0, 1.0), audio(48_000.0, lost = 5))
        val later = kept.reading(1_000, video(2.0, 2.0), null)
        assertFalse(later.audioFresh)
        assertEquals("the audio's last count stays in", 7L, later.packetsLost)
        assertEquals(48_000.0, later.audioJitterBufferEmittedCount, 0.0)
    }

    @Test
    fun `the audio's delays hold between its reads, and the stats message keeps its keys`() {
        val stats = ReceiverStats()
        val sampler = StatsSampler()
        var samples = 0.0
        val sampled = (0 until 6).map { i ->
            val withAudio = stats.wantsAudio()
            if (withAudio) samples += 240_000.0
            val reading = stats.reading(
                i * 1_000L,
                video(60.0 * (i + 1), 1e6 * (i + 1)),
                if (withAudio) audio(samples) else null,
            )
            sampler.sample(reading, listOf(20L, 30L))
        }
        // Nothing before the second audio read; from it, 40 ms, held until the next read.
        assertNull(sampled[0].audioBufferMs)
        assertNull(sampled[4].audioBufferMs)
        assertEquals(40.0, sampled[5].audioBufferMs!!, 1e-9)
        assertEquals(30.0, sampled[5].audioTargetMs!!, 1e-9)
        assertEquals(20.0, sampled[5].audioPlayoutMs!!, 1e-9)
        val third = (6 until 9).map { i ->
            sampler.sample(
                stats.reading(i * 1_000L, video(60.0 * (i + 1), 1e6 * (i + 1)), null),
                emptyList(),
            )
        }
        assertTrue(third.all { it.audioBufferMs == 40.0 })
        // The same keys as before the receivers were asked on their own.
        assertEquals(
            """{"type":"stats","fps":60,"frames_dropped":1,"decode_ms":3,"net_rtt_ms":12,""" +
                """"path":"relay-tcp","packets_lost":3,"jitter_ms":10,"kbps":8000,""" +
                """"width":256,"height":224,"input_rtt_p50_ms":20,"input_rtt_p95_ms":30,""" +
                """"estimate_ms":51}""",
            sampled[1].encode(),
        )
    }

    @Test
    fun `before any video the whole connection is read, as a receiver's report has no path`() {
        // A receiver that has had no packet: no inbound-rtp, so nothing it references either.
        val receiver = listOf(StatsEntry("CIT01_98", "codec", mapOf("mimeType" to "video/VP9")))
        val empty = ReceiverStats().reading(0, receiver, receiver)
        assertNull(empty.networkRttMs)
        assertNull(clientPath(empty.local))
        // The whole connection's report has the transport, pair and candidates all the same.
        val connection = video(0.0, 0.0).filter { it.type != "inbound-rtp" } + audio(0.0)
            .filter { it.type != "inbound-rtp" }
        val before = ReceiverStats().beforeVideo(0, connection)
        assertEquals(12.0, before.networkRttMs!!, 1e-9)
        assertEquals("relay-tcp", clientPath(before.local))
        assertTrue(before.audioFresh)
        val json = StatsSampler().sample(before, emptyList()).encode()
        assertEquals(
            """{"type":"stats","net_rtt_ms":12,"path":"relay-tcp","packets_lost":0}""",
            json,
        )
    }
}
