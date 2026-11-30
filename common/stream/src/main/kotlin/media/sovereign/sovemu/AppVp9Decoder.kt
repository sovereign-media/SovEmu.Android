package media.sovereign.sovemu

import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import org.webrtc.EncodedImage
import org.webrtc.JavaI420Buffer
import org.webrtc.Logging
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoDecoder
import org.webrtc.VideoFrame

/**
 * VP9 decoded by the app's own libvpx (SovEmu#342), on up to [MAX_THREADS] threads with libvpx's
 * row multithreading: WebRTC's own software decoder chose too few for a 3D game's frames on a
 * Fire TV Stick, whose four slow cores then took 15-16 ms a frame at higher bitrates.
 *
 * [fullColour] is VP9 in 4:4:4 (profile 1), which WebRTC's Android library would turn into 4:2:0
 * on its way to Java, losing the colour the server sent. Each such frame comes back as I420 at
 * twice its size, luma doubled and the full-resolution chroma kept, which is the picture the
 * server's 2× pre-scale sends, from a stream a quarter the size; WebRTC's renderer and the
 * display filters take it as any other frame.
 */
internal class AppVp9Decoder(private val fullColour: Boolean) : VideoDecoder {
    private var handle = 0L

    /**
     * The device's cores, up to [MAX_THREADS]: not WebRTC's settings.numberOfCores, which is 1 for
     * a decoder made in Java. Known from the start, since WebRTC reads [getImplementationName]
     * once, when it creates the decoder, before [initDecode].
     */
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS)
    private var callback: VideoDecoder.Callback? = null

    override fun initDecode(
        settings: VideoDecoder.Settings,
        callback: VideoDecoder.Callback,
    ): VideoCodecStatus {
        handle = nativeOpen(threads)
        Log.i(TAG, "decoding VP9 (${if (fullColour) "4:4:4" else "4:2:0"}) on $threads threads")
        if (handle == 0L) return VideoCodecStatus.ERROR
        this.callback = callback
        return VideoCodecStatus.OK
    }

    override fun release(): VideoCodecStatus {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
        callback = null
        return VideoCodecStatus.OK
    }

    override fun decode(frame: EncodedImage, info: VideoDecoder.DecodeInfo?): VideoCodecStatus {
        val callback = callback ?: return VideoCodecStatus.UNINITIALIZED
        val data = frame.buffer
        val started = SystemClock.elapsedRealtime()
        val out = nativeDecode(handle, data, data.remaining())
        if (out < 0) {
            Logging.w(TAG, "a VP9 frame did not decode")
            return VideoCodecStatus.ERROR
        }
        if (out == 0L) return VideoCodecStatus.OK
        val width = (out ushr 20).toInt()
        val height = ((out ushr 4) and 0xffff).toInt()
        val buffer = JavaI420Buffer.allocate(width, height)
        val copied = nativeCopy(
            handle,
            buffer.dataY,
            buffer.strideY,
            buffer.dataU,
            buffer.strideU,
            buffer.dataV,
            buffer.strideV,
        )
        if (!copied) {
            buffer.release()
            return VideoCodecStatus.ERROR
        }
        val decoded = VideoFrame(buffer, frame.rotation, frame.captureTimeNs)
        val took = (SystemClock.elapsedRealtime() - started).toInt()
        callback.onDecodedFrame(decoded, took, null)
        decoded.release()
        return VideoCodecStatus.OK
    }

    override fun getImplementationName(): String =
        if (fullColour) "libvpx 4:4:4 (app, $threads threads)" else "libvpx (app, $threads threads)"

    companion object {
        /** The most threads a frame is decoded on: the Fire TV Stick's four cores. */
        const val MAX_THREADS = 4
        private const val TAG = "AppVp9"

        /**
         * Whether the app's libvpx loaded: without it, VP9 profile 1 is not offered and VP9 is
         * WebRTC's to decode.
         */
        val available: Boolean by lazy {
            runCatching { System.loadLibrary("sovemu_vp9") }
                .onFailure { Logging.w(TAG, "no libsovemu_vp9: VP9 in 4:4:4 not offered") }
                .isSuccess
        }

        @JvmStatic
        private external fun nativeOpen(threads: Int): Long

        @JvmStatic
        private external fun nativeClose(handle: Long)

        @JvmStatic
        private external fun nativeDecode(handle: Long, data: ByteBuffer, size: Int): Long

        @JvmStatic
        private external fun nativeCopy(
            handle: Long,
            y: ByteBuffer,
            yStride: Int,
            u: ByteBuffer,
            uStride: Int,
            v: ByteBuffer,
            vStride: Int,
        ): Boolean
    }
}
