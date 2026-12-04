package media.sovereign.sovemu

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import media.sovereign.sovemu.core.DisplayFilter
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceEglRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * The game's video: every pixel of the console's frame, scaled to fill this view, whatever
 * shape the view is (the player sizes it: 4:3 for a TV console, the frame's own shape for a
 * handheld). Nothing is ever cropped.
 *
 * WebRTC's SurfaceViewRenderer crops each frame to the view's shape (its "layout aspect ratio"
 * is the view's), so a SNES frame (256×224, nearly square) drawn into a 4:3 view lost its top
 * and bottom. Here the layout aspect ratio is always the frame's own, so the renderer crops
 * nothing and stretches the whole frame onto the surface, drawn by [FilterDrawer] through the
 * system's display filter ([filter]; sharp pixels by default, each console pixel a solid block
 * rather than a blur).
 */
class StreamView(
    context: Context,
    egl: EglBase.Context,
    /** Where [hold] converts the paused picture. */
    private val convert: CoroutineDispatcher = Dispatchers.Default,
) : SurfaceView(context),
    VideoSink {
    private val renderer = SurfaceEglRenderer("stream")
    private val drawer = FilterDrawer(filterSource(context))

    /**
     * How the picture is drawn: settable at any time, from the main thread; the next frame shows
     * it, and so does the [held] one at once (a paused game sends none until it resumes).
     */
    var filter: DisplayFilter
        get() = drawer.filter
        set(value) {
            if (value == drawer.filter) return
            drawer.filter = value
            held?.let { renderer.onFrame(it) }
        }

    /**
     * A copy of the picture as the game paused ([hold]), kept while it is: drawn again when the
     * [filter] changes, and what a [FilterPreview] shows. A copy in memory, not the decoder's
     * own frame, which a hardware decoder needs back before it can give the next.
     */
    var held: VideoFrame? = null
        private set

    /**
     * Keeps a copy of the next frame drawn ([held]), waiting at most [timeoutMs] for it: called
     * as the game pauses. Costs nothing while the game plays: only this one frame is read back.
     * [captured] runs as soon as it has been (the game told to pause), before the copy is made:
     * see [holdInOrder]. Returns whether one came.
     */
    suspend fun hold(timeoutMs: Long = 250, captured: () -> Unit = {}): Boolean {
        val frame = holdInOrder(
            grab = {
                withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Bitmap> { done ->
                        val listener = EglRenderer.FrameListener { bitmap ->
                            if (done.isActive) done.resume(bitmap) else bitmap.recycle()
                        }
                        renderer.addFrameListener(listener, 1f, copier)
                        done.invokeOnCancellation { renderer.removeFrameListener(listener) }
                    }
                }
            },
            captured = captured,
            copy = HeldFrame::of,
            discard = Bitmap::recycle,
            convert = convert,
        ) ?: return false
        held?.release()
        held = frame
        return true
    }

    /** Lets the [held] frame go: the game plays again. */
    fun letGo() {
        held?.release()
        held = null
    }

    /** Copies a frame for [hold] as it is, at its own size. */
    private val copier = GlRectDrawer()

    init {
        renderer.init(
            egl,
            object : RendererCommon.RendererEvents {
                override fun onFirstFrameRendered() {}
                override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                    val (w, h) = if (rotation % 180 == 0) width to height else height to width
                    if (w > 0 && h > 0) renderer.setLayoutAspectRatio(w.toFloat() / h)
                }
            },
            EglBase.CONFIG_PLAIN,
            drawer,
        )
        holder.addCallback(renderer)
        holder.addCallback(object : SurfaceHolder.Callback {
            // A new surface has been told nothing yet.
            override fun surfaceCreated(holder: SurfaceHolder) = applyFrameRate()
            override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
    }

    /** The frame rate asked for ([setFrameRate]); 0 for none. */
    private var frameRate = 0f

    /**
     * Tells the display the stream's frame rate (the console's own, from the worker's pipeline:
     * 60.1 for a NES, 50 for a PAL game), so a display that can match it without a visible
     * switch does, and frames are not shown on an uneven cadence. Seamless switches only: a
     * mode change that blanks the screen mid-game is worse than the judder. Android 12+;
     * Android 11's call has no seamless-only choice, so it is not made there.
     */
    fun setFrameRate(fps: Double) {
        val rate = fps.toFloat()
        if (rate <= 0f || rate == frameRate) return
        frameRate = rate
        applyFrameRate()
    }

    private fun applyFrameRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || frameRate <= 0f) return
        val surface = holder.surface
        if (!surface.isValid) return
        surface.setFrameRate(
            frameRate,
            Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
            Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
        )
    }

    /** Frames received so far: a count that stops moving during play is a stalled stream. */
    @Volatile var frames = 0L
        private set

    override fun onFrame(frame: VideoFrame) {
        frames++
        renderer.onFrame(frame)
    }

    fun release() {
        letGo()
        // Waits on the GL thread: after the stream's own teardown, never on the main thread.
        Teardown.run(renderer::release)
    }

    internal companion object {
        /**
         * [hold]'s order: the picture read back ([grab]; null when none came), then [captured],
         * then its copy made ([copy], on [convert]), and the picture let go of ([discard]) even
         * if the hold is cancelled. The copy (every pixel to Y, U and V) is the slow part: on a
         * Fire TV Stick it held the pause back by up to a second while the menu was already
         * up and the game played on behind it, so the game is told to pause before it starts.
         */
        suspend fun <P : Any, F> holdInOrder(
            grab: suspend () -> P?,
            captured: () -> Unit,
            copy: (P) -> F,
            discard: (P) -> Unit,
            convert: CoroutineDispatcher,
        ): F? {
            val picture = grab() ?: return null
            try {
                captured()
                return withContext(convert) { copy(picture) }
            } finally {
                discard(picture)
            }
        }

        /** Reads the reference shader, when the drawer first needs it. */
        fun filterSource(context: Context): () -> String {
            val assets = context.applicationContext.assets
            return { assets.open(FILTER_SOURCE).bufferedReader().use { it.readText() } }
        }

        /** The reference shader (SovEmu's docs/display-filters.glsl, copied as it is). */
        private const val FILTER_SOURCE = "display-filters.glsl"
    }
}
