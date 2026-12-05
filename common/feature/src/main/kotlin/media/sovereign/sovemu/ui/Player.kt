package media.sovereign.sovemu.ui

import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import media.sovereign.sovemu.ClientEvents
import media.sovereign.sovemu.Controller
import media.sovereign.sovemu.LandscapeWhilePlaying
import media.sovereign.sovemu.Sessions
import media.sovereign.sovemu.Stream
import media.sovereign.sovemu.StreamView
import media.sovereign.sovemu.WebRtc
import media.sovereign.sovemu.attempt
import media.sovereign.sovemu.core.AUTO_SLOT
import media.sovereign.sovemu.core.ControllerText
import media.sovereign.sovemu.core.FrameLatency
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameModeState
import media.sovereign.sovemu.core.GameStart
import media.sovereign.sovemu.core.LatencyHistory
import media.sovereign.sovemu.core.PeerLink
import media.sovereign.sovemu.core.PeerState
import media.sovereign.sovemu.core.QualityNotice
import media.sovereign.sovemu.core.StatsSampler
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.keepConnected
import media.sovereign.sovemu.core.loadingBackground
import media.sovereign.sovemu.core.networkLabel
import media.sovereign.sovemu.core.networkRows
import media.sovereign.sovemu.core.pipelineRows
import media.sovereign.sovemu.core.qualityNotice
import media.sovereign.sovemu.core.streamInfo
import media.sovereign.sovemu.rememberLowLatencyWifi
import media.sovereign.sovemu.rememberMinimalPostProcessingSupported
import org.webrtc.VideoFrame

// The player: starts a game's session, streams it and takes its input. What it draws over the
// game is in the files beside it: the loading screen (GameSplash.kt), the in-game menu
// (InGameMenu.kt), the stats overlay (StatsOverlay.kt) and the touch controller
// (TouchController.kt).

/** Systems whose picture keeps its own shape rather than a TV's 4:3: the handhelds, and the
 *  Vectrex's portrait tube. */
private val HANDHELDS = setOf(
    "gb", "gbc", "gba", "gamegear", "lynx", "ngp", "ngpc", "wswan", "wswanc", "virtualboy",
    "vectrex",
)

/**
 * How a game starts: from a save slot ([Continue] is the auto save's), from scratch, or asking
 * (Continue or Start over) when there is an auto save.
 */
sealed interface Start {
    data class FromSlot(val slot: Int) : Start
    data object New : Start
    data object Ask : Start

    companion object {
        val Continue: Start = FromSlot(AUTO_SLOT)
    }
}

/**
 * The player: starts the session, streams it, and shows on-screen controls when the device has
 * nothing else to play with ([touchControls], from [media.sovereign.sovemu.InputPresence]).
 *
 * Every way out goes through the in-game menu (resume, saves, controllers, quit): Back, the
 * guide/home button, Select+Start, or the on-screen menu button. Leaving stops the session,
 * even one still starting ([Sessions]); the worker writes its saves first.
 */
