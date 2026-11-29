package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import media.sovereign.sovemu.FilterPreview
import media.sovereign.sovemu.WebRtc
import media.sovereign.sovemu.core.DisplayFilter
import org.webrtc.VideoFrame

/**
 * The display filter page's preview: [still] (the paused game) drawn with [filter], the middle
 * of the picture at the size the game is drawn full screen, [drawnWidth] × [drawnHeight] pixels
 * (the stream view's own), so it looks as it will once chosen. Without a still (the game had not
 * drawn when it paused) it says so.
 */
@Composable
internal fun FilterPreviewBox(
    still: VideoFrame?,
    filter: DisplayFilter,
    drawnWidth: Int,
    drawnHeight: Int,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.Black)
            .border(1.dp, Sov.Edge, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (still == null) {
            Text(
                "No picture to preview",
                color = Sov.Slate400,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            val context = LocalContext.current
            val preview = remember { FilterPreview(context, WebRtc.egl.eglBaseContext) }
            DisposableEffect(preview) { onDispose { preview.release() } }
            AndroidView(
                { preview },
                Modifier.fillMaxSize().padding(1.dp),
                update = {
                    it.drawAt(drawnWidth, drawnHeight)
                    it.filter = filter
                    it.show(still)
                },
            )
        }
    }
}
