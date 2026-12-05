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
import java.util.concurrent.atomic.AtomicReference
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import media.sovereign.sovemu.core.Capabilities
import media.sovereign.sovemu.core.ChannelState
import media.sovereign.sovemu.core.DecoderSetup
import media.sovereign.sovemu.core.FrameLatency
import media.sovereign.sovemu.core.IceServer
import media.sovereign.sovemu.core.InputMixer
import media.sovereign.sovemu.core.InputPump
import media.sovereign.sovemu.core.InputPumpDefaults
import media.sovereign.sovemu.core.PeerState
import media.sovereign.sovemu.core.Protocol
import media.sovereign.sovemu.core.READ_STATS_TYPES
import media.sovereign.sovemu.core.ReceiverStats
import media.sovereign.sovemu.core.RecentRtts
import media.sovereign.sovemu.core.ScreenMode
import media.sovereign.sovemu.core.StatsEntry
import media.sovereign.sovemu.core.StatsReading
import media.sovereign.sovemu.core.gameConnection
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
import org.webrtc.RTCStatsCollectorCallback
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
 * A connection to one game session (`docs/GAMEPLAY.md`, section 3): receive-only video and
 * audio, the unordered, no-retransmit `input` DataChannel (the controllers' state and its acks)
 * and the ordered, reliable `control` one (pause, facts and stats; the worker's link check and
 * pipeline). Signalling is one `sessionOffer` mutation carrying the complete offer
 * (non-trickle), whose result is the answer, exactly as the web client does. A reconnect is a
 * new [Stream].
 */
class Stream(
    context: Context,
    private val api: SovEmuApi,
    /** This app, named in the offer for the server's sessions page ([ClientEvents.clientName]). */
    private val client: String,
    /** The start's own (`StartStatus.iceServers`): the relay's credentials last a day. */
    iceServers: List<IceServer>,
    private val controller: Controller,
    private val videoSink: VideoSink,
    /** Where the stream's own work runs (statistics, capability checks): off the main thread. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    /** The game's connection as it changes ([peerState]). */
    private val onState: (PeerState) -> Unit,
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

    /**
     * The in-game menu is open: the game is sent nothing held, and told to pause (`pause` on
     * the control channel, when it changes and as the channel opens).
     */
    @Volatile var suspended = false
        set(value) {
            val changed = field != value
            field = value
            controller.wake()
            if (changed) sendPause()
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
     * How the worker makes the stream, once it has said (`pipeline`, when the stream starts and
     * when any of it changes).
     */
    val pipeline: StateFlow<Protocol.Pipeline?> = _pipeline.asStateFlow()

    private val _link = MutableStateFlow<Protocol.Link?>(null)

    /**
     * The worker's check of the connection before the stream starts (`link`, #243), as it last
     * said; null until it has. While it is probing no video comes.
     */
    val link: StateFlow<Protocol.Link?> = _link.asStateFlow()

    private val _loading = MutableStateFlow<Protocol.Loading?>(null)

    /**
     * The loading bar as the worker last gave it (`loading`), from its check of the connection
     * to the first picture; null until it has.
     */
    val loading: StateFlow<Protocol.Loading?> = _loading.asStateFlow()

    private val _notices = MutableSharedFlow<Protocol.Notice>(extraBufferCapacity = 4)

    /** Changes in the stream's quality worth telling the player of (`notice`), as they come. */
    val notices: SharedFlow<Protocol.Notice> = _notices.asSharedFlow()

    private val _peerState = MutableStateFlow(PeerState.NEW)

    /**
     * The game's connection, as [keepConnected] watches it: connected once the peer connection
     * is and both channels are open ([gameConnection]).
     */
    val peerState: StateFlow<PeerState> = _peerState.asStateFlow()

    // The parts of [peerState], as their callbacks last said: a disposed channel cannot be asked.
    @Volatile private var pcState = PeerState.NEW

    @Volatile private var inputState = ChannelState.CONNECTING

    @Volatile private var controlState = ChannelState.CONNECTING

    private val stateLock = Any()

    private fun updateState() {
        synchronized(stateLock) {
            val state = gameConnection(pcState, inputState, controlState)
            if (_peerState.value == state) return
            _peerState.value = state
            onState(state)
        }
    }

    private val observer = object : PeerConnection.Observer {
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) iceGathered.complete(Unit)
        }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            Log.i(TAG, "connection $state")
            pcState = PeerState.valueOf(state.name)
            updateState()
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
            // Video, audio and the channels over one transport, as the server answers (and as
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
    private val control: DataChannel

    /** The video and audio receivers, asked for their own stats ([readStats]). */
    private val videoReceiver: RtpReceiver
    private val audioReceiver: RtpReceiver

    init {
        WebRtc.onDecoder = decoderListener
        WebRtc.onFrameEntered = frameEntered
        val recvOnly = RtpTransceiver.RtpTransceiverInit(
            RtpTransceiver.RtpTransceiverDirection.RECV_ONLY,
        )
        videoReceiver =
            pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, recvOnly).receiver
        audioReceiver =
            pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, recvOnly).receiver
        channel = pc.createDataChannel(
            Protocol.INPUT_CHANNEL,
            DataChannel.Init().apply {
                ordered = false
                maxRetransmits = 0
            },
        )
        // Ordered and reliable: WebRTC's defaults.
        control = pc.createDataChannel(Protocol.CONTROL_CHANNEL, DataChannel.Init())
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}

            // The worker lets go of held input when this closes; say so, for the log.
            override fun onStateChange() {
                val state = channel.state()
                Log.i(TAG, "input channel $state")
                inputState = ChannelState.valueOf(state.name)
                updateState()
                // Open: the game's input goes now, not at the pump's next look.
                controller.wake()
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary) received(buffer.data)
            }
        })
        control.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}

            override fun onStateChange() {
                val state = control.state()
                Log.i(TAG, "control channel $state")
                controlState = ChannelState.valueOf(state.name)
                updateState()
                if (state == DataChannel.State.OPEN) {
                    // What the worker must know from the start: a menu already open, the facts.
                    if (suspended) sendPause()
                    sendFacts()
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (!buffer.binary) controlReceived(Charsets.UTF_8.decode(buffer.data).toString())
            }
        })
    }

    /**
     * A message on the input channel: the worker sends only acks (`0x90`), with every frame
     * that took input, read in place. Anything else is ignored, for newer workers' sake, and
     * logged once a kind.
     */
    private fun received(data: ByteBuffer) {
        if (!data.hasRemaining()) return
        val sent = Protocol.ackClientTimeMs(data)
        if (sent < 0) return unknown("input type ${data.get(data.position())}")
        val now = now32()
        frameLatency.ackArrived(sent, now)
        inputRtts.ack(sent, now)
    }

    /**
     * A message on the control channel: the worker's link check, pipeline, loading bar and
     * notices. A kind this app does not know is ignored, for newer workers' sake.
     */
    private fun controlReceived(text: String) {
        when (val message = Protocol.decodeControl(text)) {
            is Protocol.Link -> _link.value = message

            is Protocol.Pipeline -> _pipeline.value = message

            is Protocol.Loading -> _loading.value = message

            is Protocol.Notice -> _notices.tryEmit(message)

            // The connection test's alone: never sent in a game.
            is Protocol.TestResult -> Unit

            null -> unknown("control ${text.take(40)}")
        }
    }

    /** Kinds of message already logged as unknown. */
    private val unknownKinds = ConcurrentHashMap.newKeySet<String>()

    private fun unknown(kind: String) {
        if (unknownKinds.add(kind.substringBefore(',').take(40))) {
            Log.w(TAG, "ignoring a message this app does not know: $kind")
        }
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
     * Offers this connection to [sessionId] (the complete offer, non-trickle: ICE gathered for
     * at most 1.5 s) and takes the answer, then starts sending input. Made ready by [prepare],
     * or made now.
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
        val pump = InputPump(::send)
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

    /** Turns the receivers' reports into readings, the audio's kept between its reads. */
    private val receiverStats = ReceiverStats()

    /**
     * The connection's stats now (for the worker and the stats overlay), from the video
     * receiver's report and, every few readings, the audio receiver's ([ReceiverStats]); the
     * whole connection's until the first video frame has arrived ([ReceiverStats.beforeVideo]); null
     * once the stream is closed. Call it from the main thread, as [close] is: getStats on a
     * disposed connection crashes in native code. The reports are read on [compute], not on
     * WebRTC's thread.
     */
    suspend fun readStats(): StatsReading? {
        if (!_firstFrame.value) {
            // No video yet: the receivers' reports would hold no path or round trip.
            val all = report(null) ?: return null
            return withContext(compute) {
                receiverStats.beforeVideo((all.timestampUs / 1000).toLong(), entries(all))
            }
        }
        val withAudio = receiverStats.wantsAudio()
        val video = report(videoReceiver) ?: return null
        val audio = if (withAudio) report(audioReceiver) ?: return null else null
        return withContext(compute) {
            receiverStats.reading(
                (video.timestampUs / 1000).toLong(),
                entries(video),
                audio?.let(::entries),
            )
        }
    }

    /**
     * [receiver]'s stats report (the whole connection's for null), handed over as it is; null
     * once the stream is closed.
     */
    private suspend fun report(receiver: RtpReceiver?): RTCStatsReport? {
        if (closed.get()) return null
        return suspendCancellableCoroutine { cont ->
            val callback = RTCStatsCollectorCallback { report -> cont.resume(report) }
            if (receiver == null) pc.getStats(callback) else pc.getStats(receiver, callback)
        }
    }

    /** The entries [ReceiverStats] reads, and no others. */
    private fun entries(report: RTCStatsReport): List<StatsEntry> =
        report.statsMap.values.mapNotNull { s ->
            if (s.type in READ_STATS_TYPES) StatsEntry(s.id, s.type, s.members) else null
        }

    /**
     * This client's view of the stream, for the worker ([StreamStats.encode]), once a second:
     * skipped while the control channel still holds an earlier message, so a slow link is not
     * sent a backlog of stale ones.
     */
    fun sendStats(json: String) {
        if (controlOpen() && control.bufferedAmount() == 0L) sendText(json)
    }

    /** The facts last given ([sendFacts]), and the last sent on this connection. */
    @Volatile private var facts: Protocol.Facts? = null
    private val sentFacts = AtomicReference<Protocol.Facts?>()

    /** This client's facts ([StreamStats.facts]): sent once the channel is open, and on change. */
    fun sendFacts(now: Protocol.Facts) {
        facts = now
        sendFacts()
    }

    // No lock is held while sending: WebRTC's callbacks run on its own threads.
    private fun sendFacts() {
        val now = facts ?: return
        val before = sentFacts.get()
        if (now == before || !controlOpen() || !sentFacts.compareAndSet(before, now)) return
        sendText(now.encode())
    }

    private fun sendPause() {
        if (controlOpen()) sendText(Protocol.encodePause(suspended))
    }

    private fun controlOpen() = !closed.get() && controlState == ChannelState.OPEN

    private fun sendText(json: String) {
        // Closed, the channel is on its way to being disposed (on another thread).
        if (closed.get()) return
        control.send(DataChannel.Buffer(ByteBuffer.wrap(json.toByteArray(Charsets.UTF_8)), false))
    }

    private fun send(bytes: ByteArray) {
        if (closed.get()) return
        channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), true))
    }

    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Ends the stream. Safe to call more than once (Quit closes it, then leaving the player
     * does): closing or disposing a PeerConnection twice crashes in native code. Returns at
     * once: the stream is [closed] from here (nothing more is sent), and its native parts are
     * let go of on the [Teardown] thread, in this order.
     */
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (WebRtc.onDecoder === decoderListener) WebRtc.onDecoder = null
        if (WebRtc.onFrameEntered === frameEntered) WebRtc.onFrameEntered = null
        scope.cancel()
        Teardown.run {
            frameDump?.close()
            // The pump sends on the channel from another thread: it must have stopped before
            // the channel goes (sending on a disposed one crashes in native code). One loop is
            // ~4 ms.
            runBlocking { pump?.cancelAndJoin() }
            pumpThread.close()
            for (c in listOf(channel, control)) {
                c.unregisterObserver()
                c.close()
                c.dispose()
            }
            pc.close()
            pc.dispose()
        }
    }

    private fun now32(): Long = System.nanoTime() / 1_000_000 and 0xffff_ffffL

    private companion object {
        const val TAG = "SovEmu.Stream"
    }
}

internal open class SdpAdapter : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}
