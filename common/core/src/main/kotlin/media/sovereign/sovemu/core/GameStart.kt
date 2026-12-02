package media.sovereign.sovemu.core

import java.util.Locale
import java.util.UUID
import kotlin.math.exp
import media.sovereign.sovemu.core.graphql.fragment.StartFields
import media.sovereign.sovemu.core.graphql.type.StartPhase

// The loading screen while a game starts (SovEmu's docs/GAMEPLAY.md, section 7): one bar from
// the moment the game is begun to its first picture, worked out by the server so every client
// shows the same. Before the game is ready it comes with each start status; once connected, in
// the worker's `loading` messages. Only the stretch between the two is this app's own: it is
// connecting, which only it can see.

/** What the server says about a start (`beginSession`, then `startProgress`). */
data class StartStatus(
    val phase: StartPhase,
    /** The loading bar: 0 to 1 along the whole start, what is happening, and how far. */
    val fraction: Double = 0.0,
    val label: String = "",
    /** The megabytes read, the seconds waited, or why the start failed. */
    val detail: String = "",
    val error: String? = null,
    /** The game, once [phase] is `READY`: what to connect to. */
    val session: SessionInfo? = null,
    /**
     * The ICE servers for this game's connections (the relay's credentials last a day), so
     * the connection is made ready while the game loads.
     */
    val iceServers: List<IceServer> = emptyList(),
)

fun StartFields.toStartStatus() = StartStatus(
    phase,
    fraction,
    label,
    detail,
    error,
    session?.sessionFields,
    iceServers,
)

/**
 * One line of the loading screen: [label], its [detail] (seconds waited, or why), [fraction]
 * 0..1 along the whole start.
 */
data class LaunchView(val label: String, val detail: String, val fraction: Double)

/** After this long without a picture the wait says how to get out of it. */
const val NO_PICTURE_HINT_MS = 20_000L

/** The client's connecting stretch of the bar (section 7): from the game being ready. */
private const val CONNECTING_FROM = 0.85
private const val CONNECTING_TO = 0.88

/** Most of the way through the connecting stretch in a few of these. */
private const val CONNECTING_EASE_MS = 3_000.0

/** Seconds are shown once a wait has lasted this long. */
private const val SECONDS_FROM_MS = 3_000L

/**
 * The session is ready and this app is reaching it (ICE, then DTLS, then the control channel):
 * nothing to show of the game yet, and the worker's `loading` comes once connected. Eased from
 * 0.85 towards 0.88, never arriving; "Reconnecting" once an earlier connection was given up on
 * ([attempt] > 0, [Reconnect]); the seconds once [waitedMs] reaches 3 s.
 */
fun describeConnecting(waitedMs: Long, attempt: Int = 0): LaunchView {
    val label = if (attempt > 0) "Reconnecting" else "Connecting"
    val within = 1 - exp(-waitedMs.coerceAtLeast(0) / CONNECTING_EASE_MS)
    return LaunchView(
        label,
        if (waitedMs >= SECONDS_FROM_MS) "${waitedMs / 1000} s" else "",
        CONNECTING_FROM + (CONNECTING_TO - CONNECTING_FROM) * within,
    )
}

/** The loading screen once reconnecting has given up ([Reconnect]), as the web words it. */
fun describeConnectionFailed(): LaunchView = LaunchView(
    "Could not connect to the game",
    "The server's game ports may be unreachable from here",
    0.0,
)

/**
 * The worker's [loading] bar as shown: its label, fraction and detail, with this app's hint on
 * how to get out appended once the game has been booting [waitedMs] without a picture.
 */
fun describeLoading(loading: Protocol.Loading, waitedMs: Long): LaunchView {
    val booting = loading.stage == Protocol.Loading.BOOTING ||
        loading.stage == Protocol.Loading.CONTINUING
    val detail = if (booting && waitedMs >= NO_PICTURE_HINT_MS) {
        listOf(loading.detail, NO_PICTURE_HINT).filter { it.isNotEmpty() }.joinToString(" · ")
    } else {
        loading.detail
    }
    return LaunchView(loading.label, detail, loading.fraction)
}

