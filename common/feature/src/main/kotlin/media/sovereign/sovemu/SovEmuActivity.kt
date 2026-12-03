package media.sovereign.sovemu

import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.util.concurrent.Executors
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import media.sovereign.sovemu.core.AuthState
import media.sovereign.sovemu.core.ClientInfo
import media.sovereign.sovemu.core.DeepLink
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.IdlePicker
import media.sovereign.sovemu.core.LinkLanding
import media.sovereign.sovemu.core.ServerChooser
import media.sovereign.sovemu.core.ServerMove
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.UsbPadKind
import media.sovereign.sovemu.core.UsbPadState
import media.sovereign.sovemu.ui.HomeViewModel
import media.sovereign.sovemu.ui.LaunchPage
import media.sovereign.sovemu.ui.LaunchScreens
import media.sovereign.sovemu.ui.LocalApi
import media.sovereign.sovemu.ui.LocalBackground
import media.sovereign.sovemu.ui.LocalClientKind
import media.sovereign.sovemu.ui.Nav
import media.sovereign.sovemu.ui.PlayerScreen
import media.sovereign.sovemu.ui.PlayerViewModel
import media.sovereign.sovemu.ui.QuitConfirm
import media.sovereign.sovemu.ui.QuitOnRootBack
import media.sovereign.sovemu.ui.Screensaver
import media.sovereign.sovemu.ui.SearchViewModel
import media.sovereign.sovemu.ui.Section
import media.sovereign.sovemu.ui.SignInTvViewModel
import media.sovereign.sovemu.ui.SovTheme
import media.sovereign.sovemu.ui.Start
import media.sovereign.sovemu.ui.rememberViewModelStoreOwner
import media.sovereign.sovemu.ui.scanlines

/**
 * The app: every app's `MainActivity` extends it, as an `@AndroidEntryPoint`, and Hilt hands it
 * what lives as long as the process (the settings, the server and its session, the library's
 * state) and which app it is ([clientInfo]). The TV apps draw for a D-pad from the sofa and type
 * with the app's own keyboard; the phone and tablet app draws for touch and shows the touch
 * controller. What lives with the window (controllers, music, the screensaver's timer, input
 * routing) is made here; the app over it is [SovEmuApp], drawing its app's [surface].
 */
abstract class SovEmuActivity : ComponentActivity() {
    // Injected by the app's MainActivity (Hilt cannot construct an activity).
    @Inject lateinit var clientInfo: ClientInfo

    @Inject lateinit var settings: Settings

    @Inject lateinit var api: SovEmuApi

    @Inject lateinit var store: Store

    /** True in the Android TV and Fire TV apps, false in the phone and tablet app. */
    private val tv: Boolean get() = clientInfo.tv

    /** This app's screens: the TV apps' or the phone and tablet app's. */
    protected abstract val surface: Surface

    /** What the app over this activity shares with it. */
    private lateinit var shell: Shell

    private lateinit var presence: InputPresence
    private val controller = Controller()

    // Wired pads Android has no driver for (Fire OS has none for Xbox pads), read over USB here
    // and given to this activity as the key and motion events any other pad sends.
    private lateinit var usbPads: UsbControllers
    private val usbEvents = UsbPadEvents(
        keys = ::dispatchKeyEvent,
        motion = ::dispatchGenericMotionEvent,
        // A game being played, or the remap screen waiting: straight here, every button itself.
        direct = {
            controller.capturing ||
                (::shell.isInitialized && shell.playing && controller.toGame)
        },
        // Anything else through Android's input, to whichever of this app's windows has the
        // focus (an open menu is a window of its own).
        inject = { event -> injector.execute { injectKey(event) } },
        // The stick's repeats in the menus, on the main thread the pad's reports arrive on.
        after = { delayMs, block ->
            val run = Runnable(block)
            usbRepeats.postDelayed(run, delayMs)
            ({ usbRepeats.removeCallbacks(run) })
        },
    )
    private val usbRepeats = Handler(Looper.getMainLooper())

    /** Injects off the main thread, which Android's injection must not be called from, in order. */
    private val injector = Executors.newSingleThreadExecutor()
    private val instrumentation = Instrumentation()

