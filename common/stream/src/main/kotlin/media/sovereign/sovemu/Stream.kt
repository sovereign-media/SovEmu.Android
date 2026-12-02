package media.sovereign.sovemu

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Display
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import media.sovereign.sovemu.core.Candidate
import media.sovereign.sovemu.core.Capabilities
import media.sovereign.sovemu.core.DecoderSetup
import media.sovereign.sovemu.core.FrameLatency
import media.sovereign.sovemu.core.IceServer
import media.sovereign.sovemu.core.InputMixer
import media.sovereign.sovemu.core.InputPump
import media.sovereign.sovemu.core.InputPumpDefaults
import media.sovereign.sovemu.core.InputSequence
import media.sovereign.sovemu.core.PeerState
import media.sovereign.sovemu.core.Protocol
import media.sovereign.sovemu.core.RecentRtts
import media.sovereign.sovemu.core.ScreenMode
import media.sovereign.sovemu.core.StatsReading
import media.sovereign.sovemu.core.VideoDecoder
import media.sovereign.sovemu.core.graphql.type.ClientCapabilitiesInput
import org.webrtc.DataChannel
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.LowLatencyVideoDecoderFactory
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

/** One process-wide WebRTC factory. */
object WebRtc {
    val egl: EglBase by lazy { EglBase.create() }
    private var factory: PeerConnectionFactory? = null

    /**
     * Hears how the hardware decoder was configured. The factory is process-wide and one stream
     * plays at a time, so each [Stream] points this at itself while it is open.
     */
    @Volatile var onDecoder: ((DecoderSetup) -> Unit)? = null

    /**
     * Hears each encoded frame going into a decoder (render time ms, capture time ns); as
     * [onDecoder].
     */
    @Volatile var onFrameEntered: ((Long, Long) -> Unit)? = null

    /**
     * Builds the factory and asks the device's decoders now, off the main thread, so the first
     * game does not wait for either: called as the app starts.
     */
    suspend fun warm(context: Context, compute: CoroutineDispatcher = Dispatchers.Default) =
        withContext(compute) {
            factory(context)
            // Asks the decoders, once for the app's life.
            capabilities(context)
        }

    /** Built once, by whichever thread asks first (the app's warm-up or a game's stream). */
    @Synchronized
    fun factory(context: Context): PeerConnectionFactory = factory ?: run {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(
                context.applicationContext,
            ).createInitializationOptions(),
        )
        // A game's sound, not a call's: played as game audio on the low-latency output path,
        // in stereo. (WebRTC's default is a voice call's: mono, on the ordinary path.)
        val audio = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseLowLatency(true)
            .setUseStereoOutput(true)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .createAudioDeviceModule()
        PeerConnectionFactory.builder()
            .setVideoDecoderFactory(decoders)
            .setAudioDeviceModule(audio)
            .createPeerConnectionFactory()
            .also {
                factory = it
                // The factory holds the module now.
                audio.release()
            }
    }

    private val decoders by lazy {
        LowLatencyVideoDecoderFactory(
            egl.eglBaseContext,
            onConfigured = { setup ->
                // Once per stream, beside the stats lines: which decoder, and in which mode.
                Log.i(STATS_TAG, setup.logfmt())
                onDecoder?.invoke(setup)
            },
            onFrameEntered = { renderTimeMs, captureTimeNs ->
                onFrameEntered?.invoke(renderTimeMs, captureTimeNs)
            },
        )
    }

    /**
     * The decoder each codec would get, asked of the device once (it does not change while the app
     * runs).
     */
    private val decoderChoices by lazy { decoders.describe() }

    /**
     * What this device can decode and show, for the server (`sessionOffer`): the decoders
     * WebRTC would use here, and the screen as it is now (its mode can change between games).
     * Call it after [factory], off the main thread: the first call asks the device's codecs.
     */
    fun capabilities(context: Context): ClientCapabilitiesInput {
        val mode = context.getSystemService(
            DisplayManager::class.java,
        ).getDisplay(Display.DEFAULT_DISPLAY).mode
        val screen =
            ScreenMode(mode.physicalWidth, mode.physicalHeight, mode.refreshRate.toDouble())
        return Capabilities.document(decoderChoices, screen).also {
            Log.i(
                STATS_TAG,
                "capabilities decoders=\"${Capabilities.summary(
                    it,
                )}\" display=${screen.width}x${screen.height}@${screen.refreshHz}",
            )
        }
    }

    private const val STATS_TAG = "SovEmu.Stats"
}

