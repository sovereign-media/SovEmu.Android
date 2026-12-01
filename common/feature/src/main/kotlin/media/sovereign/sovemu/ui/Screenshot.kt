package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import media.sovereign.sovemu.core.assetCacheKey
import media.sovereign.sovemu.core.fitWithin
import media.sovereign.sovemu.core.shotAspect

/**
 * A save's screenshot. The server keeps the core's frame as it drew it (256×224 for a SNES,
 * 512×240 for some PlayStation screens), so it is stretched here to the shape the player shows
 * the game at ([aspect], `SaveSlot.screenshotAspect`; 4:3 when not known), unsmoothed, and sits
 * whole on black in a box of another shape ([box]; the shot's own shape when the box takes it).
 * Never cropped: a console frame's edges (a HUD, a score) are part of the picture.
 */
@Composable
fun Screenshot(path: String, aspect: Double?, modifier: Modifier = Modifier, box: Float? = null) {
    val api = LocalApi.current
    val context = LocalContext.current
    val url = api.media(path) ?: return
    val request = remember(url) {
        val key = assetCacheKey(url)
        ImageRequest.Builder(context).data(url).memoryCacheKey(key).diskCacheKey(key).build()
    }
    val shape = shotAspect(aspect)
    val fit = fitWithin(shape, box ?: shape)
    // Black only round a shot that leaves bars: under one that fills its box it is never seen.
    val bars = fit.width < 1f || fit.height < 1f
    Box(
        modifier.then(if (bars) Modifier.background(Color.Black) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            request,
            null,
            Modifier.fillMaxWidth(fit.width).fillMaxHeight(fit.height),
            contentScale = ContentScale.FillBounds,
            filterQuality = FilterQuality.None,
        )
    }
}
