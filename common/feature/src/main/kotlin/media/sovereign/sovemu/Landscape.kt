package media.sovereign.sovemu

import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * Landscape while a game is on screen, either way up (the sensor picks): a console's picture and
 * the touch controller are drawn for it. The orientation before is put back as the player closes.
 * The activity handles the change itself (`configChanges`), so the session carries on through it.
 */
@Composable
fun LandscapeWhilePlaying() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (before != null) activity.requestedOrientation = before }
    }
}
