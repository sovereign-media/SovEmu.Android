package media.sovereign.sovemu

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen is kept on only while a game is played, so the device's own screensaver and sleep
 * work everywhere else, as Amazon's Fire TV certification checks: the menus once held the screen
 * on for good.
 */
class KeepsScreenOnTest {
    @Test
    fun onlyWhileAGameIsPlayed() {
        assertTrue(keepsScreenOn(inGame = true, gamePaused = false))
        assertFalse("a paused game", keepsScreenOn(inGame = true, gamePaused = true))
        assertFalse("the menus", keepsScreenOn(inGame = false, gamePaused = false))
    }
}
