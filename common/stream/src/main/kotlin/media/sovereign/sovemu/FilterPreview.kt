package media.sovereign.sovemu

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import java.util.concurrent.CountDownLatch
import media.sovereign.sovemu.core.DisplayFilter
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.VideoFrame

/**
 * A small window onto a still of the game ([StreamView.held]) drawn with a [filter] that is
 * not chosen yet: the in-game menu's *Display filter* page shows the one under the focus here,
 * before it is picked. It shows the middle of the picture at the size the game is drawn full
 * screen ([drawAt]), so scanlines, a CRT's mask and an LCD's grid look as they will, which a
 * picture shrunk to fit would hide. A [TextureView], so the menu's panel draws around it as it
 * draws any view.
 */
class FilterPreview(context: Context, egl: EglBase.Context) :
    TextureView(context),
    TextureView.SurfaceTextureListener {
    private val renderer = EglRenderer("filter-preview")
    private val drawer = FilterDrawer(StreamView.filterSource(context))
    private var frame: VideoFrame? = null

    init {
        renderer.init(egl, EglBase.CONFIG_PLAIN, drawer)
        surfaceTextureListener = this
    }

    /** The filter it is drawn with; the still is drawn again at once. */
    var filter: DisplayFilter
        get() = drawer.filter
        set(value) {
            if (value == drawer.filter) return
            drawer.filter = value
            draw()
        }

    /** Draws [still] (kept by its owner, which may release it once this is [release]d). */
    fun show(still: VideoFrame?) {
        frame = still
        still?.let { renderer.setLayoutAspectRatio(it.rotatedWidth.toFloat() / it.rotatedHeight) }
        draw()
    }

    /** The size, in pixels, the game is drawn at full screen: the still is drawn at it. */
    fun drawAt(width: Int, height: Int) {
        drawer.drawAt(width, height)
        draw()
    }

    private fun draw() {
        frame?.let { renderer.onFrame(it) }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderer.createEglSurface(surface)
        draw()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) =
        draw()

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        val done = CountDownLatch(1)
        renderer.releaseEglSurface(done::countDown)
        done.await()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    fun release() {
        frame = null
        renderer.release()
    }
}
