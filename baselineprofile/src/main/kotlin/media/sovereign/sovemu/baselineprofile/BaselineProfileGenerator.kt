package media.sovereign.sovemu.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which classes and methods the app runs on the way through its most travelled screens,
 * so ART compiles them ahead of time instead of interpreting them on first sight: on a TV stick
 * that is why the first scroll of a grid stutters and the second does not.
 *
 * Three walks, each from a fresh launch: [startup], to Home (the startup profile, laid out first
 * in the app's dex, as well as the baseline); [browse], what a person does on opening the app on
 * a TV (cross Home's rows, open a system, scroll its games, open a game's panel, come back, and
 * search); and [game], a game started from Continue playing, its in-game menu opened and the game
 * quit (the loading screen, the stream's set-up and the menu). The game needs a server whose
 * games start: SovEmu.Proofs' demo, with its proof core, does.
 *
 * One generator for both TV apps: `:baselineprofile` drives the Android TV app and
 * `:baselineprofile-firetv` the Fire TV app, each naming its package in the `targetPackage`
 * instrumentation argument, so each profile names its own app's classes.
 *
 * **Sign the app in first**, to a server with games: the release-shaped build the generator
 * installs (`nonMinifiedRelease`, the release's package, without the debug build's `.debug`), so
 * install that and sign it in, and the generator installs over it, keeping the sign-in. The run
 * uninstalls it at the end, so sign in again before each run. Every step waits for what
 * it needs and carries on regardless; check the generated file names `SystemKt`, `HomeKt`
 * and `SystemPartsKt`, not only that the build passed.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    /** Launch to Home with its rows loaded: the startup profile. */
    @Test
    fun startup() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        home()
    }

    @Test
    fun browse() = rule.collect(packageName = PACKAGE) {
        home()
        // Out of the dock, which has the first focus, and down Home's rows until a system's card
        // shows.
        press { device.pressDPadRight() }
        var tries = 0
        while (!device.wait(Until.hasObject(By.text(GAMES)), 5_000) && tries++ < 4) {
            press { device.pressDPadDown() }
        }
        // A system: its card (the line under it ends "… · 14 games"), its grid scrolled, a
        // game's panel opened, then back to Home. The caption is not what opens it: the tile
        // above its two lines is. Before the rows are crossed, which can scroll it away.
        device.findObject(By.text(GAMES))?.let { caption ->
            val line = caption.visibleBounds
            device.click(line.centerX(), line.top - line.height() * 3)
            device.wait(Until.gone(By.text(GAMES)), 10_000)
            device.waitForIdle()
            repeat(6) { press { device.pressDPadDown() } }
            repeat(3) { press { device.pressDPadRight() } }
            press { device.pressDPadCenter() }
            press { device.pressBack() }
            press { device.pressBack() }
        }
        // Home's rows, crossed with the D-pad.
        repeat(4) { press { device.pressDPadDown() } }
        repeat(3) { press { device.pressDPadRight() } }
        // Search, from the dock: the closed dock names it, the open one shows it, and it opens
        // as it takes focus, which redraws its entries.
        click(By.desc("Search")) || click(By.text("Search"))
        device.waitForIdle()
        press { device.pressBack() }
    }

    /**
     * A game: the first of Continue playing, its panel's first button (Continue), past the
     * question a device with no controller asks, until the game shows; then its menu, and Quit.
     * Nothing to continue (no Continue playing row): nothing to walk.
     */
    @Test
    fun game() = rule.collect(packageName = PACKAGE) {
        home()
        if (!device.hasObject(By.text("Continue playing"))) return@collect
        // The hero's ticker, then the row under it: its first card.
        press { device.pressDPadRight() }
        press { device.pressDPadDown() }
        press { device.pressDPadCenter() }
        device.wait(Until.hasObject(By.text(Pattern.compile("Continue|Play"))), 10_000)
        press { device.pressDPadCenter() }
        if (device.wait(Until.hasObject(By.text("Start anyway")), 3_000)) {
            click(By.text("Start anyway"))
        }
        // The game on screen: its picture is a video surface, so wait on the stream's own words.
        device.wait(Until.gone(By.text(Pattern.compile("Connecting|Loading.*|Starting.*"))), 30_000)
        device.waitForIdle()
        Thread.sleep(GAME_MS)
        press { device.pressBack() }
        if (device.wait(Until.hasObject(By.text("Quit game")), 5_000)) click(By.text("Quit game"))
        device.wait(Until.hasObject(By.text("Continue playing")), 15_000)
        press { device.pressBack() }
    }

    /** A fresh launch, to Home with its rows loaded ("Systems" is also the dock's). */
    private fun MacrobenchmarkScope.home() {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.text("Systems")), 15_000)
    }

    /**
     * Clicks what [selector] finds, finding it again if it moved or redrew under the click;
     * false if there was nothing to click.
     */
    private fun MacrobenchmarkScope.click(selector: BySelector): Boolean {
        repeat(3) {
            try {
                val found = device.findObject(selector) ?: return false
                found.click()
                return true
            } catch (_: StaleObjectException) {
                device.waitForIdle(500)
            }
        }
        return false
    }

    private inline fun MacrobenchmarkScope.press(key: () -> Unit) {
        key()
        device.waitForIdle(500)
    }

    private companion object {
        /** The app to drive: the module's `targetPackage` argument, else the Android TV app. */
        val PACKAGE: String = InstrumentationRegistry.getArguments().getString("targetPackage")
            ?: "media.sovereign.sovemu.tv"

        /** How long the game plays before its menu opens: its stream and decoder well under way. */
        const val GAME_MS = 5_000L
        val GAMES: Pattern = Pattern.compile(".* · \\d+ games?")
    }
}
