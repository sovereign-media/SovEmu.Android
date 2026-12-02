package media.sovereign.sovemu.core

/**
 * One entry of a WebRTC stats report (`RTCStats`): its [id], [type] (`inbound-rtp`,
 * `transport`, …) and [members], as the platform hands them over.
 */
data class StatsEntry(val id: String, val type: String, val members: Map<String, Any?>)

/**
 * The entry types [ReceiverStats] reads: a receiver's report holds its `inbound-rtp` and what
 * it references (the transport, its selected candidate pair and their candidates, the audio's
 * playout), and only these are copied out of it.
 */
val READ_STATS_TYPES = setOf(
    "inbound-rtp",
    "media-playout",
    "transport",
    "candidate-pair",
    "local-candidate",
    "remote-candidate",
)

/** How often [ReceiverStats] reads the audio receiver: every this many readings. */
const val AUDIO_STATS_EVERY = 5

/**
 * Turns the receivers' stats reports into [StatsReading]s: the video receiver's every reading
 * (its numbers, the round trip and the path), the audio receiver's only every
 * [AUDIO_STATS_EVERY]th ([wantsAudio]), its last values kept in between. Asking each receiver
 * for its own report, rather than the whole connection for everything, spares WebRTC building
 * every codec, candidate and certificate each second.
 *
 * Until the first video has arrived, the whole connection's report is read instead
 * ([beforeVideo]): a receiver that has had no packet has no inbound-rtp, so its report holds
 * nothing it references either (the transport, the selected pair, the candidates), and the
 * worker's check of the connection (#243) needs the round trip and the path before any video.
 */
class ReceiverStats(private val audioEvery: Int = AUDIO_STATS_EVERY) {
    private var readings = 0
    private var audio = AudioStats()

    /** Whether the next reading should come with the audio receiver's report. */
    fun wantsAudio(): Boolean = readings % audioEvery == 0

    /** A reading at [atMs] from the whole connection's [entries], video and audio together. */
    fun beforeVideo(atMs: Long, entries: List<StatsEntry>): StatsReading {
        audio = audioStats(entries)
        return videoReading(atMs, entries, audio, fresh = true)
    }

    /**
     * A reading at [atMs] from the video receiver's [video] entries and, when read this time,
     * the audio receiver's [audio] entries (null: the last ones read stand).
     */
    fun reading(atMs: Long, video: List<StatsEntry>, audio: List<StatsEntry>?): StatsReading {
        readings++
        if (audio != null) this.audio = audioStats(audio)
        return videoReading(atMs, video, this.audio, fresh = audio != null)
    }
}

/** What the audio receiver's report says, kept between readings of it. */
private data class AudioStats(
    val packetsLost: Double = 0.0,
    val jitterBufferDelay: Double = 0.0,
    val jitterBufferTargetDelay: Double = 0.0,
    val jitterBufferEmittedCount: Double = 0.0,
    val playoutDelay: Double = 0.0,
    val playoutSamples: Double = 0.0,
)

private fun Map<String, Any?>.num(key: String) = (this[key] as? Number)?.toDouble()

private fun List<StatsEntry>.inbound(kind: String) =
    firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == kind }?.members.orEmpty()

private fun audioStats(entries: List<StatsEntry>): AudioStats {
    val audio = entries.inbound("audio")
    val playout = entries.firstOrNull { it.type == "media-playout" }?.members.orEmpty()
    return AudioStats(
        packetsLost = audio.num("packetsLost") ?: 0.0,
        jitterBufferDelay = audio.num("jitterBufferDelay") ?: 0.0,
        jitterBufferTargetDelay = audio.num("jitterBufferTargetDelay") ?: 0.0,
        jitterBufferEmittedCount = audio.num("jitterBufferEmittedCount") ?: 0.0,
        playoutDelay = playout.num("totalPlayoutDelay") ?: 0.0,
        playoutSamples = playout.num("totalSamplesCount") ?: 0.0,
    )
}

private fun videoReading(
    atMs: Long,
    entries: List<StatsEntry>,
    audio: AudioStats,
    fresh: Boolean,
): StatsReading {
    val byId = entries.associateBy { it.id }
    val video = entries.inbound("video")
    // The pair the transport has selected, else the nominated one that succeeded (as the
    // web's `selectedPair`).
    val selected = entries.firstOrNull {
        it.type == "transport" && it.members["selectedCandidatePairId"] is String
    }?.members?.get("selectedCandidatePairId") as? String
    val pair = (
        selected?.let { byId[it] } ?: entries.firstOrNull {
            it.type == "candidate-pair" && it.members["nominated"] == true &&
                it.members["state"] == "succeeded"
        }
        )?.members.orEmpty()
    fun candidate(id: Any?): Candidate? {
        val c = (id as? String)?.let { byId[it] }?.members ?: return null
        val type = c["candidateType"] as? String ?: return null
        return Candidate(type, c["protocol"] as? String, c["relayProtocol"] as? String)
    }
    return StatsReading(
        atMs = atMs,
        bytesReceived = video.num("bytesReceived") ?: 0.0,
        jitterBufferDelay = video.num("jitterBufferDelay") ?: 0.0,
        jitterBufferEmittedCount = video.num("jitterBufferEmittedCount") ?: 0.0,
        totalDecodeTime = video.num("totalDecodeTime") ?: 0.0,
        framesDecoded = video.num("framesDecoded") ?: 0.0,
        framesPerSecond = video.num("framesPerSecond"),
        width = video.num("frameWidth")?.toInt(),
        height = video.num("frameHeight")?.toInt(),
        packetsLost = ((video.num("packetsLost") ?: 0.0) + audio.packetsLost).toLong(),
        networkRttMs = pair.num("currentRoundTripTime")?.let { it * 1000 },
        decoder = (video["decoderImplementation"] as? String)?.let {
            VideoDecoder(it, video["powerEfficientDecoder"] as? Boolean)
        },
        framesDropped = video.num("framesDropped")?.toLong(),
        audioJitterBufferDelay = audio.jitterBufferDelay,
        audioJitterBufferTargetDelay = audio.jitterBufferTargetDelay,
        audioJitterBufferEmittedCount = audio.jitterBufferEmittedCount,
        audioPlayoutDelay = audio.playoutDelay,
        audioPlayoutSamples = audio.playoutSamples,
        local = candidate(pair["localCandidateId"]),
        remote = candidate(pair["remoteCandidateId"]),
        audioFresh = fresh,
    )
}