/**
 * The most audio packets the jitter buffer may hold. The server sends each emulated frame's
 * sound as one packet (about 17 ms at 60 fps), so 6 is about 100 ms, which holds the buffer's own
 * target to about 75 ms (three quarters of it). An older server's 10 ms packets make it 60 ms.
 */
private const val AUDIO_BUFFER_MAX_PACKETS = 6

/**
 * A connection to one game session: receive-only video and audio, plus the unordered,
 * no-retransmit `input` DataChannel. Signalling is one `sessionOffer` mutation carrying the
 * complete offer (non-trickle), whose result is the answer, exactly as the web client does.
 */
class Stream(
    context: Context,
    private val api: SovEmuApi,
    /** This app, named in the offer for the server's sessions page ([ClientEvents.clientName]). */
    private val client: String,
    iceServers: List<IceServer>,
    private val controller: Controller,
    private val videoSink: VideoSink,
    /** The game's packet numbers, carried over from its earlier connections ([InputSequence]). */
    private val sequence: InputSequence = InputSequence(),
    /** Where the stream's own work runs (statistics, capability checks): off the main thread. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    private val onState: (PeerConnection.PeerConnectionState) -> Unit,
) {
    private val scope = CoroutineScope(compute)

    /** The input pump's own thread, at the priority Android gives display work. */
    private val pumpThread = Executors.newSingleThreadExecutor { work ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            work.run()
        }, "SovEmu.Input")
    }.asCoroutineDispatcher()
    private val appContext = context.applicationContext
    private val iceGathered = CompletableDeferred<Unit>()
    private var pump: Job? = null

    /** The in-game menu is open: the game is sent nothing held, and told to pause. */
    @Volatile var suspended = false
        set(value) {
            field = value
            controller.wake()
        }

    /** Recent input round trips in ms (input → applied on a frame → ack). */
    val inputRtts = RecentRtts()

    private val _decoder = MutableStateFlow<DecoderSetup?>(null)

    /**
     * How the hardware video decoder was configured (its name, low latency or not), once it has
     * been; stays null when the stream decodes in software from the start.
     */
    val decoder: StateFlow<DecoderSetup?> = _decoder.asStateFlow()

    private val decoderListener: (DecoderSetup) -> Unit = { _decoder.value = it }

    /** Button to frame, measured: acks against the frames that follow them. */
    val frameLatency = FrameLatency()

    /** Every decoded frame passes here on its way to [videoSink]: the measurement's frame side. */
    private val _firstFrame = MutableStateFlow(false)

    /**
     * A video frame has reached the renderer: the game's picture is up. The server's session is
     * ready long before that on a console whose BIOS boots for seconds, and the player keeps its
     * loading screen until then.
     */
    val firstFrame: StateFlow<Boolean> = _firstFrame.asStateFlow()

    private val frameEntered: (Long, Long) -> Unit = { renderTimeMs, captureTimeNs ->
        frameLatency.frameEntered(renderTimeMs, captureTimeNs, now32())
    }

    /** Debug builds only, when asked for: the decoded frames written to files ([FrameDump]). */
    private val frameDump = FrameDump.ifRequested(appContext)

    private val measuringSink = VideoSink { frame ->
        if (!_firstFrame.value) _firstFrame.value = true
        frameLatency.frameDelivered(frame.timestampNs, now32())
        frameDump?.onFrame(frame)
        videoSink.onFrame(frame)
    }

    private val _pipeline = MutableStateFlow<Protocol.Pipeline?>(null)

    /**
     * How the worker makes the stream, once it has said (`0x82`); null from a server that does
     * not. Re-sent every 2 s, but an equal message changes nothing.
     */
    val pipeline: StateFlow<Protocol.Pipeline?> = _pipeline.asStateFlow()

    private val _link = MutableStateFlow<Protocol.Link?>(null)

    /**
     * The worker's check of the connection before the stream starts (`0x83`, #243), as it last
     * said; null until it has (an older worker never does). While it is probing no video comes.
     */
    val link: StateFlow<Protocol.Link?> = _link.asStateFlow()

    private val _peerState = MutableStateFlow(PeerState.NEW)

    /** The connection's state, as [keepConnected] watches it. */
    val peerState: StateFlow<PeerState> = _peerState.asStateFlow()

    private val observer = object : PeerConnection.Observer {
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) iceGathered.complete(Unit)
        }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            Log.i(TAG, "connection $state")
            _peerState.value = PeerState.valueOf(state.name)
            onState(state)
        }
        override fun onTrack(transceiver: RtpTransceiver) {
            (transceiver.receiver.track() as? VideoTrack)?.addSink(measuringSink)
        }
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceCandidate(candidate: IceCandidate) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
    }

    private val pc: PeerConnection = WebRtc.factory(context).createPeerConnection(
        PeerConnection.RTCConfiguration(iceServers.map(::toIceServer)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            // Video, audio and the channel over one transport, as the server answers (and as
            // a browser offers): one ICE check, one port through the relay.
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            // Sound waits in a buffer that grows to smooth uneven arrival, and by default may
            // grow to hundreds of milliseconds (measured: 150-390 ms behind the picture). Cap
            // what it may hold, and let it drain quickly after a hiccup, so sound stays close
            // to the picture; the price is a click where the link really does stall.
            audioJitterBufferMaxPackets = AUDIO_BUFFER_MAX_PACKETS
            audioJitterBufferFastAccelerate = true
        },
        observer,
    ) ?: error("could not create a peer connection")

    private val channel: DataChannel

    init {
        WebRtc.onDecoder = decoderListener
        WebRtc.onFrameEntered = frameEntered
        val recvOnly = RtpTransceiver.RtpTransceiverInit(
            RtpTransceiver.RtpTransceiverDirection.RECV_ONLY,
        )
        pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, recvOnly)
        pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, recvOnly)
        channel = pc.createDataChannel(
            Protocol.INPUT_CHANNEL,
            DataChannel.Init().apply {
                ordered = false
                maxRetransmits = 0
            },
        )
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}

            // The worker lets go of held input when this closes; say so, for the log.
            override fun onStateChange() {
                Log.i(TAG, "input channel ${channel.state()}")
                // Open: the game's input goes now, not at the pump's next look.
                controller.wake()
            }
            override fun onMessage(buffer: DataChannel.Buffer) = received(buffer.data)
        })
    }

    /**
     * A message from the worker, by its first byte. Acks come with every frame that took input:
     * read in place. Anything this app does not know is ignored, for newer workers' sake, and
     * logged once a kind.
     */
    private fun received(data: ByteBuffer) {
        if (data.remaining() < 2) return
        val type = data.get(data.position())
        val version = data.get(data.position() + 1)
        if (version != Protocol.INPUT_VERSION) return unknown(type, version)
        when (type) {
            Protocol.TYPE_ACK -> {
                val sent = Protocol.ackClientTimeMs(data)
                if (sent < 0) return
                val now = now32()
                frameLatency.ackArrived(sent, now)
                inputRtts.add((now - sent) and 0xffff_ffffL)
            }

            Protocol.TYPE_PIPELINE -> Protocol.decodePipeline(bytes(data))?.let { pipeline ->
                _pipeline.value = pipeline
                // The check's result comes again with the pipeline: a lost `0x83` is not missed.
                pipeline.link?.let(::setLink)
            }

            Protocol.TYPE_LINK -> Protocol.decodeLink(bytes(data))?.let(::setLink)

            else -> unknown(type, version)
        }
    }

    private fun bytes(data: ByteBuffer) = ByteArray(data.remaining()).also { data.get(it) }

    /** Kinds of message already logged as unknown (type and version). */
    private val unknownKinds = ConcurrentHashMap.newKeySet<Int>()

    private fun unknown(type: Byte, version: Byte) {
        val kind = (type.toInt() and 0xff shl 8) or (version.toInt() and 0xff)
        if (unknownKinds.add(kind)) {
            Log.w(TAG, "ignoring a message this app does not know: type $type version $version")
        }
    }

    /** A late probing report, after a later one or the result, is dropped ([Protocol.Link]). */
    private fun setLink(link: Protocol.Link) {
        if (link.supersedes(_link.value)) _link.value = link
    }

    private fun toIceServer(s: IceServer): PeerConnection.IceServer =
        PeerConnection.IceServer.builder(s.urls).apply {
            s.username?.let { setUsername(it) }
            s.credential?.let { setPassword(it) }
        }.createIceServer()

    /**
     * The offer, made and set as soon as it is asked for ([prepare]), with ICE gathering under
     * way: while the game loads, rather than after it is ready.
     */
    private val offered: Deferred<SessionDescription> by lazy { scope.async { makeOffer() } }

    /** Starts the offer and ICE gathering now, before there is a session to send it to. */
    fun prepare() {
        offered.start()
    }

    /**
     * Offers this connection to [sessionId] (the complete offer, non-trickle) and takes the
     * answer, then starts sending input. Made ready by [prepare], or made now.
     */
    suspend fun connect(sessionId: String) {
        val offer = offered.await()
        // Long since complete when prepared while the game loaded.
        withTimeoutOrNull(1500) { iceGathered.await() }
        val local = pc.localDescription ?: offer
        // The screen as it is now: its mode can change between games.
        val capabilities = withContext(compute) { WebRtc.capabilities(appContext) }
        val answer = api.offer(sessionId, local.description, client, capabilities)
        setRemote(SessionDescription(SessionDescription.Type.ANSWER, answer))
        pump = scope.launch(pumpThread) { pumpInput() }
    }

    private suspend fun makeOffer(): SessionDescription {
        val offer = suspendCoroutine<SessionDescription?> { cont ->
            pc.createOffer(
                object : SdpAdapter() {
                    override fun onCreateSuccess(sdp: SessionDescription) = cont.resume(sdp)
                    override fun onCreateFailure(error: String?) = cont.resume(null)
                },
                MediaConstraints(),
            )
        } ?: error("could not create an offer")
        setLocal(offer)
        return offer
    }

    private suspend fun setLocal(sdp: SessionDescription) = suspendCoroutine { cont ->
        pc.setLocalDescription(
            object : SdpAdapter() {
                override fun onSetSuccess() = cont.resume(Unit)
                override fun onSetFailure(error: String?) =
                    cont.resumeWithException(IllegalStateException("Local description: $error"))
            },
            sdp,
        )
    }

    private suspend fun setRemote(sdp: SessionDescription) = suspendCoroutine { cont ->
        pc.setRemoteDescription(
            object : SdpAdapter() {
                override fun onSetSuccess() = cont.resume(Unit)
                override fun onSetFailure(error: String?) =
                    cont.resumeWithException(IllegalStateException("Remote description: $error"))
            },
            sdp,
        )
    }

    /**
     * The input pump ([InputPump] decides what to send): on its own thread at display priority,
     * so a press is not queued behind the shared pool's work, asleep until an input changes
     * ([Controller.changes]) or its next heartbeat or resend is due.
     */
    private suspend fun pumpInput() {
        val pump = InputPump(sequence, ::send)
        val reading = InputMixer.Snapshot()
        while (scope.isActive) {
            var wait = InputPumpDefaults.HEARTBEAT_MS
            if (channel.state() == DataChannel.State.OPEN) {
                controller.read(reading)
                val event = controller.changedAtMs and 0xffff_ffffL
                // Monotonic: a wall clock set back would stop the heartbeats until it caught up.
                wait = pump.tick(reading, suspended, SystemClock.elapsedRealtime(), now32(), event)
            }
            withTimeoutOrNull(wait) { controller.changes.receive() }
        }
    }

    /**
     * The connection's stats now (for the worker and the stats overlay); null once the stream
     * is closed. Call it from the main thread, as [close] is: getStats on a disposed connection
     * crashes in native code.
     */
    suspend fun readStats(): StatsReading? {
        if (closed.get()) return null
        return suspendCancellableCoroutine { cont ->
            pc.getStats { report -> cont.resume(reading(report)) }
        }
    }

    private fun reading(report: RTCStatsReport): StatsReading {
        val all = report.statsMap.values
        fun Map<String, Any?>.num(key: String) = (this[key] as? Number)?.toDouble()
        val video = all.firstOrNull {
            it.type == "inbound-rtp" && it.members["kind"] == "video"
        }?.members.orEmpty()
        val audio = all.firstOrNull {
            it.type == "inbound-rtp" && it.members["kind"] == "audio"
        }?.members.orEmpty()
        val playout = all.firstOrNull { it.type == "media-playout" }?.members.orEmpty()
        // The pair the transport has selected, else the nominated one that succeeded (as the
        // web's `selectedPair`).
        val selected = all.firstOrNull {
            it.type == "transport" && it.members["selectedCandidatePairId"] is String
        }?.members?.get("selectedCandidatePairId") as? String
        val pair = (
            selected?.let { report.statsMap[it] } ?: all.firstOrNull {
                it.type == "candidate-pair" && it.members["nominated"] == true &&
                    it.members["state"] == "succeeded"
            }
            )?.members.orEmpty()
        fun candidate(id: Any?): Candidate? {
            val c = (id as? String)?.let { report.statsMap[it] }?.members ?: return null
            val type = c["candidateType"] as? String ?: return null
            return Candidate(type, c["protocol"] as? String, c["relayProtocol"] as? String)
        }
        return StatsReading(
            atMs = (report.timestampUs / 1000).toLong(),
            bytesReceived = video.num("bytesReceived") ?: 0.0,
            jitterBufferDelay = video.num("jitterBufferDelay") ?: 0.0,
            jitterBufferEmittedCount = video.num("jitterBufferEmittedCount") ?: 0.0,
            totalDecodeTime = video.num("totalDecodeTime") ?: 0.0,
            framesDecoded = video.num("framesDecoded") ?: 0.0,
            framesPerSecond = video.num("framesPerSecond"),
            width = video.num("frameWidth")?.toInt(),
            height = video.num("frameHeight")?.toInt(),
            packetsLost = (
                (
                    video.num(
                        "packetsLost",
                    ) ?: 0.0
                    ) + (audio.num("packetsLost") ?: 0.0)
                ).toLong(),
            networkRttMs = pair.num("currentRoundTripTime")?.let { it * 1000 },
            decoder = (video["decoderImplementation"] as? String)?.let {
                VideoDecoder(it, video["powerEfficientDecoder"] as? Boolean)
            },
            framesDropped = video.num("framesDropped")?.toLong(),
            audioJitterBufferDelay = audio.num("jitterBufferDelay") ?: 0.0,
            audioJitterBufferTargetDelay = audio.num("jitterBufferTargetDelay") ?: 0.0,
            audioJitterBufferEmittedCount = audio.num("jitterBufferEmittedCount") ?: 0.0,
            audioPlayoutDelay = playout.num("totalPlayoutDelay") ?: 0.0,
            audioPlayoutSamples = playout.num("totalSamplesCount") ?: 0.0,
            local = candidate(pair["localCandidateId"]),
            remote = candidate(pair["remoteCandidateId"]),
        )
    }

    /** This client's view of the stream, for the worker ([StreamStats.encode]). */
    fun sendStats(bytes: ByteArray) {
        if (!closed.get() && channel.state() == DataChannel.State.OPEN) send(bytes)
    }

    private fun send(bytes: ByteArray) {
        channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), true))
    }

    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Ends the stream. Safe to call more than once (Quit closes it, then leaving the player
     * does): closing or disposing a PeerConnection twice crashes in native code.
     */
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (WebRtc.onDecoder === decoderListener) WebRtc.onDecoder = null
        if (WebRtc.onFrameEntered === frameEntered) WebRtc.onFrameEntered = null
        frameDump?.close()
        // The pump sends on the channel from another thread: it must have stopped before the
        // channel goes (sending on a disposed one crashes in native code). One loop is ~4 ms.
        runBlocking { pump?.cancelAndJoin() }
        pumpThread.close()
        scope.cancel()
        channel.unregisterObserver()
        channel.close()
        channel.dispose()
        pc.close()
        pc.dispose()
    }

    private fun now32(): Long = System.nanoTime() / 1_000_000 and 0xffff_ffffL

    private companion object {
        const val TAG = "SovEmu.Stream"
    }
}

private open class SdpAdapter : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}