/** The hint for a long wait for the first picture (Back, where the web says Escape). */
const val NO_PICTURE_HINT = "still no picture: Back opens the menu"

/**
 * The loading screen's background: a picture ([url], a server path), and how it is drawn:
 * [pixelated], a save's screenshot at the console's own resolution, drawn with sharp pixels;
 * [blurred], box art, which is not a picture of the game being played, blurred into a backdrop.
 */
data class LoadingBackground(val url: String, val pixelated: Boolean, val blurred: Boolean)

/**
 * What the loading screen shows behind the start (#243), first found of: the screenshot of the
 * save being continued ([saveShot]), the game's own screenshot ([image]), its box art ([boxArt],
 * blurred). Null leaves the system's colour.
 */
fun loadingBackground(saveShot: String?, image: String?, boxArt: String?): LoadingBackground? =
    when {
        !saveShot.isNullOrEmpty() -> LoadingBackground(saveShot, pixelated = true, blurred = false)
        !image.isNullOrEmpty() -> LoadingBackground(image, pixelated = false, blurred = false)
        !boxArt.isNullOrEmpty() -> LoadingBackground(boxArt, pixelated = false, blurred = true)
        else -> null
    }

/** The loading screen's status line once the emulator is up: `FCEUmm · 256×224 @ 60.10 fps`. */
fun streamInfo(core: String, width: Int, height: Int, fps: Double): String =
    String.format(Locale.ROOT, "%s · %d×%d @ %.2f fps", core, width, height, fps)

/** Keeps a bar from ever moving backwards (a phase can report less than the one before). */
class ForwardOnly {
    private var max = 0.0

    fun next(fraction: Double): Double {
        max = maxOf(max, minOf(1.0, maxOf(0.0, fraction)))
        return max
    }
}

/** An id for following one start (letters, digits and dashes, as the server requires). */
fun newStartId(): String = UUID.randomUUID().toString()

/**
 * What the player's loading screen shows: [label] and [detail], over a bar at [fraction] (null:
 * no bar, an error).
 */
data class StartScreen(val label: String, val detail: String = "", val fraction: Double? = null)

/**
 * The loading screen, one state for the whole start: the server's progress while the session
 * starts, then the wait for the first picture once it is ready (a console's BIOS can boot for
 * seconds first, and continuing from a save waits for the core's first frame), then nothing.
 */
object GameStart {
    /**
     * Under the loading screen, how to get out: the in-game menu (which has Quit) opens over it.
     * A controller's B goes to the game while it starts (some wait for a button), so the menu is
     * Back on a remote, or Select+Start on a controller (its guide button works too). As terse
     * as the web's "Menu: Esc / Select+Start".
     */
    const val MENU_HINT = "Menu: Back / Select+Start"

    /**
     * [error] (a failure to start, or a lost connection) wins; then the session starting
     * ([ready] not yet), with the server's [progress] once it has said (a FAILED start shows
     * its label and why, without a bar); then, until [pictureShown], connecting until the
     * worker's [loading] is heard from ([waitedMs] since this connection began), then what it
     * says. [attempt] counts the connections given up on so far ([Reconnect]);
     * [connectionFailed]: reconnecting has given up before any picture. [bar] is the server's
     * last fraction before the game was ready.
     */
    fun screen(
        title: String,
        error: String?,
        progress: StartStatus?,
        bar: Double,
        ready: Boolean,
        pictureShown: Boolean,
        waitedMs: Long,
        loading: Protocol.Loading? = null,
        attempt: Int = 0,
        connectionFailed: Boolean = false,
    ): StartScreen? {
        if (error != null) return StartScreen(error)
        if (connectionFailed) {
            return describeConnectionFailed().let { StartScreen(it.label, it.detail) }
        }
        if (!ready) {
            progress ?: return StartScreen("Starting $title…", fraction = bar)
            if (progress.phase == StartPhase.FAILED) {
                return StartScreen(progress.label, progress.error ?: progress.detail)
            }
            return StartScreen(progress.label, progress.detail, bar)
        }
        if (pictureShown) return null
        val view = loading?.let { describeLoading(it, waitedMs) }
            ?: describeConnecting(waitedMs, attempt)
        return StartScreen(view.label, view.detail, view.fraction)
    }
}
