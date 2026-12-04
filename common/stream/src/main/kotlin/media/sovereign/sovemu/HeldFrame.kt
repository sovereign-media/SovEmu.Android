package media.sovereign.sovemu

import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.YuvHelper

/**
 * A still of the game's picture, kept in memory as Y, U and V planes: what [StreamView.hold]
 * keeps while the game is paused, drawn again (by the stream, and by a [FilterPreview]) as any
 * frame a software decoder gives. Never the decoder's own frame, which it needs back (a hardware
 * decoder's texture before it can give the next; a software decoder's buffer for its pool).
 */
internal object HeldFrame {
    /**
     * A copy of [frame] in memory of its own: a hardware decoder's texture read into Y, U and V
     * on the GPU (WebRTC's YuvConverter, through `toI420`), a software decoder's planes copied
     * by libyuv. A few milliseconds either way; null when the frame can no longer be read.
     */
    fun of(frame: VideoFrame): VideoFrame? {
        val buffer = frame.buffer
        val i420 = buffer.toI420() ?: return null
        // An I420 buffer's toI420 is the same buffer, retained: copied, then let go of. A
        // texture's is new memory already, the converter's.
        val copy = if (buffer is VideoFrame.I420Buffer) {
            try {
                copyOf(i420)
            } finally {
                i420.release()
            }
        } else {
            i420
        }
        return VideoFrame(copy, frame.rotation, frame.timestampNs)
    }

    private fun copyOf(source: VideoFrame.I420Buffer): VideoFrame.I420Buffer {
        val out = JavaI420Buffer.allocate(source.width, source.height)
        YuvHelper.I420Copy(
            source.dataY, source.strideY,
            source.dataU, source.strideU,
            source.dataV, source.strideV,
            out.dataY, out.strideY,
            out.dataU, out.strideU,
            out.dataV, out.strideV,
            source.width, source.height,
        )
        return out
    }
}