    private fun injectKey(event: KeyEvent) {
        try {
            instrumentation.sendKeySync(event)
        } catch (e: SecurityException) {
            // Another app's window has the focus (a system dialog): not ours to give keys to.
            Log.i("SovEmu.Input", "USB pad key not delivered: ${e.message}")
        }
    }
    private lateinit var music: MenuMusic

    /** The app is in the foreground (the menus' music plays only then). */
    private var foreground = false

    /** When the app went to the background (monotonic), for the picker that returns after idle. */
    private var backgroundedAt: Long? = null

    /** The screensaver: shown after a while without input, while the app is in the foreground. */
    private val idle = Idle()

    /** The key whose press ended the screensaver: its release is swallowed too. */
    private var swallowKey: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Awake while the app is open: after a while without input it shows its own screensaver
        // (game videos), rather than the TV dimming or sleeping.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Compose paints every pixel: the window's own background would be a wasted full-screen
        // fill on every frame (fill rate is what a TV's GPU runs out of first).
        window.setBackgroundDrawable(null)
        // Joystick motion is batched to the display's frame by default, so a D-pad that reports
        // as hat axes (Xbox, DualSense) and the sticks reached the game up to a frame late.
        // Unbuffered, each event is dispatched as it arrives (API 30+; Fire OS 7 keeps batching).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.requestUnbufferedDispatch(InputDevice.SOURCE_JOYSTICK)
        }
        ClientEvents.attach(this, clientInfo, api, lifecycleScope)
        // WebRTC's factory and the device's decoders, ready before the first game asks.
        lifecycleScope.launch { WebRtc.warm(applicationContext) }
        controller.start(this)
        usbPads = UsbControllers(
            this,
            object : UsbControllers.Sink {
                override fun connected(id: Int, name: String, kind: UsbPadKind) =
                    controller.connectUsb(id, name, kind)

                override fun changed(id: Int, state: UsbPadState, atMs: Long) =
                    usbEvents.changed(id, state, atMs)

                override fun disconnected(id: Int) {
                    usbEvents.gone(id)
                    controller.disconnectUsb(id)
                }
            },
        )
        controller.usbRumble = usbPads::rumble
        usbPads.start()
        presence = InputPresence(this, controller, tv)
        music = MenuMusic(this, api, lifecycleScope)
        shell = Shell(
            settings, api, store, controller, presence, idle, lifecycleScope,
            onMusic = ::updateMusic,
            keepScreenOn = { on ->
                if (on) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            },
            quit = ::finish,
            say = ::say,
        )
        // Each new track named in a toast at the top left.
        music.onTrack = { shell.trackStarted(it) }
        // The music is the signed-in server's: read afresh for each account and server.
        lifecycleScope.launch {
            api.session.state.collect { auth ->
                val account = (auth as? AuthState.Authenticated)?.accountId
                music.signedIn(account?.let { "${settings.serverUrl}|$it" })
            }
        }
        // Where the app opens, from the accounts stored for the server (no request): undispatched,
        // so the state is decided before the first frame.
        lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) { api.session.start() }
        if (settings.serverUrl.isNotEmpty() && api.session.allAccounts.value.isNotEmpty()) {
            // The server's sign-in details, asked again on each launch it can be reached (the
            // stored copy lets a sign-in refresh when it cannot).
            lifecycleScope.launch { attempt { api.bootstrap() } }
        }
        // A deep link the app was opened with; not again when the window is made afresh.
        if (savedInstanceState == null) open(intent)
        setContent {
            // Artwork goes through the API's client (its timeouts; /media URLs are signed).
            setSingletonImageLoaderFactory { context ->
                ImageLoader.Builder(context)
                    .components { add(OkHttpNetworkFetcherFactory(callFactory = { api.client })) }
                    .build()
            }
            SovTheme(tv) {
                CompositionLocalProvider(
                    LocalApi provides api,
                    LocalClientKind provides clientInfo.kind,
                ) {
                    surface.Host { SovEmuApp(shell, surface) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    /**
     * Opens a deep link (`sovemu://`, [DeepLink]): on the server in use, the signed-in app opens
     * it ([Shell.pendingLink]); on another server with accounts here, the app moves there first,
     * as *Choose a server* does. A link to a server nobody here is signed in to is refused.
     */
    private fun open(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val link = intent.dataString?.let(DeepLink::parse) ?: return
        val accounts = api.session.allAccounts.value
        when (val landing = LinkLanding.of(link, accounts, settings.serverUrl)) {
            LinkLanding.Here -> shell.pendingLink = link

            LinkLanding.Unknown ->
                say("Sign in to ${link.server} on this ${clientInfo.kind.noun} to open its links")

            is LinkLanding.Move -> {
                // Moving server ends the game being played: the link is left for after it.
                if (shell.playing) {
                    say("Leave the game to open a link to ${link.server}")
                    return
                }
                shell.pendingLink = link
                lifecycleScope.launch {
                    val move = ServerChooser(api, api.session).choose(landing.server)
                    if (move is ServerMove.Failed) {
                        shell.pendingLink = null
                        say(move.message)
                    }
                }
            }
        }
    }

    private fun say(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun updateMusic() = music.play(shell.menusWantMusic && foreground)

    override fun onStart() {
        super.onStart()
        foreground = true
        idle.started()
        updateMusic()
        // Back after a long while: whoever picks up the remote now chooses who they are.
        val now = SystemClock.elapsedRealtime()
        if (IdlePicker.shouldShow(
                backgroundedAt,
                now,
                api.session.accountsHere().size,
                shell.playing,
            )
        ) {
            lifecycleScope.launch { api.session.choose() }
        }
        backgroundedAt = null
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && shell.playing) controller.lostFocus()
    }

    override fun onStop() {
        foreground = false
        backgroundedAt = SystemClock.elapsedRealtime()
        // Out of sight, the screensaver ends: nothing could dismiss it, and its videos have sound.
        idle.stopped()
        updateMusic()
        super.onStop()
    }

    override fun onDestroy() {
        music.release()
        usbPads.stop()
        usbRepeats.removeCallbacksAndMessages(null)
        injector.shutdown()
        controller.stop()
        super.onDestroy()
    }

    // A remap screen waiting for an input gets it first. While playing (and no menu is open),
    // every controller event goes to the game. Otherwise the system handles them (D-pad focus,
    // A to click, B to go back).
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Any button ends the screensaver, and does nothing else (its release included).
        if (idle.on) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                idle.input()
                swallowKey = event.keyCode
            }
            return true
        }
        idle.input()
        if (swallowKey == event.keyCode) {
            if (event.action == KeyEvent.ACTION_UP) swallowKey = null
            return true
        }
        if (controller.captureKey(event)) return true
        // The guide/home button opens (and closes) the in-game menu: with only a controller in
        // hand, B goes to the game, so this and Select+Start are the ways out.
        if (shell.playing && event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_UP) controller.requestMenu()
            return true
        }
        if (shell.playing && controller.toGame && event.keyCode != KeyEvent.KEYCODE_BACK &&
            controller.onKey(event)
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (idle.on) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) idle.input()
            return true
        }
        idle.input()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        // A stick pushed well over (not resting noise) counts as input, and ends the screensaver.
        if (stickMoved(event) && idle.input()) return true
        if (idle.on) return true
        if (controller.captureMotion(event)) return true
        if (shell.playing && controller.toGame && controller.onMotion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }
}

/** The screensaver's choices, in minutes without input (0: never). */
internal val SCREENSAVER_CHOICES = listOf(3, 5, 10, 0)

private fun stickMoved(e: MotionEvent): Boolean {
    for (axis in STICK_AXES) if (kotlin.math.abs(e.getAxisValue(axis)) > 0.5f) return true
    return false
}

/** The axes [stickMoved] looks at: made once, not on every motion event. */
private val STICK_AXES = intArrayOf(
    MotionEvent.AXIS_X,
    MotionEvent.AXIS_Y,
    MotionEvent.AXIS_Z,
    MotionEvent.AXIS_RZ,
    MotionEvent.AXIS_HAT_X,
    MotionEvent.AXIS_HAT_Y,
)
