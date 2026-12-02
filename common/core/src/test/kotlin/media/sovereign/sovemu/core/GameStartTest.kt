package media.sovereign.sovemu.core

import media.sovereign.sovemu.core.graphql.type.StartPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The loading screen shows the server's bar, and only the connecting stretch is the app's. */
class GameStartTest {
    private fun status(
        phase: StartPhase = StartPhase.CONTENT,
        fraction: Double = 0.5,
        label: String = "Loading the game",
        detail: String = "",
        error: String? = null,
    ) = StartStatus(phase, fraction, label, detail, error)

    private fun screen(
        error: String? = null,
        progress: StartStatus? = null,
        bar: Double = 0.0,
        ready: Boolean = false,
        pictureShown: Boolean = false,
        waitedMs: Long = 0,
        loading: Protocol.Loading? = null,
    ) = GameStart.screen("THPS3", error, progress, bar, ready, pictureShown, waitedMs, loading)

    private fun loading(
        stage: String = Protocol.Loading.BOOTING,
        fraction: Double = 0.98,
        label: String = "Starting the game",
        detail: String = "",
    ) = Protocol.Loading(stage, fraction, label, detail)

    @Test
    fun `before the server says, the game's name`() {
        assertEquals(StartScreen("Starting THPS3…", "", 0.0), screen())
    }

    @Test
    fun `while the session starts, the server's label and detail over the forward-only bar`() {
        assertEquals(
            StartScreen("Loading the game", "32 of 64 MB · 5 s", 0.6),
            screen(progress = status(detail = "32 of 64 MB · 5 s"), bar = 0.6),
        )
        // A phase this app does not know is shown as the server words it.
        assertEquals(
            StartScreen("Applying the patch", "", 0.2),
            screen(progress = status(StartPhase.PATCH, 0.2, "Applying the patch"), bar = 0.2),
        )
    }

    @Test
    fun `a failed start shows the server's label and error without a bar`() {
        assertEquals(
            StartScreen("Could not start", "no core installed", null),
            screen(
                progress = status(
                    StartPhase.FAILED,
                    0.0,
                    "Could not start",
                    error = "no core installed",
                ),
                bar = 0.4,
            ),
        )
    }

    @Test
    fun `connecting eases from 0 85 towards 0 88, most of the way in 3 s`() {
        assertEquals(LaunchView("Connecting", "", 0.85), describeConnecting(0))
        val eased = listOf(0L, 1_000, 3_000, 5_000, 60_000).map { describeConnecting(it).fraction }
        assertTrue(eased.zipWithNext().all { (a, b) -> b > a })
        assertTrue(eased.last() < 0.88)
        assertEquals(0.85 + 0.03 * (1 - kotlin.math.exp(-1.0)), eased[2], 1e-9)
        assertEquals("", describeConnecting(2_900).detail)
        assertEquals("4 s", describeConnecting(4_200).detail)
        assertEquals(
            StartScreen("Connecting", "", 0.85),
            screen(progress = status(StartPhase.READY, 0.85, "Ready"), ready = true),
        )
    }

    @Test
    fun `once connected, the worker's loading bar`() {
        assertEquals(
            StartScreen("Checking your connection", "", 0.91),
            screen(ready = true, loading = loading("checking", 0.91, "Checking your connection")),
        )
        assertEquals(
            StartScreen("Starting the game", "4 s", 0.98),
            screen(ready = true, waitedMs = 4_000, loading = loading(detail = "4 s")),
        )
    }

    @Test
    fun `a long wait for the picture adds how to leave`() {
        assertEquals(
            "21 s · still no picture: Back opens the menu",
            screen(ready = true, waitedMs = 21_000, loading = loading(detail = "21 s"))!!.detail,
        )
        assertEquals(
            "still no picture: Back opens the menu",
            describeLoading(
                loading(Protocol.Loading.CONTINUING, label = "Loading your save"),
                21_000,
            )
                .detail,
        )
        // Not while the connection is still being checked.
        assertEquals(
            "",
            describeLoading(loading("checking", 0.9, "Checking your connection"), 21_000).detail,
        )
    }

    @Test
    fun `the bar never moves backwards`() {
        val bar = ForwardOnly()
        assertEquals(0.9, bar.next(0.9), 0.0)
        // Connecting again after the check had begun: the bar holds.
        assertEquals(0.9, bar.next(describeConnecting(0, attempt = 1).fraction), 0.0)
        assertEquals(1.0, bar.next(2.0), 0.0)
    }

    @Test
    fun `ids are ones the server accepts`() {
        assertTrue(Regex("^[A-Za-z0-9_-]{8,64}$").matches(newStartId()))
    }

    @Test
    fun `a connection made again says so, and giving up says why`() {
        assertEquals("Reconnecting", describeConnecting(500, attempt = 1).label)
        val ready = { failed: Boolean ->
            GameStart.screen(
                "Nova",
                error = null,
                progress = null,
                bar = 0.9,
                ready = true,
                pictureShown = false,
                waitedMs = 0,
                attempt = 2,
                connectionFailed = failed,
            )
        }
        assertEquals(StartScreen("Reconnecting", "", 0.85), ready(false))
        assertEquals(
            StartScreen(
                "Could not connect to the game",
                "The server's game ports may be unreachable from here",
            ),
            ready(true),
        )
    }

    @Test
    fun `the background shows where the player left off, else the game, else its box blurred`() {
        // Continuing: the save's own screenshot, so the player sees where they will be.
        assertEquals(
            LoadingBackground("save.png", pixelated = true, blurred = false),
            loadingBackground("save.png", "shot.webp", "box.webp"),
        )
        assertEquals(
            LoadingBackground("shot.webp", pixelated = false, blurred = false),
            loadingBackground(null, "shot.webp", "box.webp"),
        )
        assertEquals(
            LoadingBackground("box.webp", pixelated = false, blurred = true),
            loadingBackground(null, null, "box.webp"),
        )
        // No picture at all: the system's colour.
        assertNull(loadingBackground(null, null, null))
        assertNull(loadingBackground("", "", ""))
    }

    @Test
    fun `the status line names the core and the picture`() {
        assertEquals("FCEUmm · 256×224 @ 60.10 fps", streamInfo("FCEUmm", 256, 224, 60.0988))
    }

    @Test
    fun `the first picture ends the loading screen`() {
        assertNull(screen(ready = true, pictureShown = true, waitedMs = 30_000))
    }

    @Test
    fun `an error wins, without a bar`() {
        assertEquals(
            StartScreen("Connection failed"),
            screen(error = "Connection failed", ready = true, pictureShown = true),
        )
        assertEquals(StartScreen("Could not start: x"), screen(error = "Could not start: x"))
    }

    @Test
    fun theLoadingScreenSaysHowToQuit() {
        // The menu (with Quit) opens with Back on a remote, Select+Start on a controller; as
        // terse as the web's, so it sits under the bar in one short line.
        assertEquals("Menu: Back / Select+Start", GameStart.MENU_HINT)
    }
}
