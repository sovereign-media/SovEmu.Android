package media.sovereign.sovemu

import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Landscape while a game is on screen, either way up (the sensor picks): a console's picture and
 * the touch controller are drawn for it. The orientation before is put back as the player closes.
 * The activity handles the change itself (`configChanges`), so the session carries on through it.
 *
 * The status and navigation bars are hidden meanwhile, so the touch controller has the screen's
 * corners (a swipe from an edge shows them for a moment), and shown again as the player closes.
 */
@Composable
fun LandscapeWhilePlaying() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        bars?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            if (before != null) activity.requestedOrientation = before
        }
    }
}