@Composable
fun PlayerScreen(
    model: PlayerViewModel,
    system: SystemSummary,
    /** Every system, for the controller settings' choice ([controllerSystems]). */
    systems: List<SystemSummary>,
    game: Game,
    start: Start,
    controller: Controller,
    touchControls: Boolean,
    /**
     * Nothing to play with (no controller, keyboard or touch screen): the player says to connect a
     * controller until one is ([media.sovereign.sovemu.InputPresence]).
     */
    controllerNeeded: Boolean = false,
    /** The stats overlay is on (a setting, kept across games). */
    stats: Boolean,
    onStatsChange: (Boolean) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    /** Paused (the in-game menu or the controllers screen is open): the screen may sleep. */
    onPaused: (Boolean) -> Unit = {},
) {
    val paused by rememberUpdatedState(onPaused)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The session and its start are the ViewModel's; the stream and the window are this screen's.
    val info by model.session.collectAsStateWithLifecycle()
    val startError by model.error.collectAsStateWithLifecycle()

    /** A lost connection, shown in place of the game (a failure to start is the ViewModel's). */
    var lost by remember { mutableStateOf<String?>(null) }
    val error = startError ?: lost

    /** The server's word on how far the start has got (null until it has said), and the bar. */
    val progress by model.progress.collectAsStateWithLifecycle()
    val bar by model.bar.collectAsStateWithLifecycle()

    /** How long the ready session has waited for its first picture. */
    var waitedMs by remember { mutableLongStateOf(0L) }
    var menuOpen by remember { mutableStateOf(false) }
    var stream by remember { mutableStateOf<Stream?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var controllersOpen by remember { mutableStateOf(false) }

    /** The stats overlay's rows, label and value; null while it is off or has no sample yet. */
    var readout by remember { mutableStateOf<List<Pair<String, String>>?>(null) }

    /** The stream's quality changed: the notice at the top of the screen, for a moment. */
    var quality by remember { mutableStateOf<QualityNotice?>(null) }

    /** The overlay's latency graph, and a count of its samples that redraws it once a second. */
    val latencyHistory = remember { LatencyHistory() }
    var latencySamples by remember { mutableIntStateOf(0) }

    /** The stream has connected once: a failure after that is a lost connection. */
    var everConnected by remember { mutableStateOf(false) }

    /** Connections given up on and made again so far ([Reconnect]). */
    var reconnects by remember { mutableIntStateOf(0) }

    /** Reconnecting gave up before the game's first picture. */
    var connectionFailed by remember { mutableStateOf(false) }

    /** The game has drawn, on this connection or an earlier one: a reconnect keeps it shown. */
    var pictured by remember { mutableStateOf(false) }

    /** The disc in the tray (1-based), for a multi-disc game. */
    val disc by model.disc.collectAsStateWithLifecycle()

    /**
     * Waiting for Continue or Start over (there is an auto save and the player was not asked yet).
     */
    val choice by model.choice.collectAsStateWithLifecycle()

    /** The screenshot of the save being continued, behind the loading screen. */
    val saveShot by model.saveShot.collectAsStateWithLifecycle()

    // The whole frame, scaled into the box below: never cropped (StreamView).
    val renderer = remember { StreamView(context, WebRtc.egl.eglBaseContext) }
    // The system's display filter, read alongside the start; the next frame draws a change.
    val displayFilter by model.displayFilter.collectAsStateWithLifecycle()
    LaunchedEffect(displayFilter) { renderer.filter = displayFilter }
    // The artwork framing the picture (its system's decoration), fetched alongside the start.
    val decoration by model.decoration.collectAsStateWithLifecycle()
    // The mappings in force go to the controllers' mixer as they arrive; anything the ViewModel
    // has to say shows for a moment.
    val mappings by model.mappings.collectAsStateWithLifecycle()
    LaunchedEffect(mappings) { mappings?.let(controller::setMappings) }
    val notice by model.notice.collectAsStateWithLifecycle()
    LaunchedEffect(notice) {
        notice?.let {
            toast = it
            model.noticeShown()
        }
    }

    // The game's stream, once its session has started: built by the ViewModel (it holds the API
    // and the start's ICE servers) into this screen's video view. A connection that fails, stays
    // disconnected or never connects is made again to the same session ([keepConnected]), up to
    // Reconnect.ATTEMPTS times; only one that never recovers is reported, and ends the game.
    // Every stream this screen built, closed with it (closing is idempotent): one finished
    // building as the screen left is closed too.
    val built = remember { Collections.synchronizedList(mutableListOf<Stream>()) }
    val newStream: suspend () -> Stream = {
        model.stream(context, controller, renderer, { state ->
            if (state == PeerState.CONNECTED) everConnected = true
        }, built::add)
    }
    // The first connection is built as soon as the server has answered the start, its offer
    // made and ICE gathered while the game loads: once the game is ready, only the offer's
    // round trip is left.
    val firstStream = remember { CompletableDeferred<Stream>() }
    LaunchedEffect(Unit) { firstStream.complete(newStream()) }
    LaunchedEffect(info) {
        val session = info ?: return@LaunchedEffect
        keepConnected({ attempt ->
            reconnects = attempt
            if (attempt > 0 && pictured) toast = "Reconnecting…"
            val s = if (attempt == 0) firstStream.await() else newStream()
            stream = s
            object : PeerLink {
                override val state: StateFlow<PeerState> = s.peerState
                override suspend fun connect() = s.connect(session.id)
                override fun close() = s.close()
            }
        })
        val kind = if (everConnected) "CONNECTION_LOST" else "CONNECTION_FAILED"
        ClientEvents.report(kind, "no connection after $reconnects reconnects", session.id)
        if (pictured) lost = "Lost the connection to the game" else connectionFailed = true
    }
    // Select+Start's press, the guide button or the on-screen menu button (Controller), for as
    // long as the screen is open.
    LaunchedEffect(Unit) {
        controller.menuRequests.collect { if (!controllersOpen) menuOpen = !menuOpen }
    }
    // A still of the picture as the game pauses, for the display filter page's preview and to
    // draw the game again behind the menu when its filter changes (a paused game sends no frames).
    var still by remember { mutableStateOf<VideoFrame?>(null) }
    // With the menu open the game gets nothing, and controllers navigate the menu instead.
    LaunchedEffect(menuOpen, controllersOpen, stream) {
        val isPaused = menuOpen || controllersOpen
        controller.toGame = !isPaused
        paused(isPaused)
        if (isPaused && stream != null && still == null) {
            // The next frame, kept before the game pauses: at most a frame's wait and a copy of
            // a few milliseconds, while the menu is already up.
            if (renderer.hold()) still = renderer.held
        } else if (!isPaused) {
            still = null
            renderer.letGo()
        }
        stream?.suspended = isPaused
    }
    // The stream's stats: sampled once a second from the moment the stream exists, as on the
    // web, and each sample sent to the worker once the channel is open. Before the first picture
    // the worker checks the connection with them (the round trip and the path, #243); then it
    // adapts the video bitrate to how this device keeps up and logs them beside its own health
    // lines (`client stats` in the server's log). With the overlay on
    // they are also shown, and echoed to logcat (`adb logcat -s SovEmu.Stats`).
    // Wi-Fi without power saving, for as long as the player is open (the TV's game mode is the
    // whole app's: TvGameMode); whether it is held goes to the worker with the stats.
    LandscapeWhilePlaying()
    val wifiLock = rememberLowLatencyWifi()
    // Keyed on the stream alone: the overlay's switch only changes what is shown, and restarting
    // the loop would lose the sampler's last reading, costing the worker a second or more of
    // the input it adapts by.
    val showStats by rememberUpdatedState(stats)
    LaunchedEffect(stats) {
        if (!stats) {
            readout = null
            latencyHistory.clear()
            latencySamples = 0
        }
    }
    // One tick a second for each connection, for all that counts time (each was a timer of its
    // own): the wait for the first picture, a picture that stops, and the stats.
    val gameModeSupported = rememberMinimalPostProcessingSupported()
    LaunchedEffect(stream) {
        readout = null
        latencyHistory.clear()
        latencySamples = 0
        waitedMs = 0
        val s = stream ?: return@LaunchedEffect
        val sampler = StatsSampler()
        var loggedMatch: FrameLatency.Match? = null
        var audioTick = 0
        // Counted again from each new connection, as the web does; a long wait adds a hint.
        val since = SystemClock.uptimeMillis()
        var lastFrames = renderer.frames
        var still = 0
        while (true) {
            delay(1000)
            if (info != null && !pictured && !s.firstFrame.value) {
                waitedMs = SystemClock.uptimeMillis() - since
            }
            // A picture that stops while playing (not paused in the menu) is reported once it has
            // been still for STALL_SECONDS. Before the first picture, the game is still starting.
            val frames = renderer.frames
            val playing = everConnected && s.firstFrame.value && !menuOpen && !controllersOpen
            still = if (playing && frames == lastFrames) still + 1 else 0
            lastFrames = frames
            if (still == STALL_SECONDS) {
                ClientEvents.report(
                    "STREAM_STALLED",
                    "no new picture for $STALL_SECONDS s",
                    info?.id,
                )
            }
            val reading = s.readStats() ?: break
            val sample = sampler.sample(reading, s.inputRtts.toList(), s.frameLatency.medianMs())
            // How the worker makes the stream follows, once it has said (old servers never do).
            val setup = s.decoder.value
            // Whether the TV's game mode took effect, not only whether it was asked for: as of
            // the display's last change (another HDMI input, another TV).
            val gameModeState = GameModeState.of(gameModeSupported.value)
            s.sendFacts(sample.facts(gameModeState.applied, wifiLock.value, setup))
            s.sendStats(sample.encode())
            // The audio's delays, every ten seconds, overlay or not.
            if (++audioTick % 10 == 0) sample.audioLogfmt()?.let { Log.i(STATS_TAG, it) }
            if (!showStats) continue
            readout = sample.rows() + ("TV game mode" to gameModeState.label) +
                pipelineRows(s.pipeline.value, sample.decoder, setup) +
                networkRows(s.link.value, s.pipeline.value?.video?.estimateKbps ?: 0)
            latencyHistory.add(
                sample.inputToFrameMs?.toDouble(),
                sample.estimateMs,
                sample.audioBufferMs,
            )
            latencySamples++
            Log.i(STATS_TAG, sample.logfmt())
            // How the measurement matches frames across the decoder, once it has learned it.
            val match = s.frameLatency.match
            if (match != loggedMatch) {
                Log.i(STATS_TAG, "frame_match=${match.name.lowercase()}")
                loggedMatch = match
            }
        }
    }
    // The stream's frame rate goes to the display, which may match it if it can do so
    // seamlessly.
    LaunchedEffect(stream) {
        val s = stream ?: return@LaunchedEffect
        s.pipeline.collect { now -> now?.let { renderer.setFrameRate(it.video.fps) } }
    }
    // The worker changed the stream's quality: its notice for a moment.
    LaunchedEffect(stream) {
        val s = stream ?: return@LaunchedEffect
        s.notices.collect { quality = qualityNotice(it) }
    }
    LaunchedEffect(quality) {
        if (quality != null) {
            delay(QUALITY_NOTICE_MS)
            quality = null
        }
    }
    // The loading screen stays until the game's first picture: a console's BIOS can boot for
    // seconds after the session is ready.
    val streamPicture by remember(stream) { stream?.firstFrame ?: flowOf(false) }
        .collectAsStateWithLifecycle(false)
    LaunchedEffect(streamPicture) { if (streamPicture) pictured = true }
    val pictureShown = pictured || streamPicture

    // The worker's check of the connection, for the network chip.
    val link by remember(stream) { stream?.link ?: flowOf(null) }
        .collectAsStateWithLifecycle(null)
    // The loading bar once connected, from the worker, until the first picture.
    val loading by remember(stream) { stream?.loading ?: flowOf(null) }
        .collectAsStateWithLifecycle(null)
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2000)
            toast = null
        }
    }

    // The window's part goes with the screen; the session stops when the ViewModel is cleared.
    DisposableEffect(Unit) {
        onDispose {
            synchronized(built) { built.forEach(Stream::close) }
            renderer.release()
        }
    }

    // Before the game is up there is nothing to resume: Back leaves.
    BackHandler { if (info == null) onExit() else menuOpen = !menuOpen }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        // The console's shape, centred, as on the web: 4:3 for a TV console, the screen's own for a
        // handheld. The whole frame is scaled into this box, never cropped; its decoration (if
        // any) frames it.
        val aspect = info?.let {
            if (system.id in HANDHELDS && it.height > 0) it.width.toFloat() / it.height else null
        } ?: (4f / 3f)
        Decorated(decoration, aspect) {
            AndroidView({ renderer }, Modifier.fillMaxSize())
        }
        // Input goes to the game while it starts too (some wait for a button), and Back opens the
        // menu over this screen, to quit a game that never draws.
        // Scoped: the wait ticks each second until the first picture, and redraws the splash
        // alone, not the whole player.
        Scoped {
            GameStart.screen(
                game.title,
                error,
                progress,
                bar,
                ready = info != null,
                pictureShown,
                waitedMs,
                loading,
                reconnects,
                connectionFailed,
            )?.let {
                Splash(
                    game,
                    system,
                    it,
                    choice,
                    background = loadingBackground(saveShot, game.image, game.cover ?: game.thumb),
                    status = info?.let { s -> streamInfo(s.core, s.width, s.height, s.fps) },
                    network = networkLabel(link?.path ?: ""),
                    covered = menuOpen || controllersOpen,
                )
            }
        }
        if (touchControls && !menuOpen && !controllersOpen && info != null && error == null &&
            !connectionFailed
        ) {
            val touchLayout by model.touchLayout.collectAsStateWithLifecycle()
            // The whole screen: the clusters sit in its corners, clear of the camera's band
            // (mid-edge) and with the system bars hidden while playing (LandscapeWhilePlaying).
            TouchController(controller, touchLayout, Modifier.fillMaxSize())
        }
        // A TV with only its remote: the game cannot be played until a controller connects (the
        // remote never plays). Shown from the start, so there is time to fetch one while it loads.
        if (controllerNeeded && !menuOpen && !controllersOpen && error == null &&
            !connectionFailed
        ) {
            ConnectAController(
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 48.dp),
            )
        }
        // Read inside the overlay, so its refresh each second recomposes only the overlay.
        StatsOverlay(
            { readout },
            latencyHistory,
            { latencySamples },
            Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(12.dp),
        )
        quality?.let {
            QualityChip(
                it,
                Modifier
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp),
            )
        }
        toast?.let {
            Text(
                it,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Sov.Overlay)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (controllersOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Sov.DialogScrim)
                    .safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                ControllerSettings(
                    controller,
                    model.controllerSettings,
                    controllerSystems(systems, system.id),
                    onClose = {
                        controllersOpen = false
                        menuOpen = true
                    },
                )
            }
        } else if (menuOpen) {
            InGameMenu(
                game, system,
                filterPreview = { filter, modifier ->
                    FilterPreviewBox(still, filter, renderer.width, renderer.height, modifier)
                },
                onResume = { menuOpen = false },
                saves = model::saves,
                cheats = { first ->
                    // The page draws; its state and the calls behind it are this screen's, loaded
                    // as the page opens.
                    val cheatsModel = remember(game.id) { model.cheats() }
                    LaunchedEffect(cheatsModel) { cheatsModel.load() }
                    val cheats by cheatsModel.cheats.collectAsStateWithLifecycle()
                    val message by cheatsModel.message.collectAsStateWithLifecycle()
                    CheatsPage(
                        cheats,
                        message,
                        cheatsModel::toggle,
                        cheatsModel::delete,
                        cheatsModel::add,
                        first = first,
                    )
                },
                discs = info?.discs ?: 1,
                disc = disc,
                onDisc = { n ->
                    scope.launch {
                        toast = model.setDisc(n)
                        menuOpen = false
                    }
                },
                onSaveTo = { slot ->
                    scope.launch {
                        toast = model.saveTo(slot)
                        menuOpen = false
                    }
                },
                onLoadFrom = { slot ->
                    scope.launch {
                        val name = if (slot == AUTO_SLOT) "the auto save" else "slot $slot"
                        toast = model.loadFrom(slot, name)
                        menuOpen = false
                    }
                },
                onControllers = {
                    model.openControllers()
                    menuOpen = false
                    controllersOpen = true
                },
                displayFilter = displayFilter,
                onDisplayFilter = { filter ->
                    // The menu stays open, back on its main page. The game shows the filter
                    // from its next frame (a paused game sends none until it resumes).
                    model.setDisplayFilter(filter)
                    toast = filter.label
                },
                stats = stats,
                onStatsChange = onStatsChange,
                onQuit = onExit,
                status = info?.let { s -> streamInfo(s.core, s.width, s.height, s.fps) },
                network = networkLabel(link?.path ?: ""),
            )
        }
    }
}

/** Seconds without a new video frame, while playing, before it is reported as a stall. */
private const val STALL_SECONDS = 3

/** How long a notice of a change in quality stays at the top of the screen (Sovereign's 5 s). */
private const val QUALITY_NOTICE_MS = 5000L

/** The player's line while nothing can play the game: connect a controller, and Back for the menu. */
@Composable
private fun ConnectAController(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Sov.Overlay)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LucideIcon(Lucide.Gamepad2, size = 32.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                ControllerText.NEEDED,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(ControllerText.NEEDED_HINT, color = Sov.Slate300, fontSize = 14.sp)
        }
    }
}

/**
 * A recomposition scope of its own: state [content] reads recomposes [content] alone, not the
 * composable it sits in (an inline `Box` makes none).
 */
@Composable
private fun Scoped(content: @Composable () -> Unit) = content()
