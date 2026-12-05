package media.sovereign.sovemu

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import media.sovereign.sovemu.core.ConnectionResult
import media.sovereign.sovemu.core.ConnectionTestText
import media.sovereign.sovemu.core.IceServer
import media.sovereign.sovemu.core.PingMeter
import media.sovereign.sovemu.core.Protocol
import media.sovereign.sovemu.core.TestProgress
import media.sovereign.sovemu.core.attempt
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SessionDescription

// The connection test's peer (SovEmu#395, SovEmu's docs/GAMEPLAY.md section 9), as SovEmu.Web's
// runConnectionTest: a game's connection without the game. The offer is a game's (a receive-only
// video track, which the worker pads to measure the link, and the `control` channel, which
// brings the check as `link` and the verdict as `test_result`) and a third channel the worker
// echoes, unordered with no retransmits as a game's input is, for the round trip and jitter.

/**
 * Runs the test once with [iceServers] (the STUN servers and the relay, `clientConfig`'s), and
 * closes its connection however it ends, a cancelled run included.
 */
suspend fun runConnectionTest(
    context: Context,
    iceServers: List<IceServer>,
    /** Sends the offer (SDP) and returns the server's answer (SDP). */
    answer: suspend (String) -> String,
    onProgress: (TestProgress) -> Unit,
): ConnectionResult {
    val peer = ConnectionTestPeer(context, iceServers, onProgress)
    try {
        return peer.run(answer)
    } finally {
        peer.close()
    }
}

private class ConnectionTestPeer(
    context: Context,
    iceServers: List<IceServer>,
    private val onProgress: (TestProgress) -> Unit,
) {
    private val gathered = CompletableDeferred<Unit>()
    private val opened = CompletableDeferred<Boolean>()
    private val meter = PingMeter()

    @Volatile private var link: Protocol.Link? = null

    @Volatile private var verdict: Protocol.TestResult? = null

    private val pc: PeerConnection = WebRtc.factory(context).createPeerConnection(
        PeerConnection.RTCConfiguration(iceServers.map(::toIceServer)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        },
        object : PeerConnection.Observer {
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit)
            }
            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                if (state == PeerConnection.PeerConnectionState.FAILED) opened.complete(false)
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceCandidate(candidate: IceCandidate) {}
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
        },
    ) ?: error("could not create a peer connection")

    private val control: DataChannel
    private val echo: DataChannel

    init {
        pc.addTransceiver(
            MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
        )
        control = pc.createDataChannel(Protocol.CONTROL_CHANNEL, DataChannel.Init())
        echo = pc.createDataChannel(
            ECHO_CHANNEL,
            DataChannel.Init().apply {
                ordered = false
                maxRetransmits = 0
            },
        )
        control.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary) return
                when (
                    val m = Protocol.decodeControl(
                        Charsets.UTF_8.decode(buffer.data).toString(),
                    )
                ) {
                    is Protocol.Link -> {
                        link = m
                        onProgress(TestProgress(measuring = true, link = m))
                    }

                    is Protocol.TestResult -> verdict = m

                    else -> Unit
                }
            }
        })
        echo.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) {}
            override fun onStateChange() {
                if (echo.state() == DataChannel.State.OPEN) opened.complete(true)
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val text = Charsets.UTF_8.decode(buffer.data).toString()
                synchronized(meter) { meter.received(text, nowMs()) }
            }
        })
    }

    suspend fun run(answer: suspend (String) -> String): ConnectionResult {
        onProgress(TestProgress(measuring = false, link = null))
        val offer = suspendCoroutine { cont ->
            pc.createOffer(
                object : SdpAdapter() {
                    override fun onCreateSuccess(sdp: SessionDescription) = cont.resume(sdp)
                    override fun onCreateFailure(error: String?) =
                        cont.resumeWithException(IllegalStateException("Offer: $error"))
                },
                MediaConstraints(),
            )
        }
        set(offer, local = true)
        withTimeoutOrNull(GATHER_MS) { gathered.await() }
        val sdp = attempt { answer(pc.localDescription?.description ?: offer.description) }
            .getOrElse { return ConnectionResult.Failed(it.message ?: it.toString()) }
        set(SessionDescription(SessionDescription.Type.ANSWER, sdp), local = false)

        if (withTimeoutOrNull(CONNECT_MS) { opened.await() } != true) {
            return ConnectionResult.Failed(ConnectionTestText.NOT_REACHED)
        }
        onProgress(TestProgress(measuring = true, link = link))

        // Pings every 100 ms until the verdict is in (and at least ten are out), then the last
        // ones get their time to come back.
        val verdictBy = nowMs() + PingMeter.VERDICT_WAIT_MS
        while (sent() < PingMeter.MIN_PINGS || (verdict == null && nowMs() < verdictBy)) {
            val seq = synchronized(meter) { meter.send(nowMs()) }
            echo.send(DataChannel.Buffer(Charsets.UTF_8.encode(seq.toString()), false))
            delay(PingMeter.PING_EVERY_MS)
        }
        while (!synchronized(meter) { meter.settled(nowMs()) }) delay(50)
        val report = synchronized(meter) { meter.report(link, verdict) }
        if (report.sent == report.lost) return ConnectionResult.Failed(ConnectionTestText.NO_ECHO)
        return ConnectionResult.Ok(report)
    }

    private fun sent() = synchronized(meter) { meter.sent }

    private suspend fun set(sdp: SessionDescription, local: Boolean) = suspendCoroutine { cont ->
        val done = object : SdpAdapter() {
            override fun onSetSuccess() = cont.resume(Unit)
            override fun onSetFailure(error: String?) =
                cont.resumeWithException(IllegalStateException("Description: $error"))
        }
        if (local) pc.setLocalDescription(done, sdp) else pc.setRemoteDescription(done, sdp)
    }

    /** Lets go of the connection, off the caller's thread, as [Stream.close] does. */
    fun close() {
        Teardown.run {
            for (c in listOf(control, echo)) {
                c.unregisterObserver()
                c.close()
                c.dispose()
            }
            pc.close()
            pc.dispose()
        }
        Log.i(TAG, "connection test closed")
    }

    private fun nowMs(): Double = SystemClock.elapsedRealtimeNanos() / 1_000_000.0

    private fun toIceServer(s: IceServer): PeerConnection.IceServer =
        PeerConnection.IceServer.builder(s.urls).apply {
            s.username?.let { setUsername(it) }
            s.credential?.let { setPassword(it) }
        }.createIceServer()

    private companion object {
        const val TAG = "SovEmu.ConnectionTest"
        const val ECHO_CHANNEL = "connection-test"
        const val GATHER_MS = 1500L
        const val CONNECT_MS = 15_000L
    }
}
